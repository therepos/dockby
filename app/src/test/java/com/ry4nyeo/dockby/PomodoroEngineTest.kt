package com.ry4nyeo.dockby

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PomodoroEngineTest {
    private val cfg = PomodoroConfig(focusMin = 25, shortMin = 5, longMin = 15, rounds = 4, autoStart = true)
    private val min = 60_000L

    @Test
    fun startsAsPausedFullFocus() {
        val s = PomodoroEngine.initial(cfg)
        assertEquals(PomodoroEngine.FOCUS, s.mode)
        assertFalse(s.running)
        assertEquals(25 * min, PomodoroEngine.remaining(s, 123L))
        assertEquals(0, s.completed)
    }

    @Test
    fun toggleStartsThenPausesKeepingTimeLeft() {
        val started = PomodoroEngine.toggle(PomodoroEngine.initial(cfg), cfg, 1_000L)
        assertTrue(started.running)
        assertEquals(1_000L + 25 * min, started.endAt)
        assertEquals(20 * min, PomodoroEngine.remaining(started, 1_000L + 5 * min))

        val paused = PomodoroEngine.toggle(started, cfg, 1_000L + 5 * min)
        assertFalse(paused.running)
        assertEquals(20 * min, paused.remainingMs)
        // Time does not pass while paused.
        assertEquals(20 * min, PomodoroEngine.remaining(paused, 1_000L + 50 * min))

        val resumed = PomodoroEngine.toggle(paused, cfg, 9_000_000L)
        assertEquals(9_000_000L + 20 * min, resumed.endAt)
    }

    @Test
    fun remainingNeverGoesNegative() {
        val started = PomodoroEngine.toggle(PomodoroEngine.initial(cfg), cfg, 0L)
        assertEquals(0L, PomodoroEngine.remaining(started, 99 * min))
    }

    @Test
    fun focusThenShortBreakThenFocus() {
        var s = PomodoroEngine.toggle(PomodoroEngine.initial(cfg), cfg, 0L)
        s = PomodoroEngine.finish(s, cfg, 25 * min)
        assertEquals(PomodoroEngine.SHORT, s.mode)
        assertEquals(1, s.completed)
        assertTrue(s.running)
        assertEquals(30 * min, s.endAt)
        s = PomodoroEngine.finish(s, cfg, 30 * min)
        assertEquals(PomodoroEngine.FOCUS, s.mode)
        assertEquals(1, s.completed)
    }

    @Test
    fun fourthFocusLeadsToLongBreakThenDotsReset() {
        var s = PomodoroEngine.initial(cfg).copy(completed = 3)
        s = PomodoroEngine.finish(s, cfg, 0L)
        assertEquals(PomodoroEngine.LONG, s.mode)
        assertEquals(4, s.completed)
        assertEquals(15 * min, s.remainingMs)
        s = PomodoroEngine.finish(s, cfg, 15 * min)
        assertEquals(PomodoroEngine.FOCUS, s.mode)
        assertEquals(0, s.completed)
    }

    @Test
    fun withoutAutoStartTheNextSessionWaits() {
        val manual = cfg.copy(autoStart = false)
        val s = PomodoroEngine.finish(PomodoroEngine.toggle(PomodoroEngine.initial(manual), manual, 0L), manual, 25 * min)
        assertEquals(PomodoroEngine.SHORT, s.mode)
        assertFalse(s.running)
        assertEquals(5 * min, s.remainingMs)
        assertEquals(0L, s.endAt)
    }

    @Test
    fun advanceDoesNothingBeforeTheEnd() {
        val started = PomodoroEngine.toggle(PomodoroEngine.initial(cfg), cfg, 0L)
        val (s, ended) = PomodoroEngine.advance(started, cfg, 24 * min)
        assertEquals(0, ended)
        assertEquals(started, s)
    }

    @Test
    fun advanceCatchesUpOverSeveralSessions() {
        val started = PomodoroEngine.toggle(PomodoroEngine.initial(cfg), cfg, 0L)
        // 25 focus + 5 break + 25 focus = 55 minutes, so at 56 minutes we are 1 minute into a break.
        val (s, ended) = PomodoroEngine.advance(started, cfg, 56 * min)
        assertEquals(3, ended)
        assertEquals(PomodoroEngine.SHORT, s.mode)
        assertEquals(2, s.completed)
        assertEquals(4 * min, PomodoroEngine.remaining(s, 56 * min))
    }

    @Test
    fun advanceStopsWhenAutoStartIsOff() {
        val manual = cfg.copy(autoStart = false)
        val started = PomodoroEngine.toggle(PomodoroEngine.initial(manual), manual, 0L)
        val (s, ended) = PomodoroEngine.advance(started, manual, 500 * min)
        assertEquals(1, ended)
        assertFalse(s.running)
        assertEquals(PomodoroEngine.SHORT, s.mode)
    }

    @Test
    fun advanceLeavesPausedTimersAlone() {
        val paused = PomodoroEngine.initial(cfg)
        val (s, ended) = PomodoroEngine.advance(paused, cfg, 999 * min)
        assertEquals(0, ended)
        assertEquals(paused, s)
    }

    @Test
    fun resetAndSelect() {
        val running = PomodoroEngine.toggle(PomodoroEngine.initial(cfg), cfg, 0L)
        val reset = PomodoroEngine.reset(running, cfg)
        assertFalse(reset.running)
        assertEquals(25 * min, reset.remainingMs)

        val longBreak = PomodoroEngine.select(running.copy(completed = 2), cfg, PomodoroEngine.LONG)
        assertEquals(PomodoroEngine.LONG, longBreak.mode)
        assertFalse(longBreak.running)
        assertEquals(15 * min, longBreak.remainingMs)
        assertEquals(2, longBreak.completed)
    }

    @Test
    fun fractionRunsFromOneToZero() {
        val started = PomodoroEngine.toggle(PomodoroEngine.initial(cfg), cfg, 0L)
        assertEquals(1f, PomodoroEngine.fraction(started, cfg, 0L), 0.0001f)
        assertEquals(0.5f, PomodoroEngine.fraction(started, cfg, 25 * min / 2), 0.0001f)
        assertEquals(0f, PomodoroEngine.fraction(started, cfg, 60 * min), 0.0001f)
    }

    @Test
    fun oddSettingsAreKeptSane() {
        val odd = PomodoroConfig(focusMin = 0, shortMin = -3, longMin = 1, rounds = 0, autoStart = true)
        assertEquals(60_000L, PomodoroEngine.lengthMs(odd, PomodoroEngine.FOCUS))
        assertEquals(60_000L, PomodoroEngine.lengthMs(odd, PomodoroEngine.SHORT))
        val s = PomodoroEngine.finish(PomodoroEngine.initial(odd), odd, 0L)
        assertEquals(PomodoroEngine.LONG, s.mode)
        assertEquals(1, s.completed)
    }
}
