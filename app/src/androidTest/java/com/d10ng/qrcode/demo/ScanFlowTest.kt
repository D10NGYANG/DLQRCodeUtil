package com.d10ng.qrcode.demo

import android.Manifest
import android.app.Activity
import android.app.Instrumentation
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test

/** Exercises the actual camera Activity and Activity Result delivery on a device. */
class ScanFlowTest {
    @get:Rule(order = 0) val permission = GrantPermissionRule.grant(Manifest.permission.CAMERA)
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    @Test fun closeButtonPreservesInput() {
        compose.onNodeWithText("SN / 扫描内容").performTextInput("00123456")
        withScanner { activity ->
            instrumentation.runOnMainSync {
                val button = descendants(activity.window.decorView).filterIsInstance<Button>()
                    .first { it.text.toString() in setOf("Close", "关闭") }
                button.performClick()
            }
        }
        compose.onNodeWithText("已取消，保留原输入").assertExists()
        compose.onNodeWithText("SN / 扫描内容").assertTextContains("00123456")
    }

    @Test fun systemBackDeliversCancellationAndAllowsRepeatedLaunch() {
        repeat(3) {
            withScanner { activity ->
                instrumentation.runOnMainSync { (activity as ComponentActivity).onBackPressedDispatcher.onBackPressed() }
            }
            compose.onNodeWithText("已取消，保留原输入").assertExists()
        }
    }

    @Test fun recreatedScannerStillReturnsToCaller() {
        val monitor = scannerMonitor()
        try {
            compose.onNodeWithText("扫描二维码或条形码").performClick()
            val first = monitor.waitForActivityWithTimeout(10_000)
            assertNotNull("Scanner Activity did not open", first)
            instrumentation.runOnMainSync { first.recreate() }
            val recreated = monitor.waitForActivityWithTimeout(10_000)
            assertNotNull("Scanner Activity did not recreate", recreated)
            instrumentation.runOnMainSync {
                (recreated as ComponentActivity).onBackPressedDispatcher.onBackPressed()
            }
            compose.waitForIdle()
            compose.onNodeWithText("已取消，保留原输入").assertExists()
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }

    private fun scannerMonitor(): Instrumentation.ActivityMonitor =
        instrumentation.addMonitor("com.d10ng.qrcode.BarcodeScanActivity", null, false)

    private fun withScanner(block: (Activity) -> Unit) {
        val monitor = scannerMonitor()
        try {
            compose.onNodeWithText("扫描二维码或条形码").performClick()
            val activity = monitor.waitForActivityWithTimeout(10_000)
            assertNotNull("Scanner Activity did not open", activity)
            block(activity)
            compose.waitForIdle()
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }

    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (index in 0 until view.childCount) yieldAll(descendants(view.getChildAt(index)))
    }
}
