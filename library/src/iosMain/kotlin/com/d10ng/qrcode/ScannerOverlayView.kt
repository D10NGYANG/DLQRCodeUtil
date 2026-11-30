@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.d10ng.qrcode

import kotlinx.cinterop.*
import platform.CoreGraphics.*
import platform.Foundation.NSNumber
import platform.Foundation.setValue
import platform.Foundation.CFBridgingRelease
import platform.QuartzCore.*
import platform.UIKit.*

/** Decoration only: the scan line does not crop or constrain the camera's recognition area. */
internal class ScannerOverlayView : UIView(frame = CGRectZero.readValue()) {
    val closeButton = UIButton.buttonWithType(UIButtonTypeCustom)
    val torchButton = UIButton.buttonWithType(UIButtonTypeCustom)
    private val instruction = UILabel()
    private val torchCaption = UILabel()
    private val topScrim = CAGradientLayer()
    private val bottomScrim = CAGradientLayer()
    private val sweep = CALayer()
    private val glow = CAGradientLayer()
    private val line = CAGradientLayer()
    private val glowMask = CAGradientLayer()
    private var scanning = false
    private var reduceMotion = false
    private var sweepStart = 0.0
    private var sweepEnd = 0.0
    private var lastWidth = 0.0
    private var lastHeight = 0.0

    init {
        backgroundColor = UIColor.clearColor
        identify("dlqr.overlay")
        topScrim.colors = listOf(UIColor.blackColor.colorWithAlphaComponent(0.62).gradientColor(), UIColor.clearColor.gradientColor())
        bottomScrim.colors = listOf(UIColor.clearColor.gradientColor(), UIColor.blackColor.colorWithAlphaComponent(0.72).gradientColor())
        layer.addSublayer(topScrim)
        layer.addSublayer(bottomScrim)

        val green = UIColor(red = 57.0 / 255.0, green = 233.0 / 255.0, blue = 149.0 / 255.0, alpha = 1.0)
        glow.colors = listOf(green.colorWithAlphaComponent(0.0).gradientColor(), green.colorWithAlphaComponent(0.14).gradientColor(), green.colorWithAlphaComponent(0.46).gradientColor())
        glow.locations = listOf(0.0, 0.55, 1.0).map { NSNumber(double = it) }
        glowMask.startPoint = CGPointMake(0.0, 0.5)
        glowMask.endPoint = CGPointMake(1.0, 0.5)
        glowMask.colors = listOf(UIColor.clearColor.gradientColor(), UIColor.whiteColor.gradientColor(), UIColor.whiteColor.gradientColor(), UIColor.clearColor.gradientColor())
        glowMask.locations = listOf(0.0, 0.18, 0.82, 1.0).map { NSNumber(double = it) }
        glow.mask = glowMask
        line.startPoint = CGPointMake(0.0, 0.5)
        line.endPoint = CGPointMake(1.0, 0.5)
        line.colors = listOf(green.colorWithAlphaComponent(0.0).gradientColor(), green.gradientColor(), green.gradientColor(), green.colorWithAlphaComponent(0.0).gradientColor())
        line.locations = listOf(0.0, 0.2, 0.8, 1.0).map { NSNumber(double = it) }
        sweep.name = "dlqr.scanSweep"
        sweep.addSublayer(glow)
        sweep.addSublayer(line)
        layer.addSublayer(sweep)

        val closeDisc = CALayer().apply {
            frame = CGRectMake(8.0, 8.0, 32.0, 32.0)
            cornerRadius = 16.0
            backgroundColor = UIColor.whiteColor.CGColor
        }
        closeButton.layer.insertSublayer(closeDisc, 0u)
        closeButton.setImage(UIImage.systemImageNamed("xmark", UIImageSymbolConfiguration.configurationWithPointSize(15.0, UIImageSymbolWeightBold)), UIControlStateNormal)
        closeButton.tintColor = UIColor(white = 0.24, alpha = 1.0)
        closeButton.imageView?.layer?.zPosition = 1.0
        closeButton.accessibilityLabel = "取消扫描"
        closeButton.identify("dlqr.close")

        torchButton.layer.cornerRadius = 24.0
        torchButton.layer.borderWidth = 1.0
        torchButton.layer.borderColor = UIColor.whiteColor.colorWithAlphaComponent(0.22).CGColor
        torchButton.identify("dlqr.torch")
        torchButton.hidden = true
        torchCaption.hidden = true
        torchCaption.identify("dlqr.torchCaption")
        torchCaption.font = UIFont.systemFontOfSize(13.0)
        torchCaption.textColor = UIColor.whiteColor
        torchCaption.textAlignment = NSTextAlignmentCenter
        instruction.text = "扫描二维码 / 条形码"
        instruction.font = UIFont.systemFontOfSize(14.0)
        instruction.textColor = UIColor.whiteColor
        instruction.textAlignment = NSTextAlignmentCenter
        instruction.identify("dlqr.instruction")
        addSubview(closeButton)
        addSubview(torchButton)
        addSubview(torchCaption)
        addSubview(instruction)
        setTorchEnabled(false)
    }

