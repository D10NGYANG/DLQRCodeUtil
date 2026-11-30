package com.d10ng.qrcode

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ScanModelsTest {
    @Test fun optionsOwnTheirFormatSnapshot() {
        val input = mutableSetOf(BarcodeFormat.QR_CODE)
        val options = ScanOptions(input)
        input.clear()
        assertEquals(setOf(BarcodeFormat.QR_CODE), options.formats)
    }
    @Test fun invalidConfigurationsAreRejected() {
        assertFailsWith<IllegalArgumentException> { ScanOptions(emptySet()) }
        assertFailsWith<IllegalArgumentException> { ScanOptions(scanIntervalMillis = -1) }
        assertFailsWith<IllegalArgumentException> { ScanOptions(scanIntervalMillis = 10_001) }
    }
    @Test fun originalPayloadIsPreserved() {
        val result = ScanResult.Success(Barcode(" 00123456\n", BarcodeFormat.CODE_128))
        assertEquals(" 00123456\n", result.barcode.rawText)
    }
}
