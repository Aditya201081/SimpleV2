package com.simplephone.launcher

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

class NativeBatteryView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var level: Int = 100
    private var isCharging: Boolean = false
    private var pulseAlpha: Float = 1f
    private var pulseAnimator: ValueAnimator? = null

    private val density = resources.displayMetrics.density
    private val bodyRect = RectF()
    private val fillRect = RectF()
    private val capRect = RectF()
    private val boltPath = Path()

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(190, 255, 255, 255)
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * density
    }

    private val capPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(170, 255, 255, 255)
        style = Paint.Style.FILL
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(235, 255, 255, 255)
        textSize = 14.5f * density
        isFakeBoldText = true
    }

    private val boltPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#34D399")
        style = Paint.Style.FILL
    }

    fun updateBattery(percent: Int, charging: Boolean) {
        level = percent.coerceIn(0, 100)
        val chargingChanged = isCharging != charging
        isCharging = charging
        if (charging && pulseAnimator == null) {
            pulseAnimator = ValueAnimator.ofFloat(0.45f, 1f).apply {
                duration = 1100L
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.REVERSE
                addUpdateListener {
                    pulseAlpha = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        } else if (!charging && pulseAnimator != null) {
            pulseAnimator?.cancel()
            pulseAnimator = null
            pulseAlpha = 1f
        }
        if (chargingChanged) requestLayout()
        invalidate()
    }

    override fun onDetachedFromWindow() {
        pulseAnimator?.cancel()
        pulseAnimator = null
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val textWidth = textPaint.measureText("$level%")
        val boltSpace = if (isCharging) 16f * density else 0f
        val bodyWidth = 28f * density
        val totalWidth = (bodyWidth + 5f * density + 8f * density + textWidth + boltSpace + 12f * density).toInt()
        val totalHeight = (28f * density).toInt()
        setMeasuredDimension(
            resolveSize(totalWidth, widthMeasureSpec),
            resolveSize(totalHeight, heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cy = height / 2f
        val bodyW = 27f * density
        val bodyH = 13.5f * density
        val left = 6f * density
        val top = cy - bodyH / 2f

        bodyRect.set(left, top, left + bodyW, top + bodyH)
        canvas.drawRoundRect(bodyRect, 3.8f * density, 3.8f * density, strokePaint)

        // Terminal nub
        val capW = 2.4f * density
        val capH = 5.4f * density
        capRect.set(
            bodyRect.right + 1.4f * density,
            cy - capH / 2f,
            bodyRect.right + 1.4f * density + capW,
            cy + capH / 2f
        )
        canvas.drawRoundRect(capRect, 1.2f * density, 1.2f * density, capPaint)

        // Fill bar color
        fillPaint.color = when {
            isCharging -> Color.parseColor("#34D399")
            level <= 15 -> Color.parseColor("#EF4444")
            level <= 25 -> Color.parseColor("#F59E0B")
            else -> Color.argb(235, 255, 255, 255)
        }
        val pad = 2.2f * density
        val maxFillW = (bodyW - 2f * pad).coerceAtLeast(1f)
        val fillW = (maxFillW * (level / 100f)).coerceAtLeast(2f * density)
        fillRect.set(bodyRect.left + pad, bodyRect.top + pad, bodyRect.left + pad + fillW, bodyRect.bottom - pad)
        canvas.drawRoundRect(fillRect, 2f * density, 2f * density, fillPaint)

        var xCursor = capRect.right + 8f * density
        if (isCharging) {
            boltPaint.alpha = (pulseAlpha * 255).toInt()
            val bx = xCursor + 4.5f * density
            val by = cy
            val s = 6f * density
            boltPath.reset()
            boltPath.moveTo(bx + s * 0.15f, by - s)
            boltPath.lineTo(bx - s * 0.65f, by + s * 0.1f)
            boltPath.lineTo(bx + s * 0.05f, by + s * 0.1f)
            boltPath.lineTo(bx - s * 0.25f, by + s)
            boltPath.lineTo(bx + s * 0.65f, by - s * 0.12f)
            boltPath.lineTo(bx - s * 0.05f, by - s * 0.12f)
            boltPath.close()
            canvas.drawPath(boltPath, boltPaint)
            xCursor += 14f * density
        }

        val label = "$level%"
        val textY = cy - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(label, xCursor, textY, textPaint)
    }
}
