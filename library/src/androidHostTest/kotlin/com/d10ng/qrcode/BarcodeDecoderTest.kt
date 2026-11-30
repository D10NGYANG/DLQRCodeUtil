package com.d10ng.qrcode

import com.google.zxing.MultiFormatWriter
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import java.nio.ByteBuffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BarcodeDecoderTest {
    @Test
    fun decodesSupportedFormatsWithoutChangingPayload() {
        val samples = mapOf(
            BarcodeFormat.QR_CODE to "00123456",
            BarcodeFormat.CODE_128 to "00123456",
            BarcodeFormat.CODE_39 to "00123456",
            BarcodeFormat.CODE_93 to "00123456",
            BarcodeFormat.ITF to "00123456",
            BarcodeFormat.CODABAR to "A00123456B",
            BarcodeFormat.DATA_MATRIX to "00123456",
            BarcodeFormat.PDF_417 to "00123456",
            BarcodeFormat.AZTEC to "00123456",
            BarcodeFormat.EAN_13 to "5901234123457",
            BarcodeFormat.EAN_8 to "96385074",
            BarcodeFormat.UPC_A to "012345678905",
            BarcodeFormat.UPC_E to "01234565",
        )
        for ((format, payload) in samples) {
            val image = encode(payload, format)
            val result = BarcodeDecoder(setOf(format)).decode(ByteBuffer.wrap(image.bytes), image.width, image.height)
            val expected = if (format == BarcodeFormat.CODABAR) "00123456" else payload
            assertEquals(Barcode(expected, format), result, "Failed $format")
        }
    }

    @Test
    fun keepsFormatFilterAcrossFrames() {
        val decoder = BarcodeDecoder(setOf(BarcodeFormat.QR_CODE))
        val qr = encode("00123456", BarcodeFormat.QR_CODE)
        val code128 = encode("00123456", BarcodeFormat.CODE_128)
        repeat(3) {
            assertNull(decoder.decode(ByteBuffer.wrap(code128.bytes), code128.width, code128.height))
            assertEquals("00123456", decoder.decode(ByteBuffer.wrap(qr.bytes), qr.width, qr.height)?.rawText)
        }
    }

    @Test
    fun readsCode128WithSensorRotationAndVerticalLabel() {
        val image = encode("00123456", BarcodeFormat.CODE_128)
        val decoder = BarcodeDecoder(setOf(BarcodeFormat.CODE_128))
        for (rotation in listOf(0, 90, 180, 270)) {
            val transformed = rotate(image, rotation)
            assertEquals("00123456", decoder.decode(
                ByteBuffer.wrap(transformed.bytes), transformed.width, transformed.height,
                rotationDegrees = (360 - rotation) % 360,
            )?.rawText, "Sensor rotation $rotation")
            assertEquals("00123456", decoder.decode(
                ByteBuffer.wrap(transformed.bytes), transformed.width, transformed.height,
            )?.rawText, "Label rotation $rotation")
        }
    }

    @Test
    fun respectsPlanePositionCropPaddingAndPixelStride() {
        val image = encode("00123456", BarcodeFormat.QR_CODE)
        val width = image.width + 16
        val height = image.height + 12
        val pixelStride = 2
        val rowStride = width * pixelStride + 13
        val origin = 7
        val bytes = ByteArray(origin + (height - 1) * rowStride + (width - 1) * pixelStride + 1) { 0xFF.toByte() }
        for (y in 0 until image.height) for (x in 0 until image.width) {
            bytes[origin + (y + 6) * rowStride + (x + 8) * pixelStride] = image.bytes[y * image.width + x]
        }
        val buffer = ByteBuffer.wrap(bytes).apply { position(origin) }
        val result = BarcodeDecoder(setOf(BarcodeFormat.QR_CODE)).decode(
            buffer, width, height, rowStride, pixelStride,
            cropLeft = 8, cropTop = 6, cropWidth = image.width, cropHeight = image.height,
        )
        assertEquals("00123456", result?.rawText)
        assertEquals(origin, buffer.position())
    }

    @Test
    fun readsLastRowWithoutTrailingPadding() {
        val image = encode("00123456", BarcodeFormat.QR_CODE)
        val rowStride = image.width + 17
        val bytes = ByteArray((image.height - 1) * rowStride + image.width)
        for (y in 0 until image.height) image.bytes.copyInto(bytes, y * rowStride, y * image.width, (y + 1) * image.width)
        assertEquals("00123456", BarcodeDecoder().decode(ByteBuffer.wrap(bytes), image.width, image.height, rowStride)?.rawText)
    }

    @Test
    fun rejectsMalformedGeometryBeforeReadingOrAllocating() {
        val decoder = BarcodeDecoder()
        val buffer = ByteBuffer.allocate(16)
        assertFailsWith<IllegalArgumentException> { decoder.decode(buffer, 4, 4, rotationDegrees = 45) }
        assertFailsWith<IllegalArgumentException> { decoder.decode(buffer, 4, 4, rowStride = 3) }
        assertFailsWith<IllegalArgumentException> { decoder.decode(buffer, 4, 4, cropLeft = 1) }
        assertFailsWith<IllegalArgumentException> { decoder.decode(buffer, 4, 4, pixelStride = 2) }
        assertFailsWith<IllegalArgumentException> { decoder.decode(buffer, Int.MAX_VALUE, Int.MAX_VALUE) }
        assertFailsWith<IllegalArgumentException> { BarcodeDecoder(emptySet()) }
    }

    @Test
    fun invertedModeIsAvailableWithoutChangingNormalPayload() {
        val image = encode(" 00123456 ", BarcodeFormat.QR_CODE)
        val inverted = image.bytes.map { (255 - (it.toInt() and 255)).toByte() }.toByteArray()
        assertEquals(" 00123456 ", BarcodeDecoder(setOf(BarcodeFormat.QR_CODE), tryInverted = true)
            .decode(ByteBuffer.wrap(inverted), image.width, image.height)?.rawText)
    }

    @Test
    fun recoversResampledCameraEdgesWithoutRelaxingFormatFilter() {
        // One luminance row captured from the emulator's synthetic 00123456 Code128 image.
        val row = checkNotNull(javaClass.getResourceAsStream("/resampled-code128-row.y")).use { it.readBytes() }
        assertEquals(720, row.size)
        val bytes = ByteArray(720 * 160) { 235.toByte() }
        for (y in 40 until 120) row.copyInto(bytes, y * 720)
        val source = PlanarYUVLuminanceSource(bytes, 720, 160, 0, 0, 720, 160, false)
        assertFailsWith<NotFoundException> {
            MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(source)), mapOf(
                DecodeHintType.POSSIBLE_FORMATS to listOf(com.google.zxing.BarcodeFormat.CODE_128)))
        }
        val image = Image(bytes, 720, 160)
        for (rotation in listOf(0, 90, 180, 270)) {
            val turned = rotate(image, rotation)
            val buffer = ByteBuffer.wrap(turned.bytes)
            assertEquals(Barcode("00123456", BarcodeFormat.CODE_128), BarcodeDecoder(setOf(BarcodeFormat.CODE_128))
                .decode(buffer, turned.width, turned.height))
            assertNull(BarcodeDecoder(setOf(BarcodeFormat.QR_CODE)).decode(buffer, turned.width, turned.height))
        }
        assertEquals("00123456", BarcodeDecoder().decode(ByteBuffer.wrap(bytes), 720, 160)?.rawText)
    }

    @Test
    fun throttlesWithoutDelayingTheFirstFrame() {
        val gate = FrameGate(100)
        assertTrue(gate.shouldAnalyze(0))
        assertEquals(false, gate.shouldAnalyze(99_999_999))
        assertTrue(gate.shouldAnalyze(100_000_000))
        assertEquals(false, gate.shouldAnalyze(150_000_000))
        assertTrue(gate.shouldAnalyze(200_000_000))
        val unlimited = FrameGate(0)
        assertTrue(unlimited.shouldAnalyze(0))
        assertTrue(unlimited.shouldAnalyze(0))
    }

    private data class Image(val bytes: ByteArray, val width: Int, val height: Int)

    private fun encode(text: String, format: BarcodeFormat): Image {
        val matrix = MultiFormatWriter().encode(text, com.google.zxing.BarcodeFormat.valueOf(format.name), 600, 300)
        // DataMatrixWriter produces no quiet zone; a real label needs a white border for detection.
        val margin = 20
        val width = matrix.width + margin * 2
        val height = matrix.height + margin * 2
        val bytes = ByteArray(width * height) { 0xFF.toByte() }
        for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
            bytes[(y + margin) * width + x + margin] = if (matrix[x, y]) 0 else 0xFF.toByte()
        }
        return Image(bytes, width, height)
    }

    private fun rotate(image: Image, rotation: Int): Image {
        if (rotation == 0) return image
        val swapped = rotation == 90 || rotation == 270
        val width = if (swapped) image.height else image.width
        val height = if (swapped) image.width else image.height
        val bytes = ByteArray(image.bytes.size)
        for (y in 0 until image.height) for (x in 0 until image.width) {
            val destination = when (rotation) {
                90 -> x * image.height + image.height - y - 1
                180 -> (image.height - y - 1) * image.width + image.width - x - 1
                else -> (image.width - x - 1) * image.height + y
            }
            bytes[destination] = image.bytes[y * image.width + x]
        }
        return Image(bytes, width, height)
    }
}
