package com.d10ng.qrcode

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout

/** Decorative only: the camera continues recognizing the entire frame. */
internal class ScannerOverlayView(context: Context) : FrameLayout(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sweep = SweepLine(context)
    private var animator: ObjectAnimator? = null
    private var topShade: Shader? = null
    private var bottomShade: Shader? = null
    private var shadeTopHeight = 0f
    private var shadeBottomTop = 0f
    private var safeTop = 0
    private var safeBottom = 0
    private var footerHeight = 0
    private var sweepTop = 0f
    private var sweepBottom = 0f

    var scanning: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            updateAnimation()
        }

    init {
        setWillNotDraw(false)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        isClickable = false
        addView(sweep, LayoutParams(LayoutParams.MATCH_PARENT, dp(24)).apply {
            leftMargin = dp(16)
            rightMargin = dp(16)
        })
        sweep.visibility = INVISIBLE
    }

    fun setSafeArea(top: Int, bottom: Int, footer: Int) {
        if (safeTop == top && safeBottom == bottom && footerHeight == footer) return
        safeTop = top
        safeBottom = bottom
        footerHeight = footer
        updateSweepBounds()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        shadeTopHeight = minOf(dp(144).toFloat(), h * .32f)
        shadeBottomTop = h - minOf(dp(240).toFloat(), h * .48f)
        topShade = LinearGradient(0f, 0f, 0f, shadeTopHeight,
            0x88000000.toInt(), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        bottomShade = LinearGradient(0f, shadeBottomTop, 0f, h.toFloat(),
            Color.TRANSPARENT, 0xCC000000.toInt(), Shader.TileMode.CLAMP)
        updateSweepBounds()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        paint.shader = topShade
        canvas.drawRect(0f, 0f, width.toFloat(), shadeTopHeight, paint)
        paint.shader = bottomShade
        canvas.drawRect(0f, shadeBottomTop, width.toFloat(), height.toFloat(), paint)
    }

    private fun updateSweepBounds() {
        if (height == 0) return
        sweepTop = maxOf(safeTop + dp(64f), height * .32f)
        sweepBottom = minOf(height * .65f, height - safeBottom - footerHeight - dp(32f))
            .coerceAtLeast(sweepTop)
        updateAnimation()
    }

    private fun updateAnimation() {
        animator?.cancel()
        animator = null
        sweep.visibility = if (scanning) VISIBLE else INVISIBLE
        sweep.translationY = (sweepTop + sweepBottom) / 2
        if (!scanning || !isAttachedToWindow || windowVisibility != VISIBLE || !ValueAnimator.areAnimatorsEnabled()) return
        animator = ObjectAnimator.ofFloat(sweep, TRANSLATION_Y, sweepTop, sweepBottom).apply {
            duration = 2_000
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = LinearInterpolator()
            start()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateAnimation()
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun dp(value: Float) = value * resources.displayMetrics.density

    private class SweepLine(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            paint.shader = LinearGradient(0f, 0f, w.toFloat(), 0f,
                intArrayOf(0x0039E995, 0xFF39E995.toInt(), 0xFF71FFB5.toInt(), 0xFF39E995.toInt(), 0x0039E995),
                floatArrayOf(0f, .18f, .5f, .82f, 1f), Shader.TileMode.CLAMP)
        }

        override fun onDraw(canvas: Canvas) {
            val line = resources.displayMetrics.density
            val trail = height - line
            for (step in 0 until 12) {
                val strength = (step + 1) / 12f
                paint.alpha = (strength * strength * 65).toInt()
                canvas.drawRect(0f, trail * step / 12, width.toFloat(), trail * (step + 1) / 12, paint)
            }
            paint.alpha = 255
            canvas.drawRect(0f, trail, width.toFloat(), height.toFloat(), paint)
        }
    }
}
