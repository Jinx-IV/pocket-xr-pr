package com.hayeco.flipspaces.core.pointer

import com.hayeco.flipspaces.core.Bounds
import com.hayeco.flipspaces.core.windows.WindowFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unreleased: with an app full screen on the glasses the Space stops drawing and the add-on's cursor
 * ([PointerController]) has the pointer. Spatial Mouse's aim was dropped there, so aiming the phone did nothing. Now the
 * phone's turn between aims moves the cursor, [PadDex.PX_PER_DEG] pixels a degree, as a pad move's turn does.
 */
class SpatialMouseFullScreenTest {
    private val windows = listOf(WindowFrame(1, Bounds(0, 0, 1920, 1080), "Netflix", layer = 1))
    private val pointer = PointerController(Bounds(0, 0, 1920, 1080))
    private val centre = Point(960f, 540f)
    private var now = 0L

    /** One sensor update, 20 ms after the last (SENSOR_DELAY_GAME). */
    private fun aim(yawDeg: Float, pitchDeg: Float = 0f, afterMs: Long = 20): List<PointerAction> {
        now += afterMs
        return pointer.handle(PadSignal.Aim(yawDeg, pitchDeg), now, windows)
    }

    private fun send(s: PointerSignal): List<PointerAction> {
        now += 20
        return pointer.handle(s, now, windows)
    }

    private fun assertAt(x: Float, y: Float) {
        assertEquals(x, pointer.cursor.x, 0.01f)
        assertEquals(y, pointer.cursor.y, 0.01f)
    }

    @Test fun turningThePhoneMovesTheCursor() {
        assertTrue("the first aim is only the reference", aim(40f, 5f).isEmpty())
        assertEquals(centre, pointer.cursor)
        aim(42f, 6f)
        assertAt(960f + 2 * 25f, 540f - 25f)
        aim(41f, 4f)
        assertAt(960f + 25f, 540f + 25f)
    }

    @Test fun turningPastBehindWrapsInsteadOfJumping() {
        aim(179f)
        aim(-179f)
        assertAt(960f + 2 * 25f, 540f)
        aim(178f)
        assertAt(960f - 25f, 540f)
    }

    @Test fun aimAfterAPauseTakesUpFromTheCursor() {
        aim(0f)
        aim(4f)
        assertAt(1060f, 540f)
        // The trackpad was left (no aims) while the phone turned 30 degrees: no jump when it comes back.
        assertTrue(aim(34f, afterMs = 2_000).isEmpty())
        assertAt(1060f, 540f)
        aim(35f)
        assertAt(1085f, 540f)
    }

    @Test fun aStillPhoneLeavesTheCursorAlone() {
        aim(10f, 3f)
        // A phone at rest on a table: the sensor's noise moves nothing, so the ring can hide over a film.
        for (i in 0 until 50) assertTrue(aim(10f + (i % 3) * 0.02f, 3f - (i % 2) * 0.02f).isEmpty())
        assertEquals(centre, pointer.cursor)
    }

    @Test fun aTapClicksWhereThePhoneAims() {
        aim(0f)
        aim(-8f, 4f)
        assertAt(760f, 440f)
        send(PointerSignal.Down(pad = true))
        // The thumb's tap shakes the phone a little, inside the tap's slop.
        aim(-8.3f, 4.2f)
        val up = send(PointerSignal.Up())
        assertEquals(listOf(PointerAction.Tap(Point(760f, 440f))), up.filterIsInstance<PointerAction.Tap>())
    }

    @Test fun aOneFingerScrollHoldsTheCursorOnWhatItScrolls() {
        aim(0f)
        aim(2f)
        assertAt(1010f, 540f)
        send(PadSignal.Scroll(0f, 0f, 0f, 0f, Phase.BEGIN, oneFinger = true))
        aim(6f, 2f)
        send(PadSignal.Scroll(0f, 0f, 0f, -0.1f, Phase.END, oneFinger = true))
        assertAt(1010f, 540f)
        // After, the phone moves it on from there.
        aim(7f, 2f)
        assertAt(1035f, 540f)
    }
}
