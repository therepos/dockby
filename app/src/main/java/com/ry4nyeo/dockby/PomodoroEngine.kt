package com.ry4nyeo.dockby

data class PomodoroConfig(
    val focusMin: Int = 25,
    val shortMin: Int = 5,
    val longMin: Int = 15,
    val rounds: Int = 4,
    val autoStart: Boolean = true
)

/**
 * [running] sessions count down to the wall-clock time [endAt];
 * paused sessions keep what is left in [remainingMs].
 * [completed] is the number of focus rounds finished in the current set.
 */
data class PomodoroState(
    val mode: Int,
    val running: Boolean,
    val remainingMs: Long,
    val endAt: Long,
    val completed: Int
)

/** The pomodoro rules as pure functions, so they can be unit tested. */
object PomodoroEngine {
    const val FOCUS = 0
    const val SHORT = 1
    const val LONG = 2

    fun lengthMs(cfg: PomodoroConfig, mode: Int): Long {
        val minutes = when (mode) {
            SHORT -> cfg.shortMin
            LONG -> cfg.longMin
            else -> cfg.focusMin
        }
        return minutes.coerceAtLeast(1) * 60_000L
    }

    fun initial(cfg: PomodoroConfig) =
        PomodoroState(FOCUS, false, lengthMs(cfg, FOCUS), 0L, 0)

    fun remaining(s: PomodoroState, now: Long): Long =
        if (s.running) (s.endAt - now).coerceAtLeast(0L) else s.remainingMs.coerceAtLeast(0L)

    /** Start if paused, pause if running. */
    fun toggle(s: PomodoroState, cfg: PomodoroConfig, now: Long): PomodoroState =
        if (s.running) {
            s.copy(running = false, remainingMs = remaining(s, now), endAt = 0L)
        } else {
            val left = if (s.remainingMs > 0) s.remainingMs else lengthMs(cfg, s.mode)
            s.copy(running = true, remainingMs = left, endAt = now + left)
        }

    /** Back to the full length of the current session, paused. */
    fun reset(s: PomodoroState, cfg: PomodoroConfig): PomodoroState =
        s.copy(running = false, remainingMs = lengthMs(cfg, s.mode), endAt = 0L)

    /** Switch to another session type at its full length, paused. */
    fun select(s: PomodoroState, cfg: PomodoroConfig, mode: Int): PomodoroState =
        PomodoroState(mode, false, lengthMs(cfg, mode), 0L, s.completed.coerceIn(0, cfg.rounds.coerceAtLeast(1)))

    /** The session ended at [at]: move to the next one. */
    fun finish(s: PomodoroState, cfg: PomodoroConfig, at: Long): PomodoroState {
        val rounds = cfg.rounds.coerceAtLeast(1)
        val nextMode: Int
        val completed: Int
        when (s.mode) {
            FOCUS -> {
                completed = (s.completed + 1).coerceAtMost(rounds)
                nextMode = if (completed >= rounds) LONG else SHORT
            }
            LONG -> {
                completed = 0
                nextMode = FOCUS
            }
            else -> {
                completed = s.completed
                nextMode = FOCUS
            }
        }
        val length = lengthMs(cfg, nextMode)
        return PomodoroState(
            mode = nextMode,
            running = cfg.autoStart,
            remainingMs = length,
            endAt = if (cfg.autoStart) at + length else 0L,
            completed = completed
        )
    }

    /**
     * Applies every session change that is already due at [now].
     * Returns the new state and how many sessions ended.
     */
    fun advance(s: PomodoroState, cfg: PomodoroConfig, now: Long): Pair<PomodoroState, Int> {
        var current = s
        var ended = 0
        while (current.running && current.endAt <= now && ended < 500) {
            current = finish(current, cfg, current.endAt)
            ended++
        }
        return Pair(current, ended)
    }

    /** Portion of the session still to go, from 1 (just started) to 0 (done). */
    fun fraction(s: PomodoroState, cfg: PomodoroConfig, now: Long): Float {
        val length = lengthMs(cfg, s.mode)
        return (remaining(s, now).toFloat() / length.toFloat()).coerceIn(0f, 1f)
    }
}
