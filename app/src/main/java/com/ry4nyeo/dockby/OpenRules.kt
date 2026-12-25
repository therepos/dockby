package com.ry4nyeo.dockby

/**
 * Everything the decision to open the charging screen by itself looks at, gathered in one place so
 * the decision is a pure function that can be unit tested.
 */
data class OpenInputs(
    val autoLaunch: Boolean = true,
    /** The charging screen is on the display right now. */
    val showing: Boolean = false,
    val dismissed: Boolean = false,
    val suppressed: Boolean = false,
    /** Milliseconds since the last attempt to open the screen. */
    val sinceLaunchMs: Long = Long.MAX_VALUE,
    /** Attempts in a row after which the screen did not appear. */
    val failedLaunches: Int = 0,
    /** Resting the right way for the chosen options (see DockState.mayShow). */
    val mayShow: Boolean = true,
    val charging: Boolean = true,
    val stillMs: Long = Long.MAX_VALUE,
    /** The proximity sensor is covered, as in a pocket or a bag. */
    val covered: Boolean = false,
    /** A call is ringing or in progress (the phone's audio is in a call mode). */
    val inCall: Boolean = false,
    /** 0 to 100, or -1 when unknown. */
    val batteryPercent: Int = 100,
    val screenOn: Boolean = false,
    /** The lock screen is up. */
    val locked: Boolean = true,
    /** A PIN, pattern or password is set. */
    val secure: Boolean = true,
    /** The screen is going off but the system has not said so yet (see ScreenOffWatch). */
    val switchingOff: Boolean = false,
    val overlayAllowed: Boolean = true
)

/** Why the screen may not open now. [retryMs] is 0 when only a new event can change the answer. */
data class Blocked(val reason: String, val retryMs: Long = 0L)

object OpenRules {
    /** How long the phone must stand still before opening on battery. */
    const val STILL_MS = 3000L

    /** On a charger a shorter rest is enough; it only rules out a phone still in the hand. */
    const val STILL_CHARGING_MS = 1000L

    /** A new attempt waits this long for the previous one to appear. */
    const val LAUNCH_GAP_MS = 3000L

    /** After this many attempts in a row that did not appear, wait for the next lock. */
    const val MAX_FAILED_LAUNCHES = 3

    const val MIN_BATTERY_PERCENT = 20

    /** Returns null when the screen may open now. Every reason is logged as "open: not now, <reason>". */
    fun blocked(i: OpenInputs): Blocked? = when {
        !i.autoLaunch -> Blocked("opening by itself is switched off")
        i.showing -> Blocked("already showing")
        i.dismissed -> Blocked("closed by the user until the next lock")
        i.suppressed -> Blocked("switched off with the power button until the next unlock")
        i.sinceLaunchMs < LAUNCH_GAP_MS ->
            Blocked("just launched", (LAUNCH_GAP_MS - i.sinceLaunchMs).coerceAtLeast(0L) + 200L)
        i.failedLaunches >= MAX_FAILED_LAUNCHES ->
            Blocked("the screen did not appear after ${i.failedLaunches} tries, waiting for the next lock")
        !i.mayShow -> Blocked("not resting on a charger or stand")
        // The call screen shows over the lock screen; opening would cover it.
        i.inCall -> Blocked("a call is ringing or in progress", 3000L)
        !i.charging && i.stillMs < STILL_MS -> Blocked("not still for long enough", 500L)
        // On a charger too: a phone on a power bank in a pocket or bag counts as charging.
        i.covered -> Blocked("covered, as in a pocket", 1000L)
        !i.charging && i.batteryPercent in 0 until MIN_BATTERY_PERCENT -> Blocked("battery below the limit")
        i.charging && i.stillMs < STILL_CHARGING_MS -> Blocked("still being put down", 500L)
        i.screenOn && !i.locked -> Blocked("phone is unlocked and in use")
        // Opening now would turn the screen back on in the middle of switching off, and the
        // "screen went off" notice that follows would look like the user switching Dockby off.
        i.switchingOff -> Blocked("the screen is still switching off", 500L)
        // A phone that locks a few seconds after its screen goes off: opening before that would
        // wake it unlocked and, as this screen stays on, keep it unlocked.
        !i.screenOn && !i.locked && i.secure -> Blocked("the phone has not locked itself yet", 1000L)
        !i.overlayAllowed -> Blocked("the appear-on-top permission is missing")
        else -> null
    }
}

/**
 * Tells whether the phone is in the middle of switching its screen off.
 *
 * The phone counts as "screen off" the moment the power button is pressed, but the system only
 * announces it once the screen has really gone dark, up to a second or more later.
 */
class ScreenOffWatch(screenOffNow: Boolean, private val graceMs: Long = 5000L) {
    private var noticeSeen = screenOffNow
    private var offFirstSeenAt = 0L

    /** True when [switchingOff] last gave up waiting for the notice. */
    var gaveUp = false
        private set

    /** The system announced that the screen went off (true) or came on (false). */
    fun onNotice(off: Boolean) {
        noticeSeen = off
        offFirstSeenAt = 0L
        gaveUp = false
    }

    /**
     * True while the screen is off but the system has not announced it yet. Stops waiting after
     * [graceMs], in case the notice never comes.
     */
    fun switchingOff(screenOn: Boolean, nowMs: Long): Boolean {
        if (screenOn) {
            // Seen on: any earlier "went off" notice is out of date.
            noticeSeen = false
            offFirstSeenAt = 0L
            gaveUp = false
            return false
        }
        if (noticeSeen) return false
        if (offFirstSeenAt == 0L) offFirstSeenAt = nowMs
        gaveUp = nowMs - offFirstSeenAt >= graceMs
        return !gaveUp
    }
}
