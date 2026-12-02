package com.despertadorflash

import android.annotation.SuppressLint
import android.os.Debug
import android.os.SystemClock
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.activity.ComponentActivity
import android.util.Size
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.ImageProcessingOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.holisticlandmarker.HolisticLandmarker
import java.util.concurrent.Executors

internal data class SignCameraMetrics(val fps: Float, val latencyMs: Long, val pssMiB: Long)

internal class SignCamera(
    private val owner: ComponentActivity,
    private val session: SignSession,
    private val generation: Long,
    private val onFrame: (SignObservation, SignCameraMetrics?) -> Unit,
    private val onError: () -> Unit
) : AutoCloseable {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = ContextCompat.getMainExecutor(owner)
    @Volatile private var open = true
    private var provider: ProcessCameraProvider? = null
    private var preview: Preview? = null
    private var analysis: ImageAnalysis? = null
    private var model: HolisticLandmarker? = null // Owner: interpreter worker.
    private var lastFrame = -100L
    private val human = SignHumanAnchor()
    private var metricStarted = 0L
    private var metricCount = 0
    private var metricDuration = 0L
    @Volatile var diagnostics = false

    @SuppressLint("MissingPermission") // The activity grants access before creating a session.
    fun attach(view: PreviewView, front: Boolean) {
        val future = ProcessCameraProvider.getInstance(owner)
        future.addListener({
            if (!open || !owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@addListener
            try {
                val cameraProvider = future.get()
                val selector = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                check(cameraProvider.hasCamera(selector))
                val previewUse = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
                val selectorResolution = ResolutionSelector.Builder()
                    .setResolutionStrategy(ResolutionStrategy(Size(640, 480),
                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build()
                val imageUse = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setResolutionSelector(selectorResolution)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build().also { it.setAnalyzer(worker, ::analyze) }
                provider = cameraProvider
                preview = previewUse
                analysis = imageUse
                cameraProvider.bindToLifecycle(owner, selector, previewUse, imageUse)
            } catch (_: Exception) {
                if (open) onError()
            }
        }, main)
    }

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

    private fun analyze(image: ImageProxy) {
        try {
            val time = SystemClock.elapsedRealtime()
            if (!open || time - lastFrame < 90L) return
            lastFrame = time
            val detector = model ?: createModel().also { model = it }
            if (!open) return // The activity may have stopped while the native model initialized.
            val start = SystemClock.elapsedRealtime()
            val rotation = image.imageInfo.rotationDegrees
            val rotated = rotation == 90 || rotation == 270
            val aspect = if (rotated) image.height.toFloat() / image.width else image.width.toFloat() / image.height
            val bitmap = image.toBitmap()
            val frame = try {
                val input = BitmapImageBuilder(bitmap).build()
                try {
                    val processing = ImageProcessingOptions.builder().setRotationDegrees(rotation).build()
                    val result = detector.detectForVideo(input, processing, time)
                    if (human.accepts(result.faceLandmarks().size >= 468, time)) result.signFrame(time, aspect, session.needsAslWide())
                    else SignFrame(time, null, null, null)
                } finally {
                    input.close()
                }
            } finally {
                bitmap.recycle()
            }
            if (!open) return
            val observation = session.update(generation, frame) ?: return
            val end = SystemClock.elapsedRealtime()
            val metrics = if (diagnostics) measure(start, end) else {
                metricStarted = 0L
                metricCount = 0
                metricDuration = 0L
                null
            }
            main.execute { if (open) onFrame(observation, metrics) }
        } catch (_: Exception) {
            main.execute { if (open) onError() }
        } catch (_: LinkageError) {
            main.execute { if (open) onError() }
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
            worker.execute { model?.close(); model = null }
            worker.shutdown()
        }
    }
}
