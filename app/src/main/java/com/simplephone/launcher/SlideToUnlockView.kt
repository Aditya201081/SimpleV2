package com.simplephone.launcher

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class SlideToUnlockView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var onUnlockedListener: (() -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val trackPadding = 7f * density
    private val trackRect = RectF()
    private val thumbRect = RectF()
    private val progressRect = RectF()
    private val arrowPath = Path()
    private val chevronPath = Path()

    private val trackBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(128, 12, 20, 34)
        style = Paint.Style.FILL
    }

    private val trackBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(95, 255, 255, 255)
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
    }

    private val fillTrailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(60, 34, 197, 94)
        style = Paint.Style.FILL
    }

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(75, 34, 197, 94)
        style = Paint.Style.FILL
    }

    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#22C55E")
        style = Paint.Style.FILL
    }

    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 3.2f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val chevronPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2.2f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 18.5f * density
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    private var slideProgress = 0f
    private var isDragging = false
    private var dragStartX = 0f
    private var animPhase = 0f
    private var resetAnimator: ValueAnimator? = null
    private var ambientAnimator: ValueAnimator? = null
    private val labelText: String = context.getString(R.string.slide_to_call)

    private fun thumbDiameter(): Float = max(48f * density, height - 2f * trackPadding)
    private fun maxSlideDistance(): Float = max(1f, width - 2f * trackPadding - thumbDiameter())

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startAmbientAnimation()
    }

    override fun onDetachedFromWindow() {
        ambientAnimator?.cancel()
        ambientAnimator = null
        resetAnimator?.cancel()
        super.onDetachedFromWindow()
    }

    private fun startAmbientAnimation() {
        if (ambientAnimator != null) return
        ambientAnimator = ValueAnimator.ofFloat(0f, (Math.PI * 2.0).toFloat()).apply {
            duration = 2200L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                animPhase = it.animatedValue as Float
                if (!isDragging) invalidate()
            }
            start()
        }
    }

    fun resetSlider() {
        resetAnimator?.cancel()
        slideProgress = 0f
        isDragging = false
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0 || height == 0) return

        val cornerRadius = height / 2f
        val strokeHalf = trackBorderPaint.strokeWidth / 2f
        trackRect.set(strokeHalf, strokeHalf, width - strokeHalf, height - strokeHalf)

        canvas.drawRoundRect(trackRect, cornerRadius, cornerRadius, trackBgPaint)
        canvas.drawRoundRect(trackRect, cornerRadius, cornerRadius, trackBorderPaint)

        val diameter = thumbDiameter()
        val thumbLeft = trackPadding + slideProgress * maxSlideDistance()
        val thumbTop = trackPadding

        // Subtle emerald fill trail as thumb moves right
        if (slideProgress > 0.02f) {
            progressRect.set(
                trackPadding,
                trackPadding,
                thumbLeft + diameter,
                height - trackPadding
            )
            canvas.drawRoundRect(progressRect, diameter / 2f, diameter / 2f, fillTrailPaint)
        }

        // Fading label text
        val textFade = (1f - slideProgress * 1.6f).coerceIn(0f, 1f)
        textPaint.alpha = (textFade * 225).toInt()
        val textX = width / 2f + diameter * 0.14f
        val textY = height / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(labelText, textX, textY, textPaint)

        // Staggered animated chevrons on right side
        if (textFade > 0.05f) {
            val baseX = width - 46f * density
            val cy = height / 2f
            val sz = 5.5f * density
            for (i in 0..2) {
                val wave = ((sin(animPhase.toDouble() - i * 0.85) + 1.0) / 2.0).toFloat()
                chevronPaint.alpha = ((0.22f + 0.68f * wave) * textFade * 255).toInt()
                val cx = baseX + i * 9f * density
                chevronPath.reset()
                chevronPath.moveTo(cx - sz * 0.5f, cy - sz)
                chevronPath.lineTo(cx + sz * 0.5f, cy)
                chevronPath.lineTo(cx - sz * 0.5f, cy + sz)
                canvas.drawPath(chevronPath, chevronPaint)
            }
        }

        // Breathing outer glow behind thumb
        val breath = ((sin(animPhase.toDouble()) + 1.0) / 2.0).toFloat()
        glowPaint.alpha = ((35 + 55 * breath) * (1f - slideProgress * 0.4f)).toInt()
        val glowExpand = (3.5f + 3f * breath) * density
        canvas.drawCircle(
            thumbLeft + diameter / 2f,
            thumbTop + diameter / 2f,
            diameter / 2f + glowExpand,
            glowPaint
        )

        // Draggable emerald thumb
        thumbRect.set(thumbLeft, thumbTop, thumbLeft + diameter, thumbTop + diameter)
        canvas.drawRoundRect(thumbRect, diameter / 2f, diameter / 2f, thumbPaint)

        // Forward arrow inside thumb
        val cx = thumbRect.centerX()
        val cy = thumbRect.centerY()
        val arrowSize = diameter * 0.17f
        arrowPath.reset()
        arrowPath.moveTo(cx - arrowSize * 0.4f, cy - arrowSize)
        arrowPath.lineTo(cx + arrowSize * 0.65f, cy)
        arrowPath.lineTo(cx - arrowSize * 0.4f, cy + arrowSize)
        canvas.drawPath(arrowPath, arrowPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                resetAnimator?.cancel()
                val diameter = thumbDiameter()
                val thumbHitRight = trackPadding + diameter + 26f * density
                if (event.x <= thumbHitRight) {
                    isDragging = true
                    dragStartX = event.x
                    parent?.requestDisallowInterceptTouchEvent(true)
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    return true
                }
                return false
            }

            MotionEvent.ACTION_MOVE -> {
                if (!isDragging) return false
                val deltaX = event.x - dragStartX
                slideProgress = (deltaX / maxSlideDistance()).coerceIn(0f, 1f)
                invalidate()
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!isDragging) return false
                isDragging = false
                parent?.requestDisallowInterceptTouchEvent(false)
                if (slideProgress >= 0.82f) {
                    slideProgress = 1f
                    invalidate()
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    onUnlockedListener?.invoke()
                    postDelayed({ resetSlider() }, 320)
                } else {
                    animateBackWithSpring()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun animateBackWithSpring() {
        resetAnimator?.cancel()
        resetAnimator = ValueAnimator.ofFloat(slideProgress, 0f).apply {
            duration = 320L
            interpolator = OvershootInterpolator(1.1f)
            addUpdateListener { anim ->
                slideProgress = min(1f, max(0f, anim.animatedValue as Float))
                invalidate()
            }
            start()
        }
    }
}
