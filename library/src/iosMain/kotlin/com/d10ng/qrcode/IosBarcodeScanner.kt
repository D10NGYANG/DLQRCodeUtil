@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.d10ng.qrcode

import platform.AVFoundation.AVCaptureVideoPreviewLayer
import platform.UIKit.UIViewController

/**
 * A one-shot scanner usable from Swift, SwiftUI, or Kotlin.
 * Present [viewController], or embed it as a child with [showControls] disabled.
 * Keep this handle while controlling an embedded scanner, and call [close] when removing it.
 * All methods and [onResult] use the main thread; the host dismisses the screen on result.
 */
class IosBarcodeScanner(
    options: ScanOptions,
    showControls: Boolean,
    onResult: (ScanResult) -> Unit,
) {
    constructor(onResult: (ScanResult) -> Unit) : this(ScanOptions(), true, onResult)

    private val controller = BarcodeScannerController(options, showControls, onResult)
    val viewController: UIViewController get() = controller
    val previewLayer: AVCaptureVideoPreviewLayer get() = controller.previewLayer

    fun pause() = controller.pause()
    fun resume() = controller.resume()
    fun cancel() = controller.cancel()
    fun close() = controller.close()
    fun setTorchEnabled(enabled: Boolean) = controller.setTorchEnabled(enabled)
    fun setZoomRatio(ratio: Double) = controller.setZoomRatio(ratio)
    fun focusAt(x: Double, y: Double) = controller.focusAt(x, y)
    fun setRegionOfInterest(x: Double, y: Double, width: Double, height: Double) =
        controller.setRegionOfInterest(x, y, width, height)
}
