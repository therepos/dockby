package com.ry4nyeo.dockby

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

/** The pomodoro as a ring on a 200 x 200 grid: time left in the middle, round dots under it. */
class PomodoroRingView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var label = "FOCUS"
    private var timeText = "25:00"
    private var fraction = 1f
    private var running = false
    private var completed = 0
    private var rounds = 4

    /** Typeface for the countdown digits; the label keeps the system face. */
    var timeTypeface: Typeface? = null
        set(value) {
            field = value
            invalidate()
        }
    private val systemFace = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 9f
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }
    private val arc = RectF(10f, 10f, 190f, 190f)
    private val accent = context.getColor(R.color.accent)

    fun set(label: String, timeText: String, fraction: Float, running: Boolean, completed: Int, rounds: Int) {
        this.label = label
        this.timeText = timeText
        this.fraction = fraction.coerceIn(0f, 1f)
        this.running = running
        this.completed = completed
        this.rounds = rounds.coerceIn(1, 8)
        contentDescription = "Pomodoro timer, $label, $timeText left"
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = min(width, height).toFloat()
        if (size <= 0f) return
        val s = size / 200f
        canvas.save()
        canvas.translate((width - size) / 2f, (height - size) / 2f)
        canvas.scale(s, s)

        stroke.color = 0xFF242424.toInt()
        canvas.drawCircle(100f, 100f, 90f, stroke)
        if (fraction > 0.001f) {
            stroke.color = accent
            canvas.drawArc(arc, -90f, 360f * fraction, false, stroke)
        }

        text.typeface = systemFace
        text.textSize = 12f
        text.letterSpacing = 0.12f
        text.color = 0xFFB8B8B8.toInt()
        canvas.drawText(label, 100f, 72f, text)

        text.typeface = timeTypeface ?: systemFace
        text.textSize = 44f
        text.letterSpacing = 0f
        text.color = if (running) 0xFFFFFFFF.toInt() else 0xFFB8B8B8.toInt()
        canvas.drawText(timeText, 100f, 116f, text)

        val gap = 14f
        var x = 100f - gap * (rounds - 1) / 2f
        for (i in 0 until rounds) {
            fill.color = if (i < completed) accent else 0xFF3A3A3A.toInt()
            canvas.drawCircle(x, 140f, 4f, fill)
            x += gap
        }
        canvas.restore()
    }
}
