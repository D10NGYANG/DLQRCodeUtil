@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.d10ng.qrcode

import kotlin.test.*
import platform.Foundation.*

class IosBarcodeScannerTest {
    @Test fun repeatedCloseDeliversExactlyOneCancellationOnMainThread() {
        val results = mutableListOf<ScanResult>()
        val scanner = IosBarcodeScanner {
            assertTrue(NSThread.isMainThread)
            results += it
        }
        scanner.close()
        scanner.cancel()
        scanner.resume()
        val deadline = NSDate.dateWithTimeIntervalSinceNow(2.0)
        while (results.isEmpty() && deadline.timeIntervalSinceNow > 0) {
            NSRunLoop.mainRunLoop.runUntilDate(NSDate.dateWithTimeIntervalSinceNow(0.01))
        }
        assertEquals(listOf<ScanResult>(ScanResult.Cancelled), results)
        scanner.close()
        NSRunLoop.mainRunLoop.runUntilDate(NSDate.dateWithTimeIntervalSinceNow(0.02))
        assertEquals(1, results.size)
    }
}
