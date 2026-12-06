package com.ry4nyeo.dockby

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Test

class TimeUtilTest {

    @Test
    fun cityLabels() {
        assertEquals("London", TimeUtil.cityLabel("Europe/London"))
        assertEquals("New York", TimeUtil.cityLabel("America/New_York"))
        assertEquals("Buenos Aires", TimeUtil.cityLabel("America/Argentina/Buenos_Aires"))
        assertEquals("UTC", TimeUtil.cityLabel("UTC"))
    }

    @Test
    fun cityAbbreviations() {
        assertEquals("LON", TimeUtil.cityAbbrev("London"))
        assertEquals("NY", TimeUtil.cityAbbrev("New York"))
        assertEquals("HCM", TimeUtil.cityAbbrev("Ho Chi Minh"))
        assertEquals("PAP", TimeUtil.cityAbbrev("Port-au-Prince"))
        assertEquals("", TimeUtil.cityAbbrev("  "))
    }

    @Test
    fun agoText() {
        val now = 10_000_000_000L
        assertEquals("now", TimeUtil.ago(now, now - 30_000L))
        assertEquals("5 min", TimeUtil.ago(now, now - 5 * 60_000L))
        assertEquals("2 h", TimeUtil.ago(now, now - 150 * 60_000L))
        assertEquals("3 d", TimeUtil.ago(now, now - 3 * 24 * 60 * 60_000L))
        // A clock that jumps backwards must not show a negative age.
        assertEquals("now", TimeUtil.ago(now, now + 60_000L))
    }

    @Test
    fun countdownText() {
        assertEquals("25:00", TimeUtil.mmss(25 * 60_000L))
        assertEquals("18:24", TimeUtil.mmss(18 * 60_000L + 24_000L))
        assertEquals("0:01", TimeUtil.mmss(1L))
        assertEquals("0:00", TimeUtil.mmss(0L))
        assertEquals("0:00", TimeUtil.mmss(-500L))
        assertEquals("120:00", TimeUtil.mmss(120 * 60_000L))
    }

    @Test
    fun dayTags() {
        val zone = TimeZone.getTimeZone("Asia/Singapore")
        val now = Calendar.getInstance(zone).apply {
            clear()
            set(2026, Calendar.DECEMBER, 6, 23, 30)
        }.timeInMillis
        val hour = 3_600_000L
        // 23:45 the same evening
        assertEquals("", TimeUtil.dayTag(now, now + hour / 4, zone, Locale.ENGLISH))
        // 00:30, only an hour later, is already tomorrow
        assertEquals("tomorrow", TimeUtil.dayTag(now, now + hour, zone, Locale.ENGLISH))
        // Two days later is a Tuesday
        assertEquals("Tue", TimeUtil.dayTag(now, now + 40 * hour, zone, Locale.ENGLISH))
        // Events in the past count as today
        assertEquals("", TimeUtil.dayTag(now, now - 30 * hour, zone, Locale.ENGLISH))
    }
}
