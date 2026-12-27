package com.hayeco.flipspaces.core.spatial

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Densities from Anton Kravchenko's log of 27 Dec 2026 (YouTube on a vivo V2562, 1.9.3). */
class StaleDensityTest {
    @Test
    fun `Wide view's drop from 330 is stale, on and off`() {
        assertTrue(StaleDensity.stale(330, 203))
        assertTrue(StaleDensity.stale(330, 165))
        assertTrue(StaleDensity.stale(165, 330))
        assertTrue(StaleDensity.stale(330, WideView.DPI))
    }

    @Test
    fun `an app started with Wide view on is not, through its small resizes`() {
        listOf(164, 166, 177, 201).forEach { assertFalse("$it", StaleDensity.stale(165, it)) }
        assertFalse(StaleDensity.stale(297, 330))
    }

    @Test
    fun `an unknown density is never stale`() {
        assertFalse(StaleDensity.stale(0, 165))
        assertFalse(StaleDensity.stale(330, 0))
    }
}
