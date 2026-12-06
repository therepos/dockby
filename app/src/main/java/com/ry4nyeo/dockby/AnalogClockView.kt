package com.ry4nyeo.dockby

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * A watch-style dial drawn on a 200 x 200 grid: batons, minute marks, a day and date
 * window at 3 o'clock and an optional second-city window at 9 o'clock.
 */
class AnalogClockView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    /** Time zone id of the second city, or null to hide its window. */
    var secondZoneId: String? = null
        set(value) {
            field = value
            invalidate()
        }

    /** Fixed time for tests and previews; null means the current time. */
    var fixedTimeMs: Long? = null

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textAlign = Paint.Align.LEFT
    }
    private val rect = RectF()
    private val accent = context.getColor(R.color.accent)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = min(width, height).toFloat()
        if (size <= 0f) return
        val s = size / 200f
        canvas.save()
        canvas.translate((width - size) / 2f, (height - size) / 2f)
        canvas.scale(s, s)

        // Rim
        stroke.color = 0xFF2E2E2E.toInt()
        stroke.strokeWidth = 1.5f
        canvas.drawCircle(100f, 100f, 98.5f, stroke)

        // Minute marks
        stroke.color = 0xFF4A4A4A.toInt()
        stroke.strokeWidth = 1.5f
        for (i in 0 until 60) {
            if (i % 5 == 0) continue
            canvas.save()
            canvas.rotate(i * 6f, 100f, 100f)
            canvas.drawLine(100f, 5f, 100f, 9f, stroke)
            canvas.restore()
        }

        // Hour batons, doubled at 12
        stroke.strokeWidth = 3f
        for (i in 0 until 12) {
            if (i == 0) {
                stroke.color = 0xFFF2F2F2.toInt()
                canvas.drawLine(96.5f, 6f, 96.5f, 24f, stroke)
                canvas.drawLine(103.5f, 6f, 103.5f, 24f, stroke)
                continue
            }
            val major = i % 3 == 0
            stroke.color = if (major) 0xFFF2F2F2.toInt() else 0xFF8A8A8A.toInt()
            canvas.save()
            canvas.rotate(i * 30f, 100f, 100f)
            canvas.drawLine(100f, 6f, 100f, if (major) 24f else 18f, stroke)
            canvas.restore()
        }

        val nowMs = fixedTimeMs ?: System.currentTimeMillis()
        val now = Calendar.getInstance().apply { timeInMillis = nowMs }

        // Day and date window at 3 o'clock
        val dow = SimpleDateFormat("EEE", Locale.getDefault()).format(Date(nowMs)).uppercase(Locale.getDefault())
        val day = now.get(Calendar.DAY_OF_MONTH).toString()
        val month = SimpleDateFormat("MMM", Locale.getDefault()).format(Date(nowMs)).uppercase(Locale.getDefault())
        drawWindow(canvas, 150f, dow, day, " $month")

        // Second city window at 9 o'clock
        val zoneId = secondZoneId
        if (!zoneId.isNullOrEmpty()) {
            val zone = TimeZone.getTimeZone(zoneId)
            val pattern = if (android.text.format.DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm"
            val fmt = SimpleDateFormat(pattern, Locale.getDefault()).apply { timeZone = zone }
            drawWindow(canvas, 50f, TimeUtil.cityAbbrev(TimeUtil.cityLabel(zoneId)), fmt.format(Date(nowMs)), "")
        }

        // Hands
        val hour = now.get(Calendar.HOUR) + now.get(Calendar.MINUTE) / 60f
        val minute = now.get(Calendar.MINUTE).toFloat()
        stroke.color = 0xFFFFFFFF.toInt()
        stroke.strokeWidth = 6f
        drawHand(canvas, hour * 30f, 50f, 10f)
        stroke.strokeWidth = 3.5f
        drawHand(canvas, minute * 6f, 76f, 12f)

        fill.color = accent
        canvas.drawCircle(100f, 100f, 5.5f, fill)
        fill.color = 0xFF000000.toInt()
        canvas.drawCircle(100f, 100f, 1.8f, fill)

        canvas.restore()
    }

    private fun drawHand(canvas: Canvas, degrees: Float, length: Float, tail: Float) {
        val a = Math.toRadians(degrees.toDouble())
        val sx = sin(a).toFloat()
        val cy = cos(a).toFloat()
        canvas.drawLine(100f - tail * sx, 100f + tail * cy, 100f + length * sx, 100f - length * cy, stroke)
    }

    /** A small two-line window centred on [cx]: a grey label, then a white value with an optional grey suffix. */
    private fun drawWindow(canvas: Canvas, cx: Float, label: String, value: String, suffix: String) {
        rect.set(cx - 24f, 82f, cx + 24f, 118f)
        fill.color = 0xFF0E0E0E.toInt()
        canvas.drawRoundRect(rect, 6f, 6f, fill)
        stroke.color = 0xFF3A3A3A.toInt()
        stroke.strokeWidth = 1f
        canvas.drawRoundRect(rect, 6f, 6f, stroke)

        text.textSize = 10f
        text.letterSpacing = 0.08f
        text.color = 0xFFB8B8B8.toInt()
        val labelWidth = text.measureText(label)
        canvas.drawText(label, cx - labelWidth / 2f, 95.5f, text)

        text.textSize = 13f
        text.letterSpacing = 0f
        val valueWidth = text.measureText(value)
        val suffixWidth = if (suffix.isEmpty()) 0f else text.measureText(suffix)
        var total = valueWidth + suffixWidth
        // Shrink a little if the text would not fit the window.
        if (total > 44f) {
            text.textSize = 13f * 44f / total
            total = text.measureText(value) + if (suffix.isEmpty()) 0f else text.measureText(suffix)
        }
        var x = cx - total / 2f
        text.color = 0xFFFFFFFF.toInt()
        canvas.drawText(value, x, 111.5f, text)
        if (suffix.isNotEmpty()) {
            x += text.measureText(value)
            text.color = 0xFFB8B8B8.toInt()
            canvas.drawText(suffix, x, 111.5f, text)
        }
    }
}
