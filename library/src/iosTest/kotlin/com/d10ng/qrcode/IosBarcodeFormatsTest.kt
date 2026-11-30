@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.d10ng.qrcode

import kotlin.test.*
import platform.AVFoundation.*

class IosBarcodeFormatsTest {
    @Test fun preservesSerialNumberAndFiltersFormats() {
        assertEquals(Barcode("00123456", BarcodeFormat.CODE_128), iosBarcode(AVMetadataObjectTypeCode128Code!!, "00123456", setOf(BarcodeFormat.CODE_128)))
        assertNull(iosBarcode(AVMetadataObjectTypeCode128Code!!, "00123456", setOf(BarcodeFormat.QR_CODE)))
    }

    @Test fun upcARemovesOnlyTheMetadataPrefixAndPreservesPayloadZeros() {
        val text = "0012345678905"
        assertEquals(Barcode("012345678905", BarcodeFormat.UPC_A), iosBarcode(AVMetadataObjectTypeEAN13Code!!, text, setOf(BarcodeFormat.UPC_A)))
        assertEquals(Barcode("012345678905", BarcodeFormat.UPC_A), iosBarcode(AVMetadataObjectTypeEAN13Code!!, text, setOf(BarcodeFormat.UPC_A, BarcodeFormat.EAN_13)))
        assertEquals(Barcode(text, BarcodeFormat.EAN_13), iosBarcode(AVMetadataObjectTypeEAN13Code!!, text, setOf(BarcodeFormat.EAN_13)))
        assertNull(iosBarcode(AVMetadataObjectTypeEAN13Code!!, "1234567890128", setOf(BarcodeFormat.UPC_A)))
    }

    @Test fun itf14StillRequiresItfToBeRequested() {
        assertNull(iosBarcode(AVMetadataObjectTypeITF14Code!!, "12345678901231", setOf(BarcodeFormat.QR_CODE)))
        assertEquals(BarcodeFormat.ITF, iosBarcode(AVMetadataObjectTypeITF14Code!!, "12345678901231", setOf(BarcodeFormat.ITF))?.format)
    }
}
