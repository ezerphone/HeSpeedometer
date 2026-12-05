package com.hespeed.speedometer.ui.main

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Analog speedometer gauge: an arc from -220° to +40° (sweep 260°), tick marks every 10%,
 * and a needle that animates to the current speed. No external libraries needed.
 */
class SpeedGaugeView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    private var maxValue = 220f
    private var displayedValue = 0f
    private var targetValue = 0f
    var accentColor: Int = Color.parseColor("#1E88E5")

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 24f
        color = Color.parseColor("#2A2A2A")
        strokeCap = Paint.Cap.ROUND
    }
    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 24f
        strokeCap = Paint.Cap.ROUND
    }
    private val needlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 8f
        strokeCap = Paint.Cap.ROUND
        color = Color.WHITE
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#80FFFFFF")
        strokeWidth = 4f
    }
    private val centerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
    }

    private val arc = RectF()
    private val startAngle = 150f
    private val sweepAngle = 240f

    fun setMax(max: Int) {
        maxValue = max.toFloat()
        invalidate()
    }

    fun setSpeed(value: Float) {
        targetValue = value.coerceIn(0f, maxValue)
        // simple easing toward target so the needle doesn't jitter with every GPS tick
        displayedValue += (targetValue - displayedValue) * 0.25f
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val size = min(w, h)
        val stroke = trackPaint.strokeWidth
        val pad = stroke
        arc.set(pad, pad, size - pad, size - pad)

        progressPaint.color = accentColor

        canvas.drawArc(arc, startAngle, sweepAngle, false, trackPaint)

        val ratio = (displayedValue / maxValue).coerceIn(0f, 1f)
        canvas.drawArc(arc, startAngle, sweepAngle * ratio, false, progressPaint)

        val cx = arc.centerX()
        val cy = arc.centerY()
        val radius = arc.width() / 2f

        // Tick marks every 10%
        for (i in 0..10) {
            val tickRatio = i / 10f
            val angle = Math.toRadians((startAngle + sweepAngle * tickRatio).toDouble())
            val outer = radius - stroke
            val inner = outer - 18f
            val x1 = cx + outer * cos(angle).toFloat()
            val y1 = cy + outer * sin(angle).toFloat()
            val x2 = cx + inner * cos(angle).toFloat()
            val y2 = cy + inner * sin(angle).toFloat()
            canvas.drawLine(x1, y1, x2, y2, tickPaint)
        }

        // Needle
        val needleAngle = Math.toRadians((startAngle + sweepAngle * ratio).toDouble())
        val needleLength = radius - stroke - 26f
        val nx = cx + needleLength * cos(needleAngle).toFloat()
        val ny = cy + needleLength * sin(needleAngle).toFloat()
        canvas.drawLine(cx, cy, nx, ny, needlePaint)
        canvas.drawCircle(cx, cy, 14f, centerPaint)
    }
}
