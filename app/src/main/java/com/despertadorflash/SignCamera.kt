package com.despertadorflash

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Debug
import android.os.SystemClock
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.camera.view.transform.CoordinateTransform
import androidx.camera.view.transform.ImageProxyTransformFactory
import androidx.core.view.doOnLayout
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.activity.ComponentActivity
import android.util.Size
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.holisticlandmarker.HolisticLandmarker
import java.util.concurrent.Executors

internal data class SignCameraMetrics(val fps: Float, val latencyMs: Long, val pssMiB: Long)

internal class SignCamera(
    private val owner: ComponentActivity,
    private val session: SignSession,
    private val generation: Long,
    private val onFrame: (SignObservation, SignCameraMetrics?, List<FloatArray>) -> Unit,
    private val onError: (String) -> Unit
) : AutoCloseable {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = ContextCompat.getMainExecutor(owner)
    @Volatile private var open = true
    private var provider: ProcessCameraProvider? = null
    private var preview: Preview? = null
    private var analysis: ImageAnalysis? = null
    // Owned by the analysis worker. Open only the detector(s) for the current language mode.
    private val trackingMode = session.trackingMode()
    private var bodyModel: HolisticLandmarker? = null
    private var handModel: HandLandmarker? = null
    private val transform = ImageProxyTransformFactory().apply { isUsingRotationDegrees = true }
    private val cadence = SignCameraCadence()
    private var lastFrame = -1000L
    private val human = SignHumanAnchor()
    private var metricStarted = 0L
    private var metricCount = 0
    private var metricDuration = 0L
    @Volatile var diagnostics = false

    @SuppressLint("MissingPermission") // The activity grants access before creating a session.
    fun attach(view: PreviewView, front: Boolean) {
        view.doOnLayout {
            if (!open || !owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@doOnLayout
            val future = ProcessCameraProvider.getInstance(owner)
            future.addListener({
                if (!open || !owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@addListener
                try {
                    val cameraProvider = future.get()
                    val selector = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                    check(cameraProvider.hasCamera(selector))
                    val target = view.display.rotation
                    val previewUse = Preview.Builder().setTargetRotation(target).build().also {
                        it.surfaceProvider = view.surfaceProvider
                    }
                    val selectorResolution = ResolutionSelector.Builder()
                        .setResolutionStrategy(ResolutionStrategy(Size(640, 480),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build()
                    val imageUse = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setResolutionSelector(selectorResolution)
                        .setTargetRotation(target)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                        .build().also { it.setAnalyzer(worker) { image -> analyze(image, view) } }
                    provider = cameraProvider
                    preview = previewUse
                    analysis = imageUse
                    val useCases = UseCaseGroup.Builder().addUseCase(previewUse).addUseCase(imageUse)
                    view.viewPort?.let { useCases.setViewPort(it) }
                    cameraProvider.bindToLifecycle(owner, selector, useCases.build())
                } catch (_: Exception) {
                    if (open) onError("Cámara: no se pudo abrir la cámara seleccionada.")
                }
            }, main)
        }
    }

    private fun createHands(): HandLandmarker = HandLandmarker.createFromOptions(owner.applicationContext,
        HandLandmarker.HandLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetBuffer(SharedHandModel.load(owner.applicationContext)).build())
            .setRunningMode(RunningMode.VIDEO).setNumHands(2)
            .setMinHandDetectionConfidence(.5f).setMinHandPresenceConfidence(.5f)
            .setMinTrackingConfidence(.5f).build())

    private fun createModel(): HolisticLandmarker {
        val options = HolisticLandmarker.HolisticLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("sign/holistic_landmarker.task").build())
            .setRunningMode(RunningMode.VIDEO)
            .setMinPoseDetectionConfidence(.55f)
            .setMinPosePresenceConfidence(.55f)
            .setMinHandLandmarksConfidence(.58f)
            .setOutputPoseSegmentationMasks(false)
            .setOutputFaceBlendshapes(true)
            .build()
        return HolisticLandmarker.createFromOptions(owner.applicationContext, options)
    }

    private fun analyze(image: ImageProxy, view: PreviewView) {
        var stage = "Cámara: lectura del cuadro"
        try {
            val time = SystemClock.elapsedRealtime()
            if (!open || time - lastFrame < cadence.intervalMs) return
            lastFrame = time
            val start = SystemClock.elapsedRealtime()
            val rotation = image.imageInfo.rotationDegrees
            val raw = image.toBitmap()
            val rotated = if (rotation == 0) raw else try {
                Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height,
                    Matrix().apply { postRotate(rotation.toFloat()) }, true)
            } finally {
                raw.recycle()
            }
            val tracks: List<FloatArray>
            val observation: SignObservation
            try {
                val input = BitmapImageBuilder(rotated).build()
                try {
                    val aspect = rotated.width.toFloat() / rotated.height
                    stage = "Detector de manos: inicialización o lectura"
                    val manual = if (trackingMode == SignTrackingMode.BODY) null else {
                        val detector = handModel ?: createHands().also { handModel = it }
                        detector.detectForVideo(input, time)
                    }
                    stage = "Detector corporal: inicialización o lectura"
                    val body = if (trackingMode == SignTrackingMode.HANDS) null else {
                        val detector = bodyModel ?: createModel().also { bodyModel = it }
                        detector.detectForVideo(input, time)
                    }
                    val bodyFrame = body?.let {
                        if (human.accepts(it.faceLandmarks().size >= 468, time))
                            it.signFrame(time, aspect, session.needsAslWide())
                        else SignFrame(time, null, null, null,
                            detectedHands = it.overlayHands().count { points -> points.size == 21 })
                    }
                    stage = "Coordenadas: extracción y normalización"
                    val frame = manual?.personalFrame(time, aspect) ?: bodyFrame ?: return
                    tracks = (manual?.landmarks() ?: body?.overlayHands().orEmpty())
                        .filter { hand -> hand.size == 21 && hand.all { it.x().isFinite() && it.y().isFinite() } }
                        .map { hand -> FloatArray(42) { index ->
                            val point = hand[index / 2]
                            if (index % 2 == 0) point.x() * rotated.width else point.y() * rotated.height
                        } }
                    if (!open) return
                    stage = "Procesamiento de la muestra o del reconocimiento"
                    observation = session.update(generation, frame, bodyFrame) ?: return
                } finally {
                    input.close()
                }
            } finally {
                rotated.recycle()
            }
            val end = SystemClock.elapsedRealtime()
            cadence.record(end - start)
            val metrics = if (diagnostics) measure(start, end) else {
                metricStarted = 0L
                metricCount = 0
                metricDuration = 0L
                null
            }
            val source = if (tracks.isNotEmpty()) transform.getOutputTransform(image) else null
            main.execute {
                if (!open) return@execute
                val target = view.outputTransform
                val mapped = if (source != null && target != null) {
                    runCatching {
                        val mapper = CoordinateTransform(source, target)
                        tracks.onEach { mapper.mapPoints(it) }
                    }.getOrDefault(emptyList())
                } else emptyList()
                onFrame(observation, metrics, mapped)
            }
        } catch (failure: Exception) {
            main.execute { if (open) onError("$stage (${failure.javaClass.simpleName}).") }
        } catch (failure: LinkageError) {
            main.execute { if (open) onError("$stage (${failure.javaClass.simpleName}).") }
        } finally {
            image.close()
        }
    }

    private fun measure(start: Long, end: Long): SignCameraMetrics? {
        if (metricStarted == 0L) metricStarted = start
        metricCount++
        metricDuration += end - start
        val elapsed = end - metricStarted
        if (elapsed < 2000L) return null
        return SignCameraMetrics(1000f * metricCount / elapsed, metricDuration / metricCount, Debug.getPss() / 1024)
            .also { metricCount = 0; metricDuration = 0; metricStarted = end }
    }

    override fun close() {
        if (!open) return
        open = false
        try {
            analysis?.clearAnalyzer()
            val oldPreview = preview
            val oldAnalysis = analysis
            if (oldPreview != null && oldAnalysis != null) provider?.unbind(oldPreview, oldAnalysis)
        } finally {
            worker.execute {
                try { handModel?.close() } finally { bodyModel?.close() }
                handModel = null
                bodyModel = null
            }
            worker.shutdown()
        }
    }
}
