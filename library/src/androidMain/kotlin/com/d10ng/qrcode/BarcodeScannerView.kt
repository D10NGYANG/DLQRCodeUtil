package com.d10ng.qrcode

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.util.Size
import android.view.Surface
import android.widget.FrameLayout
import androidx.annotation.MainThread
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.FocusMeteringResult
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.Observer
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Native preview for a custom scanner UI. Obtain CAMERA permission before binding.
 * One bind delivers at most one result and then releases its camera use cases.
 * All public methods must be called on the main thread. Detaching closes the session;
 * call [bindToLifecycle] again after reattaching if another scan is wanted.
 */
class BarcodeScannerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr), AutoCloseable {
    /** Hosts may configure preview scaling or add their own overlay above this view. */
    val previewView = PreviewView(context).apply {
        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        scaleType = PreviewView.ScaleType.FILL_CENTER
    }
    var camera: Camera? = null
        private set
    val hasFlashUnit: Boolean get() = camera?.cameraInfo?.hasFlashUnit() == true

    private val mainExecutor = ContextCompat.getMainExecutor(context)
    private val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    private var generation = 0
    private var callback: ((ScanResult) -> Unit)? = null
    private var owner: LifecycleOwner? = null
    private var provider: ProcessCameraProvider? = null
    private var preview: Preview? = null
    private var analysis: ImageAnalysis? = null
    private var analyzer: BarcodeAnalyzer? = null
    private var executor: ExecutorService? = null
    private var cameraObserver: Observer<CameraState>? = null
    private var displayRegistered = false
    private val lifecycleObserver = object : DefaultLifecycleObserver {
        override fun onDestroy(owner: LifecycleOwner) { close() }
    }
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (display?.displayId == displayId) updateRotation()
        }
    }

    init { addView(previewView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)) }

    @MainThread
    fun bindToLifecycle(
        owner: LifecycleOwner,
        options: ScanOptions = ScanOptions(),
        onResult: (ScanResult) -> Unit,
    ) {
        checkMainThread()
        close()
        val current = generation
        callback = onResult
        if (owner.lifecycle.currentState == Lifecycle.State.DESTROYED) {
            finish(current, ScanResult.Failure(ScanError.CAMERA_ERROR, "Lifecycle is already destroyed"))
            return
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            finish(current, ScanResult.Failure(ScanError.PERMISSION_DENIED))
            return
        }
        this.owner = owner
        owner.lifecycle.addObserver(lifecycleObserver)
        displayManager.registerDisplayListener(displayListener, Handler(Looper.getMainLooper()))
        displayRegistered = true
        val cameraProvider = ProcessCameraProvider.getInstance(context)
        cameraProvider.addListener({
            if (current != generation || owner.lifecycle.currentState == Lifecycle.State.DESTROYED) return@addListener
            try {
                val acquiredProvider = cameraProvider.get()
                provider = acquiredProvider
                val selector = CameraSelector.Builder().requireLensFacing(
                    if (options.cameraFacing == CameraFacing.BACK) CameraSelector.LENS_FACING_BACK else CameraSelector.LENS_FACING_FRONT
                ).build()
                if (!acquiredProvider.hasCamera(selector)) {
                    finish(current, ScanResult.Failure(ScanError.CAMERA_UNAVAILABLE))
                    return@addListener
                }
                val rotation = display?.rotation ?: Surface.ROTATION_0
                val previewUseCase = Preview.Builder().setTargetRotation(rotation).build()
                preview = previewUseCase
                previewUseCase.setSurfaceProvider(previewView.surfaceProvider)
                val analysisUseCase = ImageAnalysis.Builder()
                    .setTargetRotation(rotation)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setResolutionSelector(ResolutionSelector.Builder()
                        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                        .setResolutionStrategy(ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
                        .build())
                    .build()
                analysis = analysisUseCase
                val analysisExecutor = Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "DLQRCode-analysis") }
                executor = analysisExecutor
                val frameAnalyzer = BarcodeAnalyzer(options) { result ->
                    mainExecutor.execute { finish(current, result) }
                }
                analyzer = frameAnalyzer
                analysisUseCase.setAnalyzer(analysisExecutor, frameAnalyzer)
                val boundCamera = acquiredProvider.bindToLifecycle(owner, selector, previewUseCase, analysisUseCase)
                camera = boundCamera
                val observer = Observer<CameraState> { state ->
                    // Recoverable camera-in-use errors are left to CameraX's lifecycle-aware retry.
                    if (state.error?.type == CameraState.ErrorType.CRITICAL) {
                        finish(current, ScanResult.Failure(ScanError.CAMERA_ERROR, "Camera failed (${state.error?.code})"))
                    }
                }
                cameraObserver = observer
                boundCamera.cameraInfo.cameraState.observe(owner, observer)
            } catch (exception: Exception) {
                val error = if (exception is SecurityException) ScanError.PERMISSION_DENIED else ScanError.CAMERA_ERROR
                finish(current, ScanResult.Failure(error, "Unable to start camera (${exception.javaClass.simpleName})"))
            }
        }, mainExecutor)
    }

    /** Returns null when the session has no flash unit or is not ready. */
    @MainThread
    fun setTorchEnabled(enabled: Boolean): ListenableFuture<Void>? {
        checkMainThread()
        return camera?.takeIf { it.cameraInfo.hasFlashUnit() }?.cameraControl?.enableTorch(enabled)
    }

    /** The future reports unsupported ratios or a camera session that has closed. */
    @MainThread
    fun setZoomRatio(ratio: Float): ListenableFuture<Void>? {
        checkMainThread()
        require(ratio.isFinite() && ratio > 0) { "Zoom ratio must be finite and positive" }
        return camera?.cameraControl?.setZoomRatio(ratio)
    }

    /** Focus coordinates are local to [previewView]. */
    @MainThread
    fun focusAt(x: Float, y: Float): ListenableFuture<FocusMeteringResult>? {
        checkMainThread()
        require(x.isFinite() && y.isFinite() && x >= 0 && y >= 0 && x <= previewView.width && y <= previewView.height)
        val point = previewView.meteringPointFactory.createPoint(x, y)
        return camera?.cameraControl?.startFocusAndMetering(FocusMeteringAction.Builder(point).build())
    }

    @MainThread
    override fun close() {
        checkMainThread()
        generation++
        callback = null
        analyzer?.close()
        analysis?.clearAnalyzer()
        cameraObserver?.let { camera?.cameraInfo?.cameraState?.removeObserver(it) }
        cameraObserver = null
        val ownedUseCases = listOfNotNull(preview, analysis)
        if (ownedUseCases.isNotEmpty()) provider?.unbind(*ownedUseCases.toTypedArray())
        preview?.setSurfaceProvider(null)
        executor?.shutdown()
        owner?.lifecycle?.removeObserver(lifecycleObserver)
        if (displayRegistered) displayManager.unregisterDisplayListener(displayListener)
        displayRegistered = false
        camera = null
        provider = null
        preview = null
        analysis = null
        analyzer = null
        executor = null
        owner = null
    }

    override fun onDetachedFromWindow() {
        close()
        super.onDetachedFromWindow()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateRotation()
    }

    private fun updateRotation() {
        val rotation = display?.rotation ?: return
        preview?.targetRotation = rotation
        analysis?.targetRotation = rotation
    }

    private fun finish(current: Int, result: ScanResult) {
        if (current != generation) return
        val deliver = callback ?: return
        close()
        deliver(result)
    }

    private fun checkMainThread() {
        check(Looper.myLooper() == Looper.getMainLooper()) { "Scanner view must be used on the main thread" }
    }
}
