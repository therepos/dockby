package com.ry4nyeo.dockby

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

/** Small pure helpers, kept free of Android classes so they can be unit tested. */
object TimeUtil {

    /** "Europe/London" -> "London", "America/New_York" -> "New York". */
    fun cityLabel(zoneId: String): String =
        zoneId.substringAfterLast('/').replace('_', ' ').trim()

    /** Short watch-style label: "London" -> "LON", "New York" -> "NY", "Ho Chi Minh" -> "HCM". */
    fun cityAbbrev(label: String): String {
        val words = label.trim().split(' ', '-').filter { it.isNotEmpty() }
        return when {
            words.isEmpty() -> ""
            words.size >= 2 -> words.take(3).joinToString("") { it.substring(0, 1) }.uppercase(Locale.ROOT)
            else -> words[0].take(3).uppercase(Locale.ROOT)
        }
    }

    /** "now", "5 min", "2 h", "3 d". */
    fun ago(nowMs: Long, postMs: Long): String {
        val minutes = (nowMs - postMs) / 60000
        return when {
            minutes < 1 -> "now"
            minutes < 60 -> "$minutes min"
            minutes < 1440 -> "${minutes / 60} h"
            else -> "${minutes / 1440} d"
        }
    }

    /** Countdown text, rounding up to the next second: 1,500,000 ms -> "25:00". */
    fun mmss(ms: Long): String {
        val totalSeconds = if (ms <= 0) 0 else (ms + 999) / 1000
        return String.format(Locale.ROOT, "%d:%02d", totalSeconds / 60, totalSeconds % 60)
    }

    /** "" for today, "tomorrow" for the next day, otherwise a short weekday such as "Tue". */
    fun dayTag(nowMs: Long, eventMs: Long, zone: TimeZone, locale: Locale): String {
        val now = Calendar.getInstance(zone, locale).apply { timeInMillis = nowMs }
        val event = Calendar.getInstance(zone, locale).apply { timeInMillis = eventMs }
        val days = dayNumber(event) - dayNumber(now)
        return when {
            days <= 0L -> ""
            days == 1L -> "tomorrow"
            else -> event.getDisplayName(Calendar.DAY_OF_WEEK, Calendar.SHORT, locale) ?: ""
        }
    }

    private fun dayNumber(c: Calendar): Long {
        // Days since the epoch in the calendar's own zone.
        val local = c.timeInMillis + c.get(Calendar.ZONE_OFFSET) + c.get(Calendar.DST_OFFSET)
        return Math.floorDiv(local, 86_400_000L)
    }
}

/** Decides how the phone is standing from the accelerometer, with hysteresis. */
object OrientationClassifier {
    const val NONE = 0
    const val LANDSCAPE = 1
    const val UPRIGHT = 2

    fun classify(current: Int, x: Float, y: Float): Int {
        val ax = abs(x)
        val ay = abs(y)
        // Easier to stay in a state than to enter it.
        if (current == LANDSCAPE && ax >= 3.5f && ax >= ay) return LANDSCAPE
        if (current == UPRIGHT && y >= 3.5f && y >= ax) return UPRIGHT
        if (ax > 5.0f && ax > ay * 1.5f) return LANDSCAPE
        if (y > 5.0f && y > ax * 1.5f) return UPRIGHT
        return NONE
    }
}
