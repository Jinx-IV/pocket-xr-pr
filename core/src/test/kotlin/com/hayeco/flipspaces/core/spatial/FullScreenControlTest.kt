package com.hayeco.flipspaces.core.spatial

import com.hayeco.flipspaces.core.pointer.PadSignal
import com.hayeco.flipspaces.core.pointer.PointerSignal
import com.hayeco.flipspaces.core.spatial.WindowControls.Control
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Bridge test 10 (Crr66: "can I somehow switch to Fullscreen, like netflix does it?"): a Full screen button under an app's
 * window, one space right of Fit video, in the same capsule, and a press on it is a press of Full screen.
 */
class FullScreenControlTest {
    private val windows = listOf(
        SpacePanel(1, "YouTube", "com.google.android.youtube", "a", yawDeg = 0f, pitchDeg = 0f),
        SpacePanel(2, "YouTube", "com.google.android.youtube", "a", yawDeg = 0f, pitchDeg = 0f, widthDeg = 80f, heightDeg = 45f),
        SpacePanel(3, "YouTube", "com.google.android.youtube", "a", yawDeg = 0f, pitchDeg = 0f, widthDeg = 14f, heightDeg = 12f, distanceM = 0.6f),
        SpacePanel(4, "YouTube", "com.google.android.youtube", "a", yawDeg = 0f, pitchDeg = 0f, curve = 0.6f),
    )

    @Test
    fun fullScreenSitsOneSpaceRightOfFitVideoInTheSameRow() {
        for (p in windows) {
            val l = WindowControls.layout(p)
            val fit = l.of(Control.FIT_VIDEO)
            val full = l.of(Control.FULL_SCREEN)
            val w = PanelCurve.arcWidthM(p)
            assertEquals(fit.v0, full.v0, 1e-6f)
            assertEquals(fit.v1, full.v1, 1e-6f)
            assertEquals(l.spaceM, (full.u0 - fit.u1) * w, 1e-5f)
            assertEquals(fit.u1 - fit.u0, full.u1 - full.u0, 1e-6f)
            assertTrue(full.round)
            assertTrue("still on the window's width", full.u1 <= 1f)
        }
    }

    @Test
    fun aPressOnItIsFullScreenAndFitVideoKeepsItsOwn() {
        for (p in windows) {
            val l = WindowControls.layout(p)
            for (c in listOf(Control.KEYBOARD, Control.IMMERSIVE, Control.WIDE_VIEW, Control.FIT_VIDEO, Control.FULL_SCREEN)) {
                val place = l.of(c)
                assertEquals(c, WindowControls.at(p, place.xCentre, place.yCentre))
            }
        }
    }

    /** 1.9.1 (John Davis: "ability to trigger keyboard under each window"). */
    @Test
    fun theKeyboardIsAtTheOtherEndOfTheRowAndAPressAsksForItUnderThatWindow() {
        for (p in windows) {
            val l = WindowControls.layout(p)
            val key = l.of(Control.KEYBOARD)
            assertEquals("the row is even round Wide view", 1f - l.of(Control.FULL_SCREEN).u1, key.u0, 1e-5f)
            assertTrue("still on the window's width", key.u0 >= 0f)
            // The tall window's row is out of view with the head level.
            if (p.heightDeg > 40f) continue
            val pointer = SpatialPointer(ViewFrustum(1920, 1080, 70f))
            val layout = SpaceLayout(listOf(p))
            val at = Angles.of(PanelCurve.point(p, key.xCentre, key.yCentre))
            val pixels = { _: Int -> Pair(1280, 720) }
            pointer.frame(Quat.IDENTITY, layout, 16L)
            pointer.handle(PadSignal.Move(0f, 0f, at.yawDeg - pointer.offsetYaw, at.pitchDeg - pointer.offsetPitch), Quat.IDENTITY, layout, pixels)
            val out = pointer.handle(PointerSignal.Down(pad = true), Quat.IDENTITY, layout, pixels)
            assertEquals(listOf(SpaceAction.KeyboardPanel(p.id)), out.filterIsInstance<SpaceAction.KeyboardPanel>())
        }
    }

    @Test
    fun itSharesTheCapsuleUnderTheWindow() {
        val under = WindowControls.capsules(windows[0]).single { Control.FIT_VIDEO in it.controls }
        assertEquals(listOf(Control.KEYBOARD, Control.IMMERSIVE, Control.WIDE_VIEW, Control.FIT_VIDEO, Control.FULL_SCREEN), under.controls)
    }

    @Test
    fun pocketXrsOwnWindowsHaveNone() {
        val own = SpacePanel(5, "Settings", "", "", yawDeg = 0f, pitchDeg = 0f)
        assertTrue(!own.isApp && WindowControls.layout(own).places.none { it.control == Control.FULL_SCREEN })
    }
}
