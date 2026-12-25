package com.ry4nyeo.dockby

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenRulesTest {
    /** Locked, screen off, resting on a charger: everything is in place. */
    private val ready = OpenInputs()

    private fun reason(i: OpenInputs) = OpenRules.blocked(i)?.reason

    @Test
    fun opensWhenLockedAndRestingOnACharger() {
        assertNull(OpenRules.blocked(ready))
        // Also over the lock screen while it is lit.
        assertNull(OpenRules.blocked(ready.copy(screenOn = true)))
    }

    @Test
    fun opensOnBatteryOnceStillUncoveredAndCharged() {
        val onBattery = ready.copy(charging = false, stillMs = 3000, batteryPercent = 80)
        assertNull(OpenRules.blocked(onBattery))
        assertEquals("not still for long enough", reason(onBattery.copy(stillMs = 2999)))
        assertEquals("covered, as in a pocket", reason(onBattery.copy(covered = true)))
        assertEquals("battery below the limit", reason(onBattery.copy(batteryPercent = 19)))
        assertNull(OpenRules.blocked(onBattery.copy(batteryPercent = 20)))
        // An unknown battery level does not keep it shut.
        assertNull(OpenRules.blocked(onBattery.copy(batteryPercent = -1)))
    }

    @Test
    fun onAChargerAShortRestIsEnough() {
        assertEquals("still being put down", reason(ready.copy(stillMs = 999)))
        assertNull(OpenRules.blocked(ready.copy(stillMs = 1000)))
        // Low battery does not matter on a charger.
        assertNull(OpenRules.blocked(ready.copy(batteryPercent = 5)))
    }

    @Test
    fun staysShutWhileCoveredEvenOnACharger() {
        // A phone on a power bank in a pocket or bag counts as charging.
        val verdict = OpenRules.blocked(ready.copy(covered = true))
        assertEquals("covered, as in a pocket", verdict?.reason)
        assertTrue("opens by itself once uncovered", (verdict?.retryMs ?: 0L) > 0L)
    }

    @Test
    fun staysShutDuringACall() {
        val verdict = OpenRules.blocked(ready.copy(screenOn = true, inCall = true))
        assertEquals("a call is ringing or in progress", verdict?.reason)
        assertTrue((verdict?.retryMs ?: 0L) > 0L)
        assertEquals("a call is ringing or in progress", reason(ready.copy(inCall = true)))
    }

    @Test
    fun staysShutWhenTheUserSaidSo() {
        assertEquals("opening by itself is switched off", reason(ready.copy(autoLaunch = false)))
        assertEquals("closed by the user until the next lock", reason(ready.copy(dismissed = true)))
        assertEquals(
            "switched off with the power button until the next unlock",
            reason(ready.copy(suppressed = true))
        )
        assertEquals("phone is unlocked and in use", reason(ready.copy(screenOn = true, locked = false)))
        assertEquals("already showing", reason(ready.copy(showing = true)))
        assertEquals("not resting on a charger or stand", reason(ready.copy(mayShow = false)))
        assertEquals("the appear-on-top permission is missing", reason(ready.copy(overlayAllowed = false)))
    }

    @Test
    fun waitsWhileTheScreenIsStillSwitchingOff() {
        val verdict = OpenRules.blocked(ready.copy(switchingOff = true))
        assertEquals("the screen is still switching off", verdict?.reason)
        assertTrue("looked at again by itself", (verdict?.retryMs ?: 0L) > 0L)
    }

    @Test
    fun waitsForAPhoneThatLocksAMomentAfterItsScreenGoesOff() {
        val pending = ready.copy(locked = false, secure = true)
        val verdict = OpenRules.blocked(pending)
        assertEquals("the phone has not locked itself yet", verdict?.reason)
        assertTrue((verdict?.retryMs ?: 0L) > 0L)
        // A phone with no PIN, pattern or password has nothing to wait for.
        assertNull(OpenRules.blocked(pending.copy(secure = false)))
        // Once the lock screen is up it opens.
        assertNull(OpenRules.blocked(pending.copy(locked = true)))
    }

    @Test
    fun givesTheLastAttemptTimeToAppearThenTriesAgainAFewTimes() {
        val verdict = OpenRules.blocked(ready.copy(sinceLaunchMs = 1000, failedLaunches = 1))
        assertEquals("just launched", verdict?.reason)
        assertTrue((verdict?.retryMs ?: 0L) >= 2000L)
        assertNull(OpenRules.blocked(ready.copy(sinceLaunchMs = 3000, failedLaunches = 2)))
        val gaveUp = OpenRules.blocked(ready.copy(sinceLaunchMs = 3000, failedLaunches = 3))
        assertTrue(gaveUp!!.reason.startsWith("the screen did not appear"))
        assertEquals("only a new lock tries again", 0L, gaveUp.retryMs)
    }

    @Test
    fun reasonsOnlyANewEventCanChangeAreNotRetried() {
        for (i in listOf(
            ready.copy(autoLaunch = false),
            ready.copy(dismissed = true),
            ready.copy(suppressed = true),
            ready.copy(mayShow = false),
            ready.copy(screenOn = true, locked = false),
            ready.copy(charging = false, batteryPercent = 5)
        )) {
            assertEquals(0L, OpenRules.blocked(i)!!.retryMs)
        }
    }

    @Test
    fun screenCountsAsSwitchingOffUntilTheSystemSaysItIsOff() {
        val watch = ScreenOffWatch(screenOffNow = false)
        assertFalse(watch.switchingOff(screenOn = true, nowMs = 0))
        // Power button pressed: off, but no notice yet.
        assertTrue(watch.switchingOff(screenOn = false, nowMs = 1000))
        assertTrue(watch.switchingOff(screenOn = false, nowMs = 1800))
        watch.onNotice(off = true)
        assertFalse(watch.switchingOff(screenOn = false, nowMs = 1900))
        assertFalse(watch.gaveUp)
    }

    @Test
    fun anOldOffNoticeDoesNotCountForTheNextTimeTheScreenGoesOff() {
        val watch = ScreenOffWatch(screenOffNow = true)
        assertFalse("started with the screen already off", watch.switchingOff(false, 0))
        // Woken and seen on, even though the "came on" notice has not arrived.
        assertFalse(watch.switchingOff(true, 5000))
        assertTrue(watch.switchingOff(false, 6000))
        // The notices for the wake and for this switch-off arrive in order.
        watch.onNotice(off = false)
        assertTrue(watch.switchingOff(false, 6200))
        watch.onNotice(off = true)
        assertFalse(watch.switchingOff(false, 6300))
    }

    @Test
    fun stopsWaitingIfTheNoticeNeverComes() {
        val watch = ScreenOffWatch(screenOffNow = false, graceMs = 5000)
        assertTrue(watch.switchingOff(false, 10_000))
        assertTrue(watch.switchingOff(false, 14_999))
        assertFalse(watch.switchingOff(false, 15_000))
        assertTrue(watch.gaveUp)
        // The next time the screen goes off it waits again.
        assertFalse(watch.switchingOff(true, 20_000))
        assertFalse(watch.gaveUp)
        assertTrue(watch.switchingOff(false, 21_000))
    }
}
