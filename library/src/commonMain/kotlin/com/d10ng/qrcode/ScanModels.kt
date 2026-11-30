package com.d10ng.qrcode

/** Portable formats supported by both mobile backends. */
enum class BarcodeFormat {
    QR_CODE, CODE_128, CODE_39, CODE_93, EAN_13, EAN_8, UPC_A, UPC_E,
    ITF, CODABAR, DATA_MATRIX, PDF_417, AZTEC,
}

enum class CameraFacing { BACK, FRONT }

/** Decoded payload, with whitespace and significant leading zeros preserved.
 * UPC-A uses its standard 12 digits on both platforms (AVFoundation's extra EAN-13 zero is removed).
 */
data class Barcode(val rawText: String, val format: BarcodeFormat)

/** Restrict [formats] when the label format is known to reduce decoding work. */
class ScanOptions(
    formats: Set<BarcodeFormat> = BarcodeFormat.entries.toSet(),
    val cameraFacing: CameraFacing = CameraFacing.BACK,
    val scanIntervalMillis: Long = 100,
) {
    val formats: Set<BarcodeFormat> = formats.toSet()

    init {
        require(this.formats.isNotEmpty()) { "At least one barcode format is required" }
        require(scanIntervalMillis in 0..10_000) { "scanIntervalMillis must be in 0..10000" }
    }
}

enum class ScanError {
    PERMISSION_DENIED, CAMERA_UNAVAILABLE, CAMERA_ERROR, INVALID_OPTIONS, UNSUPPORTED_FORMAT,
}

sealed class ScanResult {
    data class Success(val barcode: Barcode) : ScanResult()
    data object Cancelled : ScanResult()
    data class Failure(val error: ScanError, val message: String? = null) : ScanResult()
}
