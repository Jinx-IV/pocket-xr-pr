package com.hayeco.flipspaces.core.spatial

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unreleased (Mike, 23 Dec 2026): no glow round the Immersive window. [ImmersiveMode.isScreen] says which window that is. */
class ImmersiveNoGlowTest {
    private fun panel(id: Int, yaw: Float) = SpacePanel(id, "$id", "$id", "$id", yawDeg = yaw, pitchDeg = 0f, widthDeg = 40f, heightDeg = 22.5f)

    private val layout = SpaceLayout(listOf(panel(1, -30f), panel(2, 30f)))

    @Test
    fun onlyTheMovieWindowIsUnlitFromTheStartUntilImmersiveIsLeft() {
        val m = ImmersiveMode()
        assertFalse("an ordinary window before", m.isScreen(1))

        assertTrue(m.enter(layout, 1, gazeYaw = 0f, gazePitch = 0f, nowMs = 0L))
        assertTrue("from the press on, so the glow is gone before the screen lands", m.isScreen(1))
        assertFalse("the others are not it", m.isScreen(2))

        m.step(layout, 10_000L)
        assertTrue(m.phase == ImmersiveMode.Phase.ON)
        assertTrue(m.isScreen(1))

        m.exit(20_000L)
        assertFalse("on its way back it lights again", m.isScreen(1))
        m.step(layout, 30_000L)
        assertFalse(m.isScreen(1))
    }

    @Test
    fun aLayoutChosenInImmersiveLightsTheWindowAgain() {
        val m = ImmersiveMode()
        m.enter(layout, 1, gazeYaw = 0f, gazePitch = 0f, nowMs = 0L)
        m.leave(layout)
        assertFalse(m.isScreen(1))
    }
}
