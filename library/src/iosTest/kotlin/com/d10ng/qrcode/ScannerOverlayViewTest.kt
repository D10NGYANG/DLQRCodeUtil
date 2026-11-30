@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.d10ng.qrcode

import kotlin.test.*
import platform.CoreGraphics.CGRectMake
import platform.QuartzCore.CABasicAnimation
import platform.QuartzCore.CALayer
import platform.UIKit.UIWindow

class ScannerOverlayViewTest {
    @Test fun scanAnimationFollowsRunningReduceMotionAndWindowAttachment() {
        // A hidden UIWindow provides real layer attachment without a UIApplication event host.
        val window = UIWindow(frame = CGRectMake(0.0, 0.0, 390.0, 844.0))
        val overlay = ScannerOverlayView()
        try {
            window.addSubview(overlay)
            overlay.setFrame(window.bounds)
            overlay.layoutIfNeeded()
            val sweep = overlay.layer.sublayers!!.filterIsInstance<CALayer>().single { it.name == "dlqr.scanSweep" }
            assertNull(sweep.animationForKey("dlqr.scan"))
            overlay.setScanning(true, false)
            val animation = assertIs<CABasicAnimation>(sweep.animationForKey("dlqr.scan"))
            assertEquals(2.0, animation.duration)
            assertTrue(animation.autoreverses)
            assertEquals("position.y", animation.keyPath)
            overlay.setScanning(false, false)
            assertNull(sweep.animationForKey("dlqr.scan"), "Paused/background sessions must release the animation")
            overlay.setScanning(true, true)
            assertNull(sweep.animationForKey("dlqr.scan"), "Reduce Motion must keep the scan line static")
            overlay.setScanning(true, false)
            assertNotNull(sweep.animationForKey("dlqr.scan"))
            overlay.removeFromSuperview()
            assertNull(sweep.animationForKey("dlqr.scan"), "Detaching must release the animation")
        } finally {
            overlay.setScanning(false, false)
            overlay.removeFromSuperview()
        }
    }
}
