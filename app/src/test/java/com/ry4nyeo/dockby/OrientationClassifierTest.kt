package com.ry4nyeo.dockby

import org.junit.Assert.assertEquals
import org.junit.Test

class OrientationClassifierTest {
    private val none = OrientationClassifier.NONE
    private val land = OrientationClassifier.LANDSCAPE
    private val up = OrientationClassifier.UPRIGHT

    @Test
    fun sidewaysOnAStandIsLandscapeEitherWayRound() {
        assertEquals(land, OrientationClassifier.classify(none, 8.5f, 0.4f))
        assertEquals(land, OrientationClassifier.classify(none, -8.5f, 0.4f))
        // Leaning well back on the stand still counts.
        assertEquals(land, OrientationClassifier.classify(none, 5.6f, 0.2f))
    }

    @Test
    fun standingUprightIsUpright() {
        assertEquals(up, OrientationClassifier.classify(none, 0.3f, 9.0f))
        assertEquals(up, OrientationClassifier.classify(none, -1.0f, 6.0f))
    }

    @Test
    fun flatOnATableIsNeither() {
        assertEquals(none, OrientationClassifier.classify(none, 0.2f, 0.3f))
        assertEquals(none, OrientationClassifier.classify(land, 0.2f, 0.3f))
        assertEquals(none, OrientationClassifier.classify(up, 0.2f, 0.3f))
    }

    @Test
    fun upsideDownIsNotUpright() {
        assertEquals(none, OrientationClassifier.classify(none, 0.3f, -9.0f))
        assertEquals(none, OrientationClassifier.classify(up, 0.3f, -9.0f))
    }

    @Test
    fun diagonalDoesNotEnterAState() {
        assertEquals(none, OrientationClassifier.classify(none, 6.9f, 6.9f))
    }

    @Test
    fun smallWobblesDoNotLeaveAState() {
        // Below the entry threshold but above the exit threshold.
        assertEquals(land, OrientationClassifier.classify(land, 4.0f, 2.0f))
        assertEquals(up, OrientationClassifier.classify(up, 2.0f, 4.0f))
    }

    @Test
    fun turningFromSidewaysToUprightSwitches() {
        assertEquals(up, OrientationClassifier.classify(land, 1.0f, 9.0f))
        assertEquals(land, OrientationClassifier.classify(up, 9.0f, 1.0f))
    }
}
