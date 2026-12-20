package com.hayeco.flipspaces.core.spatial

import org.junit.Assert.assertEquals
import org.junit.Test

/** Unreleased (a Luma Ultra tester, 20 Dec 2026): Recenter in Immersive brings the movie window in front. */
class RecentreImmersiveTest {
    private fun panel(id: Int, yaw: Float, w: Float = 30f) = SpacePanel(id, "$id", "$id", "$id", yawDeg = yaw, pitchDeg = 0f, widthDeg = w, heightDeg = 20f)

    private val row = listOf(panel(1, -40f), panel(2, 0f), panel(3, 40f))

    @Test
    fun immersiveWindowComesInFrontNotTheMiddleOfAll() {
        // Three windows in a row, the right one made Immersive: Recenter faces it, not the row's middle.
        assertEquals(40f, RecentreContent.yaw(row, focusedId = 3, immersiveId = 3), 0.01f)
    }

    @Test
    fun withoutImmersiveTheMiddleStillComesInFront() {
        assertEquals(0f, RecentreContent.yaw(row, focusedId = 3), 0.01f)
    }

    @Test
    fun anImmersiveIdNoLongerInTheLayoutFallsBackToTheMiddle() {
        assertEquals(0f, RecentreContent.yaw(row, focusedId = null, immersiveId = 9), 0.01f)
    }
}
