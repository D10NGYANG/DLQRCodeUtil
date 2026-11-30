package com.d10ng.qrcode

import com.google.zxing.BinaryBitmap
import com.google.zxing.Binarizer
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.common.BitArray
import com.google.zxing.common.BitMatrix
import com.google.zxing.oned.MultiFormatOneDReader
import java.nio.ByteBuffer

/**
 * Offline, reusable decoder for an 8-bit luminance plane. Calls are serialized internally.
 * [tryHarder] and [tryInverted] are opt-in because each can increase work per frame.
 * No match returns null; invalid plane geometry throws [IllegalArgumentException].
 */
class BarcodeDecoder(
    formats: Set<BarcodeFormat> = BarcodeFormat.entries.toSet(),
    tryHarder: Boolean = false,
    private val tryInverted: Boolean = false,
) {
    private val formats = formats.toSet().also { require(it.isNotEmpty()) }
    private val hints = buildMap<DecodeHintType, Any> {
        put(DecodeHintType.POSSIBLE_FORMATS, formats.map { com.google.zxing.BarcodeFormat.valueOf(it.name) })
        if (tryHarder) put(DecodeHintType.TRY_HARDER, true)
    }
    private val reader = MultiFormatReader().apply { setHints(hints) }
    private val linearFormats = formats.filter {
        it !in setOf(BarcodeFormat.QR_CODE, BarcodeFormat.DATA_MATRIX, BarcodeFormat.AZTEC, BarcodeFormat.PDF_417)
    }
    private val linearReader = if (linearFormats.isEmpty()) null else MultiFormatOneDReader(hints +
        (DecodeHintType.POSSIBLE_FORMATS to linearFormats.map { com.google.zxing.BarcodeFormat.valueOf(it.name) }))
    private var packed = ByteArray(0)
    private var rotated = ByteArray(0)

    /**
     * [luminance]'s current position is the plane origin and is left unchanged.
     * [rotationDegrees] is the clockwise rotation required to make the image upright.
     * Crop coordinates refer to the unrotated image. The last row need not contain trailing padding.
     */
    @Synchronized
    fun decode(
        luminance: ByteBuffer,
        width: Int,
        height: Int,
        rowStride: Int = width,
        pixelStride: Int = 1,
        rotationDegrees: Int = 0,
        cropLeft: Int = 0,
        cropTop: Int = 0,
        cropWidth: Int = width,
        cropHeight: Int = height,
    ): Barcode? {
        require(width > 0 && height > 0 && pixelStride > 0 && rowStride > 0)
        require(rotationDegrees in 0..270 && rotationDegrees % 90 == 0) { "Rotation must be 0, 90, 180 or 270" }
        require(cropLeft >= 0 && cropTop >= 0 && cropWidth > 0 && cropHeight > 0)
        require(cropLeft.toLong() + cropWidth <= width && cropTop.toLong() + cropHeight <= height)
        require(rowStride.toLong() >= (width - 1L) * pixelStride + 1)
        val pixels = cropWidth.toLong() * cropHeight
        require(pixels <= 16_777_216) { "Crop exceeds the 16-megapixel decoding limit" }
        val origin = luminance.position()
        val last = origin.toLong() + (cropTop.toLong() + cropHeight - 1) * rowStride +
            (cropLeft.toLong() + cropWidth - 1) * pixelStride
        require(last < luminance.limit()) { "Luminance buffer is smaller than its geometry" }
        val size = pixels.toInt()
        if (packed.size != size) packed = ByteArray(size)
        val plane = luminance.duplicate()
        for (y in 0 until cropHeight) {
            val sourceRow = origin + (cropTop + y) * rowStride + cropLeft * pixelStride
            val targetRow = y * cropWidth
            if (pixelStride == 1) {
                plane.position(sourceRow)
                plane.get(packed, targetRow, cropWidth)
            } else {
                for (x in 0 until cropWidth) packed[targetRow + x] = plane.get(sourceRow + x * pixelStride)
            }
        }
        var data = packed
        var uprightWidth = cropWidth
        var uprightHeight = cropHeight
        if (rotationDegrees != 0) {
            if (rotated.size != size) rotated = ByteArray(size)
            rotate(packed, rotated, cropWidth, cropHeight, rotationDegrees)
            data = rotated
            if (rotationDegrees == 90 || rotationDegrees == 270) {
                uprightWidth = cropHeight
                uprightHeight = cropWidth
            }
        }
        decodePacked(data, uprightWidth, uprightHeight)?.let { return it }
        // A correctly oriented camera frame may still contain a vertical one-dimensional label.
        if (linearReader != null) {
            val target = if (data === packed) {
                if (rotated.size != size) rotated = ByteArray(size)
                rotated
            } else packed
            rotate(data, target, uprightWidth, uprightHeight, 90)
            decodePacked(target, uprightHeight, uprightWidth, linearOnly = true)?.let { return it }
            // Camera resampling can create faint edge pixels that ZXing's global row threshold
            // promotes to false bars. Local thresholds recover them without scanning every row.
            decodePacked(data, uprightWidth, uprightHeight, linearOnly = true, localThreshold = true)?.let { return it }
            return decodePacked(target, uprightHeight, uprightWidth, linearOnly = true, localThreshold = true)
        }
        return null
    }

    private fun decodePacked(
        data: ByteArray,
        width: Int,
        height: Int,
        linearOnly: Boolean = false,
        localThreshold: Boolean = false,
    ): Barcode? {
        val source = PlanarYUVLuminanceSource(data, width, height, 0, 0, width, height, false)
        for (inverted in 0..if (tryInverted) 1 else 0) {
            try {
                val luminance = if (inverted == 1) source.invert() else source
                val bitmap = BinaryBitmap(if (localThreshold) MatrixRowBinarizer(luminance) else HybridBinarizer(luminance))
                val result = if (linearOnly) checkNotNull(linearReader).decode(bitmap, hints) else reader.decodeWithState(bitmap)
                val format = BarcodeFormat.valueOf(result.barcodeFormat.name)
                if (format in formats) return Barcode(result.text, format)
            } catch (_: ReaderException) {
                // No decodable barcode is normal for most camera frames.
            } finally {
                if (linearOnly) linearReader?.reset() else reader.reset()
            }
        }
        return null
    }

    private fun rotate(source: ByteArray, target: ByteArray, width: Int, height: Int, degrees: Int) {
        for (y in 0 until height) for (x in 0 until width) {
            val destination = when (degrees) {
                90 -> x * height + height - y - 1
                180 -> (height - y - 1) * width + width - x - 1
                else -> (width - x - 1) * height + y
            }
            target[destination] = source[y * width + x]
        }
    }
}

private class MatrixRowBinarizer(source: LuminanceSource) : Binarizer(source) {
    private val local = HybridBinarizer(source)
    override fun getBlackRow(y: Int, row: BitArray?): BitArray = local.blackMatrix.getRow(y, row)
    override fun getBlackMatrix(): BitMatrix = local.blackMatrix
    override fun createBinarizer(source: LuminanceSource): Binarizer = MatrixRowBinarizer(source)
}
