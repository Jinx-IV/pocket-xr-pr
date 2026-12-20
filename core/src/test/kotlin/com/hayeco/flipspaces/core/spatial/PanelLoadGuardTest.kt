package com.hayeco.flipspaces.core.spatial

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PanelLoadGuardTest {
    // Figures from Crr66's 1.7.3 logs (19 Dec 2026): miss share of the last frames, draw p90 minus the GPU's own p50, the
    // YouTube window's frames a second.

    @Test
    fun youTubeAtSixtyWithTheSpaceWaitingCapsTheWindows() {
        val g = PanelLoadGuard()
        // 22:31:38 and 22:31:43: 24 % then 82.5 % missed, YouTube sending 60.
        assertNull(g.line(0.242, 24.5, 60.0))
        assertNull(g.line(0.825, 24.4, 60.0))
        val line = g.line(0.875, 31.1, 60.0)
        assertNotNull(line)
        assertEquals(30, g.capFps)
        assertEquals(30, g.capFps(60))
        assertEquals(15, g.capFps(15))
        assertTrue(line!!, line.startsWith("windows held to 30 fps"))
    }

    @Test
    fun aHealthySpaceOrASlowAppLeavesTheWindowsAlone() {
        val g = PanelLoadGuard()
        // 1.7.0 at critical heat, YouTube at 60 and copied at 30: the Space missed little and did not wait.
        repeat(5) { assertNull(g.line(0.025, 0.0, 60.0)) }
        // Misses with no wait for the GPU (the launcher open, 22:25:34): not this.
        repeat(5) { assertNull(g.line(1.0, 3.0, 60.0)) }
        // Misses behind the GPU, but no window's app is fast: not this either.
        repeat(5) { assertNull(g.line(0.95, 20.0, 9.0)) }
        assertNull(g.capFps)
        assertEquals(60, g.capFps(60))
    }

    @Test
    fun liftsAfterTheHoldAndHoldsTwiceAsLongOnARelapse() {
        val g = PanelLoadGuard()
        g.line(0.9, 20.0, 60.0)
        g.line(0.9, 20.0, 60.0)
        assertEquals(30, g.capFps)
        // Clean from the start, but held for HOLD_LINES lines.
        repeat(PanelLoadGuard.HOLD_LINES - 1) { assertNull(g.line(0.01, 0.0, 60.0)) }
        assertNotNull(g.line(0.01, 0.0, 60.0))
        assertNull(g.capFps)
        // Back within a minute: held twice as long.
        g.line(0.9, 20.0, 60.0)
        val again = g.line(0.9, 20.0, 60.0)
        assertTrue(again!!, again.contains("held twice as long"))
        assertEquals(PanelLoadGuard.HOLD_LINES * 2, g.holdLines)
    }

    @Test
    fun staysCappedWhileTheSpaceStillMisses() {
        val g = PanelLoadGuard()
        g.line(0.9, 20.0, 60.0)
        g.line(0.9, 20.0, 60.0)
        repeat(20) { assertNull(g.line(0.4, 5.0, 60.0)) }
        assertEquals(30, g.capFps)
    }
}
