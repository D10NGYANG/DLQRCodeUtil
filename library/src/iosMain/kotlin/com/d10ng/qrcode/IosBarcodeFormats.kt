@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.d10ng.qrcode

import platform.AVFoundation.*

internal fun BarcodeFormat.metadataType(): String? = when (this) {
    BarcodeFormat.QR_CODE -> AVMetadataObjectTypeQRCode
    BarcodeFormat.CODE_128 -> AVMetadataObjectTypeCode128Code
    BarcodeFormat.CODE_39 -> AVMetadataObjectTypeCode39Code
    BarcodeFormat.CODE_93 -> AVMetadataObjectTypeCode93Code
    BarcodeFormat.EAN_13, BarcodeFormat.UPC_A -> AVMetadataObjectTypeEAN13Code
    BarcodeFormat.EAN_8 -> AVMetadataObjectTypeEAN8Code
    BarcodeFormat.UPC_E -> AVMetadataObjectTypeUPCECode
    BarcodeFormat.ITF -> AVMetadataObjectTypeInterleaved2of5Code
    BarcodeFormat.CODABAR -> AVMetadataObjectTypeCodabarCode
    BarcodeFormat.DATA_MATRIX -> AVMetadataObjectTypeDataMatrixCode
    BarcodeFormat.PDF_417 -> AVMetadataObjectTypePDF417Code
    BarcodeFormat.AZTEC -> AVMetadataObjectTypeAztecCode
}

/** Match ZXing: remove only EAN-13's UPC-A prefix; preserve zeros in the 12-digit payload. */
internal fun iosBarcode(type: String, text: String, requested: Set<BarcodeFormat>): Barcode? {
    if (type == AVMetadataObjectTypeEAN13Code && BarcodeFormat.UPC_A in requested &&
        text.length == 13 && text.startsWith('0')) {
        return Barcode(text.drop(1), BarcodeFormat.UPC_A)
    }
    val format = when (type) {
        AVMetadataObjectTypeEAN13Code -> when {
            BarcodeFormat.EAN_13 in requested -> BarcodeFormat.EAN_13
            else -> return null
        }
        AVMetadataObjectTypeITF14Code -> BarcodeFormat.ITF
        else -> requested.firstOrNull { it.metadataType() == type } ?: return null
    }
    if (format !in requested) return null
    return Barcode(rawText = text, format = format)
}
