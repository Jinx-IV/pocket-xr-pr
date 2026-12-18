package com.hayeco.flipspaces.core.spatial

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unreleased (Crr66, Galaxy S20 + VITURE Luma XR): Wide view gave YouTube 2094x880 at 235 dpi, 599 dp across its
 * smallest side, one under the 600 dp where apps take their tablet layout.
 */
class WideViewTabletLineTest {
    /** Android's own smallest width: whole dp, rounded down. */
    private fun androidSmallestDp(spec: PanelDisplaySpec) = minOf(spec.widthPx, spec.heightPx) * 160 / spec.dpi

    @Test
    fun crr66sWindowReachesTheTabletLine() {
        val dpi = PanelDisplaySize.densityFor(2094, 880, 1426f * 599f, WideView.MIN_SMALLEST_DP)
        assertEquals(234, dpi)
        assertTrue(androidSmallestDp(PanelDisplaySpec(2094, 880, dpi)) >= 600)
    }

    @Test
    fun theFloorNeverRoundsUpAtAnySize() {
        for (hp in 400..2400 step 2) {
            val dpi = PanelDisplaySize.densityFor(hp * 2, hp, 1f, WideView.MIN_SMALLEST_DP)
            if (dpi == PanelDisplaySize.LOWEST_DPI) continue
            assertTrue("$hp px at $dpi dpi", androidSmallestDp(PanelDisplaySpec(hp * 2, hp, dpi)) >= 600)
        }
    }
}
