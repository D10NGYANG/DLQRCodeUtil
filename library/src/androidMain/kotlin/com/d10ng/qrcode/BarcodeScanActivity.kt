package com.d10ng.qrcode

import android.Manifest
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.TorchState
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/** Manifest entry point for [ScanContract]; use the contract instead of launching directly. */
internal class BarcodeScanActivity : ComponentActivity() {
    private lateinit var scanner: BarcodeScannerView
    private lateinit var overlay: ScannerOverlayView
    private lateinit var options: ScanOptions
    private var completed = false
    private var permissionRequested = false
    private var resumed = false
    private var streaming = false
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionRequested = false
        if (granted) startScanner() else complete(ScanResult.Failure(ScanError.PERMISSION_DENIED))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        options = try {
            ScanContract.readOptions(intent)
        } catch (_: IllegalArgumentException) {
            complete(ScanResult.Failure(ScanError.INVALID_OPTIONS))
            return
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        if (Build.VERSION.SDK_INT >= 29) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        scanner = BarcodeScannerView(this)
        overlay = ScannerOverlayView(this)
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(scanner, FrameLayout.LayoutParams(-1, -1))
            addView(this@BarcodeScanActivity.overlay, FrameLayout.LayoutParams(-1, -1))
        }
        val controls = FrameLayout(this)
        root.addView(controls, FrameLayout.LayoutParams(-1, -1))
        val close = iconButton(getString(R.string.dlqr_close), R.drawable.dlqr_close).apply {
            setPadding(dp(10), dp(10), dp(10), dp(10))
            setOnClickListener { complete(ScanResult.Cancelled) }
        }
        controls.addView(close, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP or Gravity.START).apply {
            setMargins(dp(12), dp(8), dp(12), 0)
        })
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(12), dp(24), dp(28))
        }
        val label = TextView(this).apply {
            text = getString(R.string.dlqr_scan_hint)
            setTextColor(Color.WHITE)
            textSize = 14f
            gravity = Gravity.CENTER
            setShadowLayer(dp(2).toFloat(), 0f, dp(1).toFloat(), 0x66000000)
        }
        bottom.addView(label, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(28) })
        val torchGroup = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            visibility = View.INVISIBLE
        }
        var torchOn = false
        val torch = iconButton(getString(R.string.dlqr_torch_on), R.drawable.dlqr_torch).apply {
            setPadding(dp(13), dp(13), dp(13), dp(13))
            isEnabled = false
        }
        val torchLabel = TextView(this).apply {
            text = getString(R.string.dlqr_torch_on)
            textSize = 13f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        fun showTorchState(enabled: Boolean) {
            torchOn = enabled
            val text = getString(if (enabled) R.string.dlqr_torch_off else R.string.dlqr_torch_on)
            torch.contentDescription = text
            torch.isSelected = enabled
            ViewCompat.setStateDescription(torch, getString(if (enabled) R.string.dlqr_torch_enabled else R.string.dlqr_torch_disabled))
            torchLabel.text = text
            torch.imageTintList = ColorStateList.valueOf(if (enabled) 0xFF25362D.toInt() else Color.WHITE)
            torch.background = RippleDrawable(ColorStateList.valueOf(0x4439E995), GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (enabled) Color.WHITE else 0x30FFFFFF)
                if (!enabled) setStroke(dp(1), 0x66FFFFFF)
            }, null)
        }
        showTorchState(false)
        torch.setOnClickListener {
            val desired = !torchOn
            val future = scanner.setTorchEnabled(desired) ?: return@setOnClickListener
            torch.isEnabled = false
            future.addListener({
                try {
                    future.get()
                    showTorchState(desired)
                } catch (_: Exception) {
                    // Camera controls can finish after the scanner has closed.
                }
                torch.isEnabled = streaming && scanner.hasFlashUnit
            }, ContextCompat.getMainExecutor(this))
        }
        torchGroup.addView(torch, LinearLayout.LayoutParams(dp(48), dp(48)))
        torchGroup.addView(torchLabel, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8) })
        bottom.addView(torchGroup)
        controls.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        scanner.previewView.previewStreamState.observe(this) { state ->
            streaming = state == PreviewView.StreamState.STREAMING
            showTorchState(scanner.camera?.cameraInfo?.torchState?.value == TorchState.ON)
            torch.isEnabled = streaming && scanner.hasFlashUnit
            torchGroup.visibility = if (streaming && scanner.hasFlashUnit) View.VISIBLE else View.INVISIBLE
            updateAnimation()
        }
        scanner.previewView.setOnTouchListener { view, event ->
            if (event.action == MotionEvent.ACTION_UP) {
                scanner.focusAt(event.x.coerceIn(0f, view.width.toFloat()), event.y.coerceIn(0f, view.height.toFloat()))
                view.performClick()
            }
            true
        }
        var safeTop = 0
        var safeBottom = 0
        bottom.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            overlay.setSafeArea(safeTop, safeBottom, bottom.height)
        }
        ViewCompat.setOnApplyWindowInsetsListener(controls) { view, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            safeTop = safe.top
            safeBottom = safe.bottom
            overlay.setSafeArea(safeTop, safeBottom, bottom.height)
            insets
        }
        setContentView(root)
        ViewCompat.requestApplyInsets(controls)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = complete(ScanResult.Cancelled)
        })
        permissionRequested = savedInstanceState?.getBoolean("permissionRequested") ?: false
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            permissionRequested = false
            startScanner()
        } else if (!permissionRequested) {
            permissionRequested = true
            permission.launch(Manifest.permission.CAMERA)
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        updateAnimation()
    }

    override fun onPause() {
        resumed = false
        updateAnimation()
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("permissionRequested", permissionRequested)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        if (::overlay.isInitialized) overlay.scanning = false
        if (::scanner.isInitialized) scanner.close()
        super.onDestroy()
    }

    private fun updateAnimation() {
        if (::overlay.isInitialized) overlay.scanning = resumed && streaming && !completed
    }

    private fun startScanner() {
        if (!completed && ::scanner.isInitialized) scanner.bindToLifecycle(this, options, ::complete)
    }

    private fun complete(result: ScanResult) {
        if (completed) return
        completed = true
        updateAnimation()
        if (::scanner.isInitialized) scanner.close()
        setResult(if (result == ScanResult.Cancelled) RESULT_CANCELED else RESULT_OK, ScanContract.resultIntent(result))
        finish()
    }

    private fun iconButton(label: String, icon: Int) = ImageButton(this).apply {
        contentDescription = label
        setImageResource(icon)
        background = RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), null,
            GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) })
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
