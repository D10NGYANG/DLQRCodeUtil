@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class, kotlin.experimental.ExperimentalNativeApi::class)

package com.d10ng.qrcode

import kotlinx.cinterop.*
import platform.AVFoundation.*
import platform.CoreGraphics.*
import platform.CoreMedia.CMTimeMake
import platform.Foundation.*
import platform.QuartzCore.CACurrentMediaTime
import platform.UIKit.*
import platform.darwin.*
import kotlin.native.ref.WeakReference

/**
 * Present directly, or embed as a child controller with [showControls] disabled.
 * All public calls and [onResult] run on the main thread. The host dismisses this controller
 * after receiving a result. A controller represents one scan; create a new one to scan again.
 * The host must supply NSCameraUsageDescription in Info.plist.
 */
internal class BarcodeScannerController(
    private val options: ScanOptions = ScanOptions(),
    private val showControls: Boolean = true,
    onResult: (ScanResult) -> Unit,
) : UIViewController(nibName = null, bundle = null) {
    val previewLayer = AVCaptureVideoPreviewLayer()

    private var callback: ((ScanResult) -> Unit)? = onResult
    private val sessionQueue = dispatch_queue_create("com.d10ng.qrcode.capture", null)
    // These three properties are confined to sessionQueue.
    private var captureSession: AVCaptureSession? = null
    private var captureDevice: AVCaptureDevice? = null
    private var metadataOutput: AVCaptureMetadataOutput? = null
    private var queueClosed = false

    // All other state is confined to the main queue.
    private var configuring = false
    private var ready = false
    private var visible = false
    private var paused = false
    private var closed = false
    private var active = false
    private var pendingDismissal = false
    private var lastMetadataTime = Double.NEGATIVE_INFINITY
    private val observers = mutableListOf<Any>()
    private val closeButton = UIButton.buttonWithType(UIButtonTypeSystem)
    private val torchButton = UIButton.buttonWithType(UIButtonTypeSystem)
    private val instruction = UILabel()
    private var torchRequested = false
    private val metadataDelegate = MetadataDelegate(this)

    init {
        modalPresentationStyle = UIModalPresentationFullScreen
    }

    override fun viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = UIColor.blackColor
        previewLayer.videoGravity = AVLayerVideoGravityResizeAspectFill
        view.layer.insertSublayer(previewLayer, 0u)
        active = UIApplication.sharedApplication.applicationState == UIApplicationState.UIApplicationStateActive
        if (showControls) {
            closeButton.setTitle("关闭", UIControlStateNormal)
            closeButton.setTitleColor(UIColor.whiteColor, UIControlStateNormal)
            closeButton.accessibilityLabel = "取消扫描"
            closeButton.addTarget(this, NSSelectorFromString("cancelScan"), UIControlEventTouchUpInside)
            torchButton.setTitle("手电筒", UIControlStateNormal)
            torchButton.setTitleColor(UIColor.whiteColor, UIControlStateNormal)
            torchButton.accessibilityLabel = "打开手电筒"
            torchButton.hidden = true
            torchButton.addTarget(this, NSSelectorFromString("toggleTorch"), UIControlEventTouchUpInside)
            instruction.text = "扫描二维码或条形码"
            instruction.textColor = UIColor.whiteColor
            instruction.textAlignment = NSTextAlignmentCenter
            instruction.font = UIFont.systemFontOfSize(16.0)
            view.addSubview(closeButton)
            view.addSubview(torchButton)
            view.addSubview(instruction)
        }
        observe(UIApplicationWillResignActiveNotification) {
            active = false
            updateRunning()
        }
        observe(UIApplicationDidBecomeActiveNotification) {
            active = true
            if (visible && !paused) prepareCamera()
            updateRunning()
        }
    }

    override fun viewDidAppear(animated: Boolean) {
        super.viewDidAppear(animated)
        pendingDismissal = false
        visible = true
        prepareCamera()
        updateRunning()
    }

    override fun viewWillDisappear(animated: Boolean) {
        visible = false
        updateRunning()
        pendingDismissal = isBeingDismissed() || isMovingFromParentViewController() ||
            navigationController?.isBeingDismissed() == true
        super.viewWillDisappear(animated)
    }

    override fun viewDidDisappear(animated: Boolean) {
        super.viewDidDisappear(animated)
        // A cancelled interactive pop reappears instead of completing disappearance.
        if (pendingDismissal) cancel()
    }

    override fun viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        previewLayer.frame = view.bounds
        val width = view.bounds.useContents { size.width }
        val height = view.bounds.useContents { size.height }
        val top = view.safeAreaInsets.useContents { top }
        val bottom = view.safeAreaInsets.useContents { bottom }
        closeButton.setFrame(CGRectMake(12.0, top + 8.0, 72.0, 48.0))
        torchButton.setFrame(CGRectMake(width - 104.0, top + 8.0, 92.0, 48.0))
        instruction.setFrame(CGRectMake(16.0, height - bottom - 72.0, width - 32.0, 44.0))
        val connection = previewLayer.connection ?: return
        val orientation = view.window?.windowScene?.interfaceOrientation ?: UIInterfaceOrientationPortrait
        val modernRotation = NSProcessInfo.processInfo.isOperatingSystemAtLeastVersion(cValue {
            majorVersion = 17
            minorVersion = 0
            patchVersion = 0
        })
        if (modernRotation) {
            val angle = when (orientation) {
                UIInterfaceOrientationLandscapeLeft -> 0.0
                UIInterfaceOrientationLandscapeRight -> 180.0
                UIInterfaceOrientationPortraitUpsideDown -> 270.0
                else -> 90.0
            }
            if (connection.isVideoRotationAngleSupported(angle)) connection.videoRotationAngle = angle
        } else if (connection.isVideoOrientationSupported()) {
            connection.videoOrientation = when (orientation) {
                UIInterfaceOrientationLandscapeLeft -> AVCaptureVideoOrientationLandscapeLeft
                UIInterfaceOrientationLandscapeRight -> AVCaptureVideoOrientationLandscapeRight
                UIInterfaceOrientationPortraitUpsideDown -> AVCaptureVideoOrientationPortraitUpsideDown
                else -> AVCaptureVideoOrientationPortrait
            }
        }
    }

    fun pause() {
        checkMainThread()
        paused = true
        updateRunning()
    }

    fun resume() {
        checkMainThread()
        if (closed) return
        paused = false
        if (visible) prepareCamera()
        updateRunning()
    }

    fun cancel() {
        checkMainThread()
        finish(ScanResult.Cancelled)
    }

    /** Release a custom embedded scanner when removing it; emits Cancelled if unfinished. */
    fun close() = cancel()

    /** Unsupported hardware leaves the torch off. */
    fun setTorchEnabled(enabled: Boolean) {
        checkMainThread()
        if (closed || !ready || !visible || !active || paused) return
        torchRequested = enabled
        torchButton.setTitle(if (enabled) "关闭手电筒" else "手电筒", UIControlStateNormal)
        torchButton.accessibilityLabel = if (enabled) "关闭手电筒" else "打开手电筒"
        withDevice { device ->
            val mode = if (enabled) AVCaptureTorchModeOn else AVCaptureTorchModeOff
            if (device.hasTorch && device.isTorchModeSupported(mode)) device.torchMode = mode
        }
    }

    /** Ratios are clamped to the camera's supported range. */
    fun setZoomRatio(ratio: Double) {
        checkMainThread()
        require(ratio.isFinite() && ratio >= 1.0) { "Zoom ratio must be finite and >= 1" }
        if (closed || !ready) return
        withDevice { device ->
            device.videoZoomFactor = ratio.coerceIn(device.minAvailableVideoZoomFactor, device.maxAvailableVideoZoomFactor)
        }
    }

    /** Focus at a point in this controller's view coordinates, for custom tap-to-focus UI. */
    fun focusAt(x: Double, y: Double) {
        checkMainThread()
        require(x.isFinite() && y.isFinite()) { "Focus point must be finite" }
        if (closed || !ready) return
        val point = previewLayer.captureDevicePointOfInterestForPoint(CGPointMake(x, y))
        withDevice { device ->
            if (device.isFocusPointOfInterestSupported() && device.isFocusModeSupported(AVCaptureFocusModeAutoFocus)) {
                device.focusPointOfInterest = point
                device.focusMode = AVCaptureFocusModeAutoFocus
            }
            if (device.isExposurePointOfInterestSupported() && device.isExposureModeSupported(AVCaptureExposureModeContinuousAutoExposure)) {
                device.exposurePointOfInterest = point
                device.exposureMode = AVCaptureExposureModeContinuousAutoExposure
            }
        }
    }

    /** Restrict recognition to a rectangle in view coordinates; call after layout. */
    fun setRegionOfInterest(x: Double, y: Double, width: Double, height: Double) {
        checkMainThread()
        require(listOf(x, y, width, height).all { it.isFinite() } && width > 0 && height > 0) {
            "Scan region must be a finite rectangle with positive dimensions"
        }
        if (closed || !ready) return
        val rect = previewLayer.metadataOutputRectOfInterestForRect(CGRectMake(x, y, width, height))
        val clipped = CGRectIntersection(rect, CGRectMake(0.0, 0.0, 1.0, 1.0))
        require(!CGRectIsEmpty(clipped) && !CGRectIsNull(clipped)) { "Scan region must intersect the preview" }
        dispatch_async(sessionQueue) {
            if (!queueClosed) metadataOutput?.rectOfInterest = clipped
        }
    }

    @ObjCAction
    fun cancelScan() = cancel()

    @ObjCAction
    fun toggleTorch() = setTorchEnabled(!torchRequested)

    private fun onMetadata(didOutputMetadataObjects: List<*>) {
        if (closed || !visible || !active || paused) return
        val now = CACurrentMediaTime()
        if ((now - lastMetadataTime) * 1000 < options.scanIntervalMillis) return
        lastMetadataTime = now
        for (item in didOutputMetadataObjects) {
            val code = item as? AVMetadataMachineReadableCodeObject ?: continue
            val text = code.stringValue ?: continue
            val barcode = iosBarcode(code.type ?: continue, text, options.formats) ?: continue
            finish(ScanResult.Success(barcode))
            return
        }
    }

    private fun prepareCamera() {
        if (closed || ready || configuring || !visible || !active || paused) return
        val usage = NSBundle.mainBundle.objectForInfoDictionaryKey("NSCameraUsageDescription") as? String
        if (usage.isNullOrBlank()) {
            finish(ScanResult.Failure(ScanError.INVALID_OPTIONS, "Host Info.plist must contain NSCameraUsageDescription"))
            return
        }
        when (AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo)) {
            AVAuthorizationStatusAuthorized -> configureCamera()
            AVAuthorizationStatusNotDetermined -> {
                configuring = true
                val weak = WeakReference(this)
                AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) { granted ->
                    dispatch_async(dispatch_get_main_queue()) {
                        val scanner = weak.get() ?: return@dispatch_async
                        scanner.configuring = false
                        if (!scanner.closed) {
                            if (granted) scanner.prepareCamera()
                            else scanner.finish(ScanResult.Failure(ScanError.PERMISSION_DENIED))
                        }
                    }
                }
            }
            else -> finish(ScanResult.Failure(ScanError.PERMISSION_DENIED))
        }
    }

    private fun configureCamera() {
        configuring = true
        dispatch_async(sessionQueue) {
            if (queueClosed) return@dispatch_async
            val position = if (options.cameraFacing == CameraFacing.BACK) AVCaptureDevicePositionBack else AVCaptureDevicePositionFront
            val device = AVCaptureDevice.defaultDeviceWithDeviceType(AVCaptureDeviceTypeBuiltInWideAngleCamera, AVMediaTypeVideo, position)
            if (device == null) {
                failFromQueue(ScanError.CAMERA_UNAVAILABLE, "No camera is available")
                return@dispatch_async
            }
            val input = AVCaptureDeviceInput.deviceInputWithDevice(device, null)
            if (input == null) {
                failFromQueue(ScanError.CAMERA_ERROR, "Cannot open camera input")
                return@dispatch_async
            }
            val session = AVCaptureSession()
            val output = AVCaptureMetadataOutput()
            captureSession = session
            captureDevice = device
            metadataOutput = output
            session.beginConfiguration()
            var failure: ScanResult.Failure? = null
            try {
                if (session.canSetSessionPreset(AVCaptureSessionPreset1280x720)) session.sessionPreset = AVCaptureSessionPreset1280x720
                if (!session.canAddInput(input) || !session.canAddOutput(output)) {
                    failure = ScanResult.Failure(ScanError.CAMERA_ERROR, "Camera metadata output is unavailable")
                } else {
                    session.addInput(input)
                    session.addOutput(output)
                    val available = output.availableMetadataObjectTypes.toSet()
                    val types = options.formats.mapNotNull { it.metadataType() }.distinct()
                    if (types.isEmpty() || !available.containsAll(types)) {
                        failure = ScanResult.Failure(ScanError.UNSUPPORTED_FORMAT, "The selected camera cannot recognize every requested format")
                    } else {
                        output.metadataObjectTypes = types
                        output.setMetadataObjectsDelegate(metadataDelegate, dispatch_get_main_queue())
                        configureFrameRate(device)
                    }
                }
            } finally {
                session.commitConfiguration()
            }
            val result = failure
            dispatch_async(dispatch_get_main_queue()) {
                configuring = false
                if (closed) return@dispatch_async
                if (result != null) {
                    finish(result)
                } else {
                    previewLayer.session = session
                    ready = true
                    torchButton.hidden = !device.hasTorch
                    observe(AVCaptureSessionRuntimeErrorNotification, session) {
                        finish(ScanResult.Failure(ScanError.CAMERA_ERROR, "Camera capture stopped unexpectedly"))
                    }
                    observe(AVCaptureSessionWasInterruptedNotification, session) {
                        if (active && visible && !paused) {
                            finish(ScanResult.Failure(ScanError.CAMERA_UNAVAILABLE, "Camera capture was interrupted"))
                        }
                    }
                    view.setNeedsLayout()
                    updateRunning()
                }
            }
        }
    }

    private fun updateRunning() {
        val shouldRun = ready && visible && active && !paused && !closed
        if (!shouldRun) {
            torchRequested = false
            torchButton.setTitle("手电筒", UIControlStateNormal)
            torchButton.accessibilityLabel = "打开手电筒"
        }
        dispatch_async(sessionQueue) {
            val session = captureSession ?: return@dispatch_async
            if (shouldRun && !queueClosed) {
                if (!session.running) session.startRunning()
            } else {
                turnOffTorch()
                if (session.running) session.stopRunning()
            }
        }
    }

    private fun withDevice(action: (AVCaptureDevice) -> Unit) {
        dispatch_async(sessionQueue) {
            if (queueClosed) return@dispatch_async
            val device = captureDevice ?: return@dispatch_async
            if (!device.lockForConfiguration(null)) return@dispatch_async
            try { action(device) } finally { device.unlockForConfiguration() }
        }
    }

    private fun configureFrameRate(device: AVCaptureDevice) {
        val ranges = device.activeFormat.videoSupportedFrameRateRanges.filterIsInstance<AVFrameRateRange>()
        val requested = if (options.scanIntervalMillis == 0L) null else (1000.0 / options.scanIntervalMillis).coerceAtMost(30.0)
        val range = ranges.minByOrNull { range ->
            if (requested == null) 0.0 else kotlin.math.abs(requested - requested.coerceIn(range.minFrameRate, range.maxFrameRate))
        }
        if (!device.lockForConfiguration(null)) return
        try {
            if (requested != null && range != null) {
                val fps = requested.coerceIn(range.minFrameRate, range.maxFrameRate)
                val duration = CMTimeMake(1_000_000, (fps * 1_000_000).toInt())
                device.activeVideoMaxFrameDuration = duration
                device.activeVideoMinFrameDuration = duration
            }
            if (device.isFocusModeSupported(AVCaptureFocusModeContinuousAutoFocus)) {
                device.focusMode = AVCaptureFocusModeContinuousAutoFocus
            }
        } finally {
            device.unlockForConfiguration()
        }
    }

    private fun turnOffTorch() {
        val device = captureDevice ?: return
        if (!device.hasTorch || !device.isTorchModeSupported(AVCaptureTorchModeOff) || !device.lockForConfiguration(null)) return
        try { device.torchMode = AVCaptureTorchModeOff } finally { device.unlockForConfiguration() }
    }

    private fun failFromQueue(error: ScanError, message: String) {
        dispatch_async(dispatch_get_main_queue()) { finish(ScanResult.Failure(error, message)) }
    }

    private fun finish(result: ScanResult) {
        if (closed) return
        closed = true
        ready = false
        val completion = callback
        callback = null
        observers.forEach { NSNotificationCenter.defaultCenter.removeObserver(it) }
        observers.clear()
        previewLayer.session = null
        dispatch_async(sessionQueue) {
            queueClosed = true
            turnOffTorch()
            metadataOutput?.setMetadataObjectsDelegate(null, null)
            captureSession?.let { session ->
                if (session.running) session.stopRunning()
                session.inputs.toList().forEach { session.removeInput(it as AVCaptureInput) }
                session.outputs.toList().forEach { session.removeOutput(it as AVCaptureOutput) }
            }
            metadataOutput = null
            captureDevice = null
            captureSession = null
            dispatch_async(dispatch_get_main_queue()) { completion?.invoke(result) }
        }
    }

    private fun observe(name: String?, source: Any? = null, action: BarcodeScannerController.() -> Unit) {
        val weak = WeakReference(this)
        observers += NSNotificationCenter.defaultCenter.addObserverForName(name, source, NSOperationQueue.mainQueue) {
            weak.get()?.let { if (!it.closed) it.action() }
        }
    }

    private fun checkMainThread() = check(NSThread.isMainThread) { "Scanner must be controlled on the main thread" }

    private class MetadataDelegate(scanner: BarcodeScannerController) : NSObject(), AVCaptureMetadataOutputObjectsDelegateProtocol {
        private val scanner = WeakReference(scanner)

        override fun captureOutput(output: AVCaptureOutput, didOutputMetadataObjects: List<*>, fromConnection: AVCaptureConnection) {
            scanner.get()?.onMetadata(didOutputMetadataObjects)
        }
    }
}
