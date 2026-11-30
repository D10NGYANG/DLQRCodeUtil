package com.d10ng.qrcode

import android.Manifest
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.TorchState
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/** Manifest entry point for [ScanContract]; use the contract instead of launching directly. */
internal class BarcodeScanActivity : ComponentActivity() {
    private lateinit var scanner: BarcodeScannerView
    private lateinit var options: ScanOptions
    private var completed = false
    private var permissionRequested = false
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
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        scanner = BarcodeScannerView(this)
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(scanner, FrameLayout.LayoutParams(-1, -1))
        }
        val controls = FrameLayout(this)
        root.addView(controls, FrameLayout.LayoutParams(-1, -1))
        val close = controlButton(getString(R.string.dlqr_close)).apply { setOnClickListener { complete(ScanResult.Cancelled) } }
        controls.addView(close, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply {
            setMargins(dp(16), dp(12), dp(16), 0)
        })
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(16), dp(24), dp(24))
        }
        val label = TextView(this).apply {
            text = getString(R.string.dlqr_scan_hint)
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setBackgroundColor(0x99000000.toInt())
        }
        bottom.addView(label, LinearLayout.LayoutParams(-2, -2))
        var torchOn = false
        val torch = controlButton(getString(R.string.dlqr_torch_on)).apply {
            isEnabled = false
            setOnClickListener {
                val desired = !torchOn
                val future = scanner.setTorchEnabled(desired) ?: return@setOnClickListener
                isEnabled = false
                future.addListener({
                    try {
                        future.get()
                        torchOn = desired
                        text = getString(if (torchOn) R.string.dlqr_torch_off else R.string.dlqr_torch_on)
                    } catch (_: Exception) {
                        // The camera may have been closed while the control request was in flight.
                    }
                    isEnabled = scanner.hasFlashUnit
                }, ContextCompat.getMainExecutor(this@BarcodeScanActivity))
            }
        }
        bottom.addView(torch, LinearLayout.LayoutParams(-2, -2))
        controls.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        scanner.previewView.previewStreamState.observe(this) { state ->
            torchOn = scanner.camera?.cameraInfo?.torchState?.value == TorchState.ON
            torch.text = getString(if (torchOn) R.string.dlqr_torch_off else R.string.dlqr_torch_on)
            torch.isEnabled = state == PreviewView.StreamState.STREAMING && scanner.hasFlashUnit
            torch.visibility = if (state == PreviewView.StreamState.STREAMING && !scanner.hasFlashUnit) View.GONE else View.VISIBLE
        }
        scanner.previewView.setOnTouchListener { view, event ->
            if (event.action == MotionEvent.ACTION_UP) {
                scanner.focusAt(event.x.coerceIn(0f, view.width.toFloat()), event.y.coerceIn(0f, view.height.toFloat()))
                view.performClick()
            }
            true
        }
        ViewCompat.setOnApplyWindowInsetsListener(controls) { view, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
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

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("permissionRequested", permissionRequested)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        if (::scanner.isInitialized) scanner.close()
        super.onDestroy()
    }

    private fun startScanner() {
        if (!completed && ::scanner.isInitialized) scanner.bindToLifecycle(this, options, ::complete)
    }

    private fun complete(result: ScanResult) {
        if (completed) return
        completed = true
        if (::scanner.isInitialized) scanner.close()
        setResult(if (result == ScanResult.Cancelled) RESULT_CANCELED else RESULT_OK, ScanContract.resultIntent(result))
        finish()
    }

    private fun controlButton(label: String) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 16f
        setTextColor(Color.WHITE)
        backgroundTintList = ColorStateList.valueOf(0xCC222222.toInt())
        minHeight = dp(48)
        minWidth = dp(64)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
