package com.d10ng.qrcode

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.activity.result.contract.ActivityResultContract

/** Register with Activity Result, then launch [ScanOptions] to show the built-in scanner. */
class ScanContract : ActivityResultContract<ScanOptions, ScanResult>() {
    override fun createIntent(context: Context, input: ScanOptions): Intent =
        Intent(context, BarcodeScanActivity::class.java)
            .putExtra(FORMATS, input.formats.map { it.name }.toTypedArray())
            .putExtra(FACING, input.cameraFacing.name)
            .putExtra(INTERVAL, input.scanIntervalMillis)

    override fun parseResult(resultCode: Int, intent: Intent?): ScanResult {
        if (resultCode != Activity.RESULT_OK) return ScanResult.Cancelled
        if (intent == null) return invalidResult()
        return try {
            when (intent.getStringExtra(RESULT)) {
                "success" -> {
                    val text = intent.getStringExtra(TEXT) ?: return invalidResult()
                    val format = BarcodeFormat.valueOf(intent.getStringExtra(FORMAT) ?: return invalidResult())
                    ScanResult.Success(Barcode(text, format))
                }
                "failure" -> ScanResult.Failure(
                    ScanError.valueOf(intent.getStringExtra(ERROR) ?: return invalidResult()),
                    intent.getStringExtra(MESSAGE),
                )
                else -> invalidResult()
            }
        } catch (_: IllegalArgumentException) {
            invalidResult()
        }
    }

    private fun invalidResult() = ScanResult.Failure(ScanError.CAMERA_ERROR, "Invalid scanner result")

    internal companion object {
        private const val PREFIX = "com.d10ng.qrcode."
        const val FORMATS = PREFIX + "formats"
        const val FACING = PREFIX + "facing"
        const val INTERVAL = PREFIX + "interval"
        const val RESULT = PREFIX + "result"
        const val TEXT = PREFIX + "text"
        const val FORMAT = PREFIX + "format"
        const val ERROR = PREFIX + "error"
        const val MESSAGE = PREFIX + "message"

        fun readOptions(intent: Intent): ScanOptions = ScanOptions(
            formats = intent.getStringArrayExtra(FORMATS)?.map { BarcodeFormat.valueOf(it) }?.toSet()
                ?: BarcodeFormat.entries.toSet(),
            cameraFacing = intent.getStringExtra(FACING)?.let { CameraFacing.valueOf(it) } ?: CameraFacing.BACK,
            scanIntervalMillis = intent.getLongExtra(INTERVAL, 100),
        )

        fun resultIntent(result: ScanResult): Intent = Intent().apply {
            when (result) {
                is ScanResult.Success -> {
                    putExtra(RESULT, "success")
                    putExtra(TEXT, result.barcode.rawText)
                    putExtra(FORMAT, result.barcode.format.name)
                }
                is ScanResult.Failure -> {
                    putExtra(RESULT, "failure")
                    putExtra(ERROR, result.error.name)
                    putExtra(MESSAGE, result.message)
                }
                ScanResult.Cancelled -> Unit
            }
        }
    }
}