    fun setTorchAvailable(available: Boolean) {
        torchButton.hidden = !available
        torchCaption.hidden = !available
        setNeedsLayout()
    }

    fun setTorchEnabled(enabled: Boolean) {
        torchButton.setImage(UIImage.systemImageNamed(if (enabled) "flashlight.on.fill" else "flashlight.off.fill", UIImageSymbolConfiguration.configurationWithPointSize(20.0)), UIControlStateNormal)
        torchButton.backgroundColor = if (enabled) UIColor.whiteColor else UIColor.blackColor.colorWithAlphaComponent(0.32)
        torchButton.tintColor = if (enabled) UIColor(white = 0.13, alpha = 1.0) else UIColor.whiteColor
        torchButton.accessibilityLabel = if (enabled) "关闭手电筒" else "打开手电筒"
        torchCaption.text = if (enabled) "关闭手电筒" else "打开手电筒"
    }

    fun setScanning(enabled: Boolean, reducedMotion: Boolean) {
        if (scanning == enabled && reduceMotion == reducedMotion) return
        scanning = enabled
        reduceMotion = reducedMotion
        updateAnimation()
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        val width = bounds.useContents { size.width }
        val height = bounds.useContents { size.height }
        val top = safeAreaInsets.useContents { top }
        val bottom = safeAreaInsets.useContents { bottom }
        val left = safeAreaInsets.useContents { left }
        val right = safeAreaInsets.useContents { right }
        val landscape = width > height
        val centerX = (left + width - right) / 2
        val captionY = height - bottom - if (landscape) 30.0 else 44.0
        val torchY = captionY - 56.0
        val hintY = if (torchButton.hidden) height - bottom - 84.0 else torchY - 40.0
        closeButton.setFrame(CGRectMake(left + 12.0, top + 8.0, 48.0, 48.0))
        torchButton.setFrame(CGRectMake(centerX - 24.0, torchY, 48.0, 48.0))
        torchCaption.setFrame(CGRectMake(centerX - 70.0, captionY, 140.0, 20.0))
        instruction.setFrame(CGRectMake(left + 20.0, hintY, width - left - right - 40.0, 24.0))
        val start = maxOf(top + 76.0, height * if (landscape) 0.28 else 0.31)
        val end = maxOf(start, minOf(hintY - 28.0, height * if (landscape) 0.50 else 0.64))
        val geometryChanged = width != lastWidth || height != lastHeight || start != sweepStart || end != sweepEnd
        sweepStart = start
        sweepEnd = end
        lastWidth = width
        lastHeight = height
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        topScrim.frame = CGRectMake(0.0, 0.0, width, top + if (landscape) 90.0 else 140.0)
        bottomScrim.frame = CGRectMake(0.0, maxOf(0.0, hintY - 80.0), width, height - maxOf(0.0, hintY - 80.0))
        val scanWidth = maxOf(0.0, width - left - right - if (landscape) 120.0 else 32.0)
        sweep.bounds = CGRectMake(0.0, 0.0, scanWidth, 26.0)
        sweep.position = CGPointMake(centerX, (start + end) / 2)
        glow.frame = CGRectMake(0.0, 0.0, scanWidth, 25.0)
        glowMask.frame = glow.bounds
        line.frame = CGRectMake(0.0, 25.0, scanWidth, 1.0)
        CATransaction.commit()
        if (geometryChanged) updateAnimation()
    }

    private fun updateAnimation() {
        sweep.removeAnimationForKey("dlqr.scan")
        if (!scanning || reduceMotion || window == null || sweepEnd <= sweepStart) return
        val animation = CABasicAnimation.animationWithKeyPath("position.y").apply {
            fromValue = NSNumber(double = sweepStart)
            toValue = NSNumber(double = sweepEnd)
            duration = 2.0
            autoreverses = true
            repeatCount = Float.MAX_VALUE
            timingFunction = CAMediaTimingFunction.functionWithName(kCAMediaTimingFunctionEaseInEaseOut)
        }
        sweep.addAnimation(animation, "dlqr.scan")
    }

    override fun didMoveToWindow() {
        super.didMoveToWindow()
        updateAnimation()
    }

    override fun hitTest(point: CValue<CGPoint>, withEvent: UIEvent?): UIView? {
        val hit = super.hitTest(point, withEvent)
        return if (hit === this) null else hit
    }

    private fun UIView.identify(value: String) {
        setValue(value, forKey = "accessibilityIdentifier")
    }

    // NSArray expects CGColor objects, not Kotlin wrappers around the C pointers.
    private fun UIColor.gradientColor(): Any = checkNotNull(CFBridgingRelease(CGColorRetain(CGColor)))
}
