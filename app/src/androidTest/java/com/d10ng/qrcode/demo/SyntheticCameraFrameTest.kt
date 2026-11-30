package com.d10ng.qrcode.demo

import android.Manifest
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.d10ng.qrcode.BarcodeDecoder
import com.d10ng.qrcode.BarcodeFormat
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Optional diagnostics: only run against the dedicated emulator with synthetic imagefile input. */
@RunWith(AndroidJUnit4::class)
class SyntheticCameraFrameTest {
    @Test
    fun captureSyntheticLuminanceAndCompareDecoderModes() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("dlqrSyntheticCamera") == "imagefile" && Build.MODEL.startsWith("sdk_gphone"))
        val context = instrumentation.targetContext
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.CAMERA)
        val provider = ProcessCameraProvider.getInstance(context).get(10, TimeUnit.SECONDS)
        val executor = Executors.newSingleThreadExecutor()
        val completed = CountDownLatch(1)
        val failure = AtomicReference<Throwable?>()
        var preview: Preview? = null
        var analysis: ImageAnalysis? = null
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            try {
                scenario.onActivity { activity ->
                    val view = PreviewView(activity)
                    activity.setContentView(view)
                    val previewCase = Preview.Builder().build().also { preview = it; it.setSurfaceProvider(view.surfaceProvider) }
                    val analysisCase = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                        .setResolutionSelector(ResolutionSelector.Builder()
                            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                            .setResolutionStrategy(ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
                            .build())
                        .build().also { analysis = it }
                    var remaining = 3
                    analysisCase.setAnalyzer(executor) { image ->
                        try {
                            if (remaining <= 0) return@setAnalyzer
                            val index = 3 - remaining
                            remaining--
                            val plane = image.planes[0]
                            val buffer = plane.buffer.duplicate()
                            val origin = buffer.position()
                            val packed = ByteArray(image.width * image.height)
                            for (y in 0 until image.height) for (x in 0 until image.width) {
                                packed[y * image.width + x] = buffer.get(origin + y * plane.rowStride + x * plane.pixelStride)
                            }
                            val directory = File(context.cacheDir, "synthetic-camera").apply { mkdirs() }
                            File(directory, "frame-$index.y").writeBytes(packed)
                            val pixels = IntArray(packed.size) { i ->
                                val value = packed[i].toInt() and 255
                                -0x1000000 or (value shl 16) or (value shl 8) or value
                            }
                            val bitmap = Bitmap.createBitmap(pixels, image.width, image.height, Bitmap.Config.ARGB_8888)
                            try { File(directory, "frame-$index.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
                            finally { bitmap.recycle() }
                            val report = buildString {
                                appendLine("frame=$index width=${image.width} height=${image.height} rowStride=${plane.rowStride} pixelStride=${plane.pixelStride} origin=$origin rotation=${image.imageInfo.rotationDegrees} crop=${image.cropRect}")
                                for (rotation in listOf(0, 90, 180, 270)) for (harder in listOf(false, true)) {
                                    val start = System.nanoTime()
                                    val result = BarcodeDecoder(setOf(BarcodeFormat.CODE_128), tryHarder = harder)
                                        .decode(ByteBuffer.wrap(packed), image.width, image.height, rotationDegrees = rotation)
                                    appendLine("rotation=$rotation tryHarder=$harder decoded=${result != null} format=${result?.format} micros=${(System.nanoTime() - start) / 1_000}")
                                }
                            }
                            File(directory, "frame-$index.txt").writeText(report)
                            instrumentation.sendStatus(0, Bundle().apply { putString("stream", report) })
                        } catch (exception: Throwable) {
                            failure.set(exception)
                            remaining = 0
                        } finally {
                            image.close()
                            if (remaining <= 0) completed.countDown()
                        }
                    }
                    provider.bindToLifecycle(activity, CameraSelector.DEFAULT_BACK_CAMERA, previewCase, analysisCase)
                }
                assertTrue("Camera did not produce the bounded synthetic frame sample", completed.await(30, TimeUnit.SECONDS))
                failure.get()?.let { throw AssertionError("Synthetic frame diagnostic failed", it) }
            } finally {
                scenario.onActivity {
                    analysis?.clearAnalyzer()
                    provider.unbind(*listOfNotNull(preview, analysis).toTypedArray())
                }
                executor.shutdown()
                executor.awaitTermination(5, TimeUnit.SECONDS)
            }
        }
    }
}
