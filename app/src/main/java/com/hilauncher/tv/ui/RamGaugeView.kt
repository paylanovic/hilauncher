package com.hilauncher.tv.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View

/**
 * Ultra-lightweight car-dashboard style 270-degree circular gauge for RAM usage,
 * proportioned delicately for the floating Liquid Glass Dock.
 */
class RamGaugeView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private val arcRect = RectF()

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 2.6f * density
        color = Color.parseColor("#33FFFFFF")
    }

    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 2.6f * density
        color = COLOR_GOOD
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F2EFE9")
        textAlign = Paint.Align.CENTER
        textSize = 9.5f * density
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private var percent: Int = 0

    fun setPercent(value: Int) {
        val clamped = value.coerceIn(0, 100)
        if (percent == clamped) return
        percent = clamped
        progressPaint.color = when {
            clamped >= 86 -> COLOR_HIGH
            clamped >= 72 -> COLOR_WARN
            else -> COLOR_GOOD
        }
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val inset = 5.5f * density
        arcRect.set(inset, inset, w - inset, h - inset)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawArc(arcRect, START_ANGLE, SWEEP_TOTAL, false, trackPaint)
        val sweep = SWEEP_TOTAL * (percent / 100f)
        if (sweep > 0f) {
            canvas.drawArc(arcRect, START_ANGLE, sweep, false, progressPaint)
        }

        val cx = width / 2f
        val cy = height / 2f - (textPaint.descent() + textPaint.ascent()) / 2f + 0.5f * density
        canvas.drawText("$percent", cx, cy, textPaint)
    }

    companion object {
        private const val START_ANGLE = 135f
        private const val SWEEP_TOTAL = 270f
        private val COLOR_GOOD = Color.parseColor("#6EE7B7")
        private val COLOR_WARN = Color.parseColor("#E6C07B")
        private val COLOR_HIGH = Color.parseColor("#FB7185")
    }
}
