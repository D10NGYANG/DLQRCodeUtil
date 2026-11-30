package com.d10ng.qrcode

import android.graphics.ImageFormat
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import java.util.concurrent.atomic.AtomicBoolean

/**
 * A single-result CameraX analyzer. Install it on a background serial executor.
 * The callback runs on that executor. Every frame is closed, including after [close].
 * Construct another analyzer for another scan; errors and successes are terminal.
 */
class BarcodeAnalyzer(
    options: ScanOptions = ScanOptions(),
    private val decoder: BarcodeDecoder = BarcodeDecoder(options.formats),
    private val onResult: (ScanResult) -> Unit,
) : ImageAnalysis.Analyzer, AutoCloseable {
    private val finished = AtomicBoolean(false)
    private val gate = FrameGate(options.scanIntervalMillis)

    override fun analyze(image: ImageProxy) {
        var outcome: ScanResult? = null
        try {
            if (finished.get() || !gate.shouldAnalyze(System.nanoTime())) return
            require(image.format == ImageFormat.YUV_420_888) { "Expected YUV_420_888 camera frames" }
            val plane = image.planes.first()
            val crop = image.cropRect
            val barcode = decoder.decode(
                luminance = plane.buffer,
                width = image.width,
                height = image.height,
                rowStride = plane.rowStride,
                pixelStride = plane.pixelStride,
                rotationDegrees = image.imageInfo.rotationDegrees,
                cropLeft = crop.left,
                cropTop = crop.top,
                cropWidth = crop.width(),
                cropHeight = crop.height(),
            )
            if (barcode != null) outcome = ScanResult.Success(barcode)
        } catch (exception: Exception) {
            outcome = ScanResult.Failure(ScanError.CAMERA_ERROR, "Unable to analyze camera frame (${exception.javaClass.simpleName})")
        } finally {
            image.close()
        }
        outcome?.let { if (finished.compareAndSet(false, true)) onResult(it) }
    }

    override fun close() { finished.set(true) }
}

internal class FrameGate(intervalMillis: Long) {
    private val intervalNanos = intervalMillis * 1_000_000
    private var last: Long? = null

    fun shouldAnalyze(now: Long): Boolean {
        val previous = last
        if (previous != null && now - previous < intervalNanos) return false
        last = now
        return true
    }
}
