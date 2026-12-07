package com.despertadorflash

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Size
import androidx.activity.ComponentActivity
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.TorchState
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.camera.view.transform.CoordinateTransform
import androidx.camera.view.transform.ImageProxyTransformFactory
import androidx.core.content.ContextCompat
import androidx.core.view.doOnLayout
import androidx.lifecycle.Observer
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.components.processors.ClassifierOptions
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizer
import java.util.concurrent.Executors

internal data class GestureFrame(
    val at: Long, val hands: Int, val gesture: HandCommand?, val confidence: Float,
    val tracks: List<FloatArray>, val inferenceMs: Long,
    val pose: SignFrame?, val personal: PersonalHandCommand?
)

/** CameraX owns the preview, analysis and torch for the same foreground session. */
internal class GestureCamera(
    private val activity: ComponentActivity,
    private val back: Boolean,
    private val confidence: Float,
    private val personal: PersonalSignPackage?,
    private val capturingSample: Boolean,
    allowFrontTorch: Boolean,
    private val onFrame: (GestureFrame) -> Unit,
    private val onError: (String) -> Unit
) {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = ContextCompat.getMainExecutor(activity)
    private val handler = Handler(Looper.getMainLooper())
    private val rearTorch = if (!back && allowFrontTorch) GestureRearTorch(activity, handler) else null
    private val cadence = SignCameraCadence()
    private val transform = ImageProxyTransformFactory().apply { isUsingRotationDegrees = true }
    @Volatile private var open = true
    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private val cameraObserver = Observer<CameraState> { state ->
        if (open && state.error != null) onError("Android no pudo usar la cámara. Revisá si otra aplicación la está usando.")
    }
    private var preview: Preview? = null
    private var analysis: ImageAnalysis? = null
    private var model: GestureRecognizer? = null
    private var lastFrame = -1000L

    @SuppressLint("MissingPermission")
    fun attach(view: PreviewView) {
        view.doOnLayout {
            if (!open || preview != null) return@doOnLayout
            val future = ProcessCameraProvider.getInstance(activity)
            future.addListener({
                if (!open) return@addListener
                try {
                    val available = future.get()
                    val selector = if (back) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
                    check(available.hasCamera(selector))
                    val rotation = view.display.rotation
                    val previewUse = Preview.Builder().setTargetRotation(rotation).build()
                    previewUse.surfaceProvider = view.surfaceProvider
                    val imageUse = ImageAnalysis.Builder()
                        .setTargetRotation(rotation)
                        .setResolutionSelector(ResolutionSelector.Builder()
                            .setResolutionStrategy(ResolutionStrategy(Size(640, 480),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build())
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                        .build()
                    imageUse.setAnalyzer(worker) { analyze(it, view) }
                    preview = previewUse
                    analysis = imageUse
                    provider = available
                    val group = UseCaseGroup.Builder().addUseCase(previewUse).addUseCase(imageUse)
                    view.viewPort?.let(group::setViewPort)
                    camera = available.bindToLifecycle(activity, selector, group.build())
                    camera?.cameraInfo?.cameraState?.observe(activity, cameraObserver)
                } catch (_: Exception) {
                    if (open) onError("No se pudo abrir la cámara seleccionada.")
                }
            }, main)
        }
    }

    private fun createModel(): GestureRecognizer = GestureRecognizer.createFromOptions(activity.applicationContext,
        GestureRecognizer.GestureRecognizerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("gestures/gesture_recognizer.task").build())
            .setRunningMode(RunningMode.VIDEO)
            .setNumHands(2)
            .setMinHandDetectionConfidence(.50f)
            .setMinHandPresenceConfidence(.50f)
            .setMinTrackingConfidence(.50f)
            .setCannedGesturesClassifierOptions(ClassifierOptions.builder().setMaxResults(2).build())
            .build())

    private fun analyze(image: ImageProxy, view: PreviewView) {
        try {
            val at = SystemClock.elapsedRealtime()
            if (!open || at - lastFrame < cadence.intervalMs) return
            lastFrame = at
            val rotation = image.imageInfo.rotationDegrees
            val raw = image.toBitmap()
            val rotated = if (rotation == 0) raw else try {
                Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height,
                    Matrix().apply { postRotate(rotation.toFloat()) }, true)
            } finally { raw.recycle() }
            val result = try {
                val input = BitmapImageBuilder(rotated).build()
                try {
                    val recognizer = model ?: createModel().also { model = it }
                    recognizer.recognizeForVideo(input, at)
                } finally { input.close() }
            } finally { rotated.recycle() }
            val width = if (rotation % 180 == 0) image.width else image.height
            val height = if (rotation % 180 == 0) image.height else image.width
            val tracks = result.landmarks().filter { hand ->
                hand.size == 21 && hand.all { it.x().isFinite() && it.y().isFinite() }
            }.map { hand ->
                FloatArray(42) { i -> if (i % 2 == 0) hand[i / 2].x() * width else hand[i / 2].y() * height }
            }
            val ranks = result.gestures().singleOrNull().orEmpty().sortedByDescending { it.score() }
            val best = ranks.firstOrNull()
            val gesture = best?.takeIf { it.score() >= confidence && it.score() - (ranks.getOrNull(1)?.score() ?: 0f) >= .12f }
                ?.let { HandCommand.fromCategory(it.categoryName()) }
            val pose = if (capturingSample || personal != null) {
                result.landmarks().singleOrNull()?.let { landmarks ->
                    handFeatures(landmarks, width.toFloat() / height, .5f, .5f, .3f)?.let { features ->
                        features[0] = 0f
                        features[1] = 0f
                        if (result.handedness().singleOrNull()?.firstOrNull()?.categoryName() == "Left") {
                            for (index in 2 until features.size step 3) features[index] = -features[index]
                        }
                        SignFrame(at, features, null, null)
                    }
                }
            } else null
            val learned = pose?.let { personal?.identify(listOf(listOf(it))) }?.let(::PersonalHandCommand)
            val duration = SystemClock.elapsedRealtime() - at
            cadence.record(duration)
            val source = if (tracks.isNotEmpty()) transform.getOutputTransform(image) else null
            main.execute {
                if (!open) return@execute
                val target = view.outputTransform
                val mapped = if (source != null && target != null) runCatching {
                    val mapper = CoordinateTransform(source, target)
                    tracks.onEach { mapper.mapPoints(it) }
                }.getOrDefault(emptyList()) else emptyList()
                onFrame(GestureFrame(at, result.landmarks().size, gesture, best?.score() ?: 0f, mapped,
                    duration, pose.takeIf { capturingSample }, learned))
            }
        } catch (_: Exception) {
            main.execute { if (open) onError("No se pudo leer la cámara o ejecutar el modelo de gestos.") }
        } catch (_: LinkageError) {
            main.execute { if (open) onError("El motor local de gestos no se pudo inicializar.") }
        } finally {
            image.close()
        }
    }

    fun torch(action: GestureAction, done: (Boolean, String) -> Unit) {
        if (!back) {
            rearTorch?.apply(action, done) ?: done(false, "No se pudo acceder a la linterna trasera con esta cámara.")
            return
        }
        val active = camera
        if (active == null || !active.cameraInfo.hasFlashUnit()) {
            done(false, "Elegí la cámara trasera con flash para usar la linterna.")
            return
        }
        val state = active.cameraInfo.torchState.value == TorchState.ON
        val enable = when (action) {
            GestureAction.TORCH_ON -> true
            GestureAction.TORCH_OFF -> false
            else -> !state
        }
        val future = active.cameraControl.enableTorch(enable)
        future.addListener({
            if (!open) return@addListener
            if (runCatching { future.get() }.isSuccess) done(true, if (enable) "Linterna encendida" else "Linterna apagada")
            else done(false, "Android no pudo cambiar la linterna.")
        }, main)
    }

    fun close(afterRelease: ((Boolean) -> Unit)? = null) {
        if (!open) return
        open = false
        rearTorch?.close()
        val state = camera?.cameraInfo?.cameraState
        state?.removeObserver(cameraObserver)
        analysis?.clearAnalyzer()
        val cameraProvider = provider
        val previewUse = preview
        val analysisUse = analysis
        if (cameraProvider != null && previewUse != null && analysisUse != null) {
            cameraProvider.unbind(previewUse, analysisUse)
        }
        worker.execute { model?.close(); model = null }
        worker.shutdown()
        if (afterRelease == null) return
        if (state == null || state.value?.type == CameraState.Type.CLOSED) {
            afterRelease(true)
            return
        }
        lateinit var observer: Observer<CameraState>
        lateinit var timeout: Runnable
        observer = Observer { observed ->
            if (observed.type == CameraState.Type.CLOSED) {
                state.removeObserver(observer)
                handler.removeCallbacks(timeout)
                afterRelease(true)
            }
        }
        timeout = Runnable {
            state.removeObserver(observer)
            afterRelease(false)
        }
        handler.postDelayed(timeout, 1400)
        state.observeForever(observer)
    }
}
