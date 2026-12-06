package com.ry4nyeo.dockby

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OrientationClassifierTest {
    private val none = OrientationClassifier.NONE
    private val land = OrientationClassifier.LANDSCAPE
    private val up = OrientationClassifier.UPRIGHT
    private val flat = OrientationClassifier.FLAT

    private fun classify(current: Int, x: Float, y: Float, z: Float = 1.0f) =
        OrientationClassifier.classify(current, x, y, z)

    @Test
    fun sidewaysOnAStandIsLandscapeEitherWayRound() {
        assertEquals(land, classify(none, 8.5f, 0.4f, 4.5f))
        assertEquals(land, classify(none, -8.5f, 0.4f, 4.5f))
        // Leaning well back on the stand still counts.
        assertEquals(land, classify(none, 5.6f, 0.2f, 8.0f))
    }

    @Test
    fun standingUprightIsUpright() {
        assertEquals(up, classify(none, 0.3f, 9.0f, 3.5f))
        assertEquals(up, classify(none, -1.0f, 6.0f, 7.6f))
    }

    @Test
    fun faceUpOnATableIsFlat() {
        assertEquals(flat, classify(none, 0.2f, 0.3f, 9.8f))
        assertEquals(flat, classify(land, 0.2f, 0.3f, 9.8f))
        assertEquals(flat, classify(up, 0.2f, 0.3f, 9.8f))
        // Small wobbles do not leave flat.
        assertEquals(flat, classify(flat, 3.2f, 1.0f, 7.4f))
    }

    @Test
    fun faceDownIsNothing() {
        assertEquals(none, classify(none, 0.2f, 0.3f, -9.8f))
        assertEquals(none, classify(flat, 0.2f, 0.3f, -9.8f))
    }

    @Test
    fun upsideDownIsNotUpright() {
        assertEquals(none, classify(none, 0.3f, -9.0f))
        assertEquals(none, classify(up, 0.3f, -9.0f))
    }

    @Test
    fun diagonalDoesNotEnterAState() {
        assertEquals(none, classify(none, 6.9f, 6.9f))
    }

    @Test
    fun smallWobblesDoNotLeaveAState() {
        // Below the entry threshold but above the exit threshold.
        assertEquals(land, classify(land, 4.0f, 2.0f, 8.6f))
        assertEquals(up, classify(up, 2.0f, 4.0f, 8.6f))
    }

    @Test
    fun turningBetweenStatesSwitches() {
        assertEquals(up, classify(land, 1.0f, 9.0f))
        assertEquals(land, classify(up, 9.0f, 1.0f))
        assertEquals(land, classify(flat, 9.0f, 1.0f, 3.0f))
    }

    @Test
    fun stillnessGrowsWhileThePhoneRests() {
        val t = StillnessTracker()
        assertEquals(0L, t.update(9.8f, 0f, 0f, 1_000L))
        assertEquals(1_500L, t.update(9.7f, 0.1f, 0.1f, 2_500L))
        assertEquals(3_200L, t.update(9.8f, 0.0f, 0.2f, 4_200L))
    }

    @Test
    fun movementStartsTheStillnessCountAgain() {
        val t = StillnessTracker()
        t.update(9.8f, 0f, 0f, 0L)
        assertEquals(2_000L, t.update(9.8f, 0f, 0f, 2_000L))
        // Picked up: the reading changes a lot.
        assertEquals(0L, t.update(4.0f, 6.0f, 5.0f, 2_100L))
        assertEquals(900L, t.update(4.1f, 6.0f, 5.0f, 3_000L))
        t.reset()
        assertEquals(0L, t.update(4.1f, 6.0f, 5.0f, 9_000L))
    }

    @Test
    fun slowDriftIsNotMistakenForStillness() {
        // Each step is small, but together they move well away from where the count began.
        val t = StillnessTracker()
        var still = 0L
        for (i in 0..20) {
            still = t.update(9.8f - i * 0.3f, i * 0.3f, 0f, i * 200L)
        }
        assertTrue(still < 1_000L)
    }

    @Test
    fun distanceIsTheSumOfTheAxisChanges() {
        assertEquals(19.8f, StillnessTracker.distance(2f, 6f, 6f, 9.8f, 0f, 0f), 0.001f)
        assertEquals(0f, StillnessTracker.distance(1f, 2f, 3f, 1f, 2f, 3f), 0.001f)
    }
}
