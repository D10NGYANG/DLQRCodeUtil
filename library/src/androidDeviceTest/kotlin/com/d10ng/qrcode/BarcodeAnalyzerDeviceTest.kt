package com.d10ng.qrcode

import android.graphics.ImageFormat
import android.graphics.Rect
import android.os.Bundle
import androidx.camera.core.ImageInfo
import androidx.camera.core.ImageProxy
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.zxing.MultiFormatWriter
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BarcodeAnalyzerDeviceTest {
    @Test
    fun successfulSessionDeliversOnceAndClosesEveryFrame() {
        val results = mutableListOf<ScanResult>()
        val analyzer = BarcodeAnalyzer(ScanOptions(setOf(BarcodeFormat.CODE_128), scanIntervalMillis = 0), onResult = results::add)
        val first = frame(encode("00123456", BarcodeFormat.CODE_128))
        val second = frame(encode("00123456", BarcodeFormat.CODE_128))
        analyzer.analyze(first.image)
        analyzer.analyze(second.image)
        assertEquals(listOf(ScanResult.Success(Barcode("00123456", BarcodeFormat.CODE_128))), results)
        assertEquals(1, first.closed)
        assertEquals(1, second.closed)
    }

    @Test
    fun noMatchClosesFrameAndAllowsLaterSuccess() {
        val results = mutableListOf<ScanResult>()
        val analyzer = BarcodeAnalyzer(ScanOptions(setOf(BarcodeFormat.QR_CODE), scanIntervalMillis = 0), onResult = results::add)
        val noMatch = frame(encode("00123456", BarcodeFormat.CODE_128))
        val success = frame(encode("00123456", BarcodeFormat.QR_CODE))
        analyzer.analyze(noMatch.image)
        assertTrue(results.isEmpty())
        assertEquals(1, noMatch.closed)
        analyzer.analyze(success.image)
        assertEquals(1, results.size)
        assertTrue(results.single() is ScanResult.Success)
        assertEquals(1, success.closed)
    }

    @Test
    fun invalidFormatAndPlaneFailureCloseFramesAndDeliverTerminalError() {
        for (invalidFormat in listOf(true, false)) {
            val results = mutableListOf<ScanResult>()
            val analyzer = BarcodeAnalyzer(ScanOptions(scanIntervalMillis = 0), onResult = results::add)
            val failed = frame(
                encode("00123456", BarcodeFormat.QR_CODE),
                format = if (invalidFormat) ImageFormat.JPEG else ImageFormat.YUV_420_888,
                brokenPlane = !invalidFormat,
            )
            val later = frame(encode("00123456", BarcodeFormat.QR_CODE))
            analyzer.analyze(failed.image)
            analyzer.analyze(later.image)
            assertEquals(1, failed.closed)
            assertEquals(1, later.closed)
            assertEquals(1, results.size)
            assertEquals(ScanError.CAMERA_ERROR, (results.single() as ScanResult.Failure).error)
        }
    }

    @Test
    fun closingAnalyzerSuppressesCallbacksAndStillReleasesFrames() {
        var callbacks = 0
        val analyzer = BarcodeAnalyzer(onResult = { callbacks++ })
        analyzer.close()
        val frame = frame(encode("00123456", BarcodeFormat.QR_CODE))
        analyzer.analyze(frame.image)
        assertEquals(0, callbacks)
        assertEquals(1, frame.closed)
    }

    @Test
    fun throttledFrameIsClosedWithoutReadingItsPlane() {
        var callbacks = 0
        val analyzer = BarcodeAnalyzer(ScanOptions(setOf(BarcodeFormat.QR_CODE), scanIntervalMillis = 10_000), onResult = { callbacks++ })
        val blank = frame(Encoded(ByteArray(640 * 360) { 0xFF.toByte() }, 640, 360))
        val throttled = frame(encode("00123456", BarcodeFormat.QR_CODE), brokenPlane = true)
        analyzer.analyze(blank.image)
        analyzer.analyze(throttled.image)
        assertEquals(0, callbacks)
        assertEquals(1, blank.closed)
        assertEquals(1, throttled.closed)
    }

    @Test
    fun consumerExceptionDoesNotLeakTheFrameOrCauseRepeatedDelivery() {
        var callbacks = 0
        val analyzer = BarcodeAnalyzer(ScanOptions(scanIntervalMillis = 0)) {
            callbacks++
            throw IllegalStateException("Consumer failure")
        }
        val first = frame(encode("00123456", BarcodeFormat.QR_CODE))
        val second = frame(encode("00123456", BarcodeFormat.QR_CODE))
        try {
            analyzer.analyze(first.image)
            throw AssertionError("The consumer exception should remain visible")
        } catch (exception: IllegalStateException) {
            assertEquals("Consumer failure", exception.message)
        }
        analyzer.analyze(second.image)
        assertEquals(1, callbacks)
        assertEquals(1, first.closed)
        assertEquals(1, second.closed)
    }

    @Test
    fun supportsPortableFormatsOnDevice() {
        val samples = mapOf(
            BarcodeFormat.QR_CODE to "00123456", BarcodeFormat.CODE_128 to "00123456",
            BarcodeFormat.CODE_39 to "00123456", BarcodeFormat.CODE_93 to "00123456",
            BarcodeFormat.ITF to "00123456", BarcodeFormat.CODABAR to "A00123456B",
            BarcodeFormat.DATA_MATRIX to "00123456", BarcodeFormat.PDF_417 to "00123456",
            BarcodeFormat.AZTEC to "00123456", BarcodeFormat.EAN_13 to "5901234123457",
            BarcodeFormat.EAN_8 to "96385074", BarcodeFormat.UPC_A to "012345678905",
            BarcodeFormat.UPC_E to "01234565",
        )
        for ((format, text) in samples) {
            val image = encode(text, format)
            val result = BarcodeDecoder(setOf(format)).decode(ByteBuffer.wrap(image.data), image.width, image.height)
            assertEquals(format.name, Barcode(if (format == BarcodeFormat.CODABAR) "00123456" else text, format), result)
        }
    }

    @Test
    fun reportsSyntheticDecodeLatencyWithoutNetworkOrPayloadLogging() {
        for (format in listOf(BarcodeFormat.QR_CODE, BarcodeFormat.CODE_128)) {
            val image = encode("00123456", format)
            val buffer = ByteBuffer.wrap(image.data)
            val decoder = BarcodeDecoder(setOf(format))
            repeat(10) { assertEquals(format, decoder.decode(buffer, image.width, image.height)?.format) }
            val durations = LongArray(60) {
                val start = System.nanoTime()
                val result = decoder.decode(buffer, image.width, image.height)
                val elapsed = System.nanoTime() - start
                assertEquals(format, result?.format)
                elapsed
            }.sorted()
            val metrics = Bundle().apply {
                putString("stream", "DLQRCode synthetic $format ${image.width}x${image.height}: n=60 p50_us=${durations[29] / 1_000} p95_us=${durations[56] / 1_000}\n")
                putString("format", format.name)
                putLong("p50_us", durations[29] / 1_000)
                putLong("p95_us", durations[56] / 1_000)
            }
            InstrumentationRegistry.getInstrumentation().sendStatus(0, metrics)
        }
    }

    @Test
    fun resampledSyntheticCameraFrameUsesLocalThresholdFallback() {
        val image = resampledFrame()
        val results = mutableListOf<ScanResult>()
        val frame = frame(image)
        BarcodeAnalyzer(ScanOptions(setOf(BarcodeFormat.CODE_128)), onResult = results::add).analyze(frame.image)
        assertEquals(listOf(ScanResult.Success(Barcode("00123456", BarcodeFormat.CODE_128))), results)
        assertEquals(1, frame.closed)
        assertNull(BarcodeDecoder(setOf(BarcodeFormat.QR_CODE)).decode(ByteBuffer.wrap(image.data), image.width, image.height))
    }

    @Test
    fun reportsFallbackAndBlankFrameLatency() {
        val cases = listOf(
            "resampled_code128" to resampledFrame(),
            "blank_720p" to Encoded(ByteArray(1280 * 720) { 235.toByte() }, 1280, 720),
        )
        for ((label, image) in cases) {
            val decoder = BarcodeDecoder()
            val buffer = ByteBuffer.wrap(image.data)
            repeat(10) { decoder.decode(buffer, image.width, image.height) }
            val durations = LongArray(60) {
                val start = System.nanoTime()
                val result = decoder.decode(buffer, image.width, image.height)
                val elapsed = System.nanoTime() - start
                if (label == "blank_720p") assertNull(result) else assertEquals(BarcodeFormat.CODE_128, result?.format)
                elapsed
            }.sorted()
            InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply {
                putString("stream", "DLQRCode $label ${image.width}x${image.height}: n=60 p50_us=${durations[29] / 1_000} p95_us=${durations[56] / 1_000}\n")
            })
        }
    }

    private fun resampledFrame(): Encoded {
        val row = InstrumentationRegistry.getInstrumentation().context.assets.open("resampled-code128-row.y").use { it.readBytes() }
        assertEquals(720, row.size)
        val bytes = ByteArray(720 * 160) { 235.toByte() }
        for (y in 40 until 120) row.copyInto(bytes, y * 720)
        return Encoded(bytes, 720, 160)
    }

    private data class Encoded(val data: ByteArray, val width: Int, val height: Int)

    private fun encode(text: String, format: BarcodeFormat): Encoded {
        val matrix = MultiFormatWriter().encode(text, com.google.zxing.BarcodeFormat.valueOf(format.name), 600, 300)
        val margin = 20
        val width = matrix.width + margin * 2
        val height = matrix.height + margin * 2
        val bytes = ByteArray(width * height) { 0xFF.toByte() }
        for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
            bytes[(y + margin) * width + x + margin] = if (matrix[x, y]) 0 else 0xFF.toByte()
        }
        return Encoded(bytes, width, height)
    }

    private class Frame(val image: ImageProxy, var closed: Int = 0)

    private fun frame(encoded: Encoded, format: Int = ImageFormat.YUV_420_888, brokenPlane: Boolean = false): Frame {
        val plane = object : ImageProxy.PlaneProxy {
            override val rowStride = encoded.width
            override val pixelStride = 1
            override val buffer: ByteBuffer get() = ByteBuffer.wrap(encoded.data)
        }
        val info = Proxy.newProxyInstance(ImageInfo::class.java.classLoader, arrayOf(ImageInfo::class.java)) { _, method, _ ->
            when (method.name) {
                "getRotationDegrees" -> 0
                "getTimestamp" -> 0L
                else -> throw UnsupportedOperationException(method.name)
            }
        } as ImageInfo
        lateinit var frame: Frame
        // A reflection proxy resolves even API-33-only default return types on API 31.
        val image = object : ImageProxy {
            override fun close() { frame.closed++ }
            override val width = encoded.width
            override val height = encoded.height
            override val format = format
            override val cropRect get() = Rect(0, 0, encoded.width, encoded.height)
            override fun setCropRect(rect: Rect?) = Unit
            override fun getImageInfo() = info
            override fun getImage(): android.media.Image? = null
            override fun getPlanes(): Array<ImageProxy.PlaneProxy> =
                if (brokenPlane) throw IllegalStateException("Synthetic plane failure") else arrayOf(plane)
        }
        frame = Frame(image)
        return frame
    }
}
