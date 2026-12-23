package com.hayeco.flipspaces.core.spatial

import com.hayeco.flipspaces.core.ShizukuStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unreleased: Presentation mode for glasses a phone only mirrors to (an Oppo Find N5 on ColorOS). */
class PresentedSpaceTest {
    private val presentation = DisplayFlags.FLAG_PRESENTATION
    private val privatePresentation = DisplayFlags.FLAG_PRESENTATION or DisplayFlags.FLAG_PRIVATE

    @Test
    fun aMirroredOrRefusedDisplayThatTakesAPresentationIsPresented() {
        assertTrue(PresentedSpace.wanted(mirror = true, refused = false, flags = presentation))
        assertTrue(PresentedSpace.wanted(mirror = false, refused = true, flags = presentation))
    }

    @Test
    fun anExtendedDisplayOpensTheSpaceOnItAsBefore() {
        assertFalse(PresentedSpace.wanted(mirror = false, refused = false, flags = presentation))
    }

    @Test
    fun aDisplayThatRefusesAPresentationIsNotPresented() {
        assertFalse(PresentedSpace.wanted(mirror = true, refused = true, flags = 0))
        assertFalse(PresentedSpace.wanted(mirror = true, refused = true, flags = privatePresentation))
    }

    @Test
    fun aPresentedSpaceDrawsOnTheGlassesAndHoldsNoTaskThere() {
        assertEquals(7, PresentedSpace.drawnOn(activityDisplay = 0, presentedOn = 7))
        assertEquals(PresentedSpace.NONE, PresentedSpace.taskDisplay(openedOn = 7, presentedOn = 7))
        // Opened on the glasses themselves: nothing changes.
        assertEquals(7, PresentedSpace.drawnOn(activityDisplay = 7, presentedOn = PresentedSpace.NONE))
        assertEquals(7, PresentedSpace.taskDisplay(openedOn = 7, presentedOn = PresentedSpace.NONE))
        assertFalse(SpaceUnplug.holdOnOpen(PresentedSpace.taskDisplay(7, 7)))
        assertTrue(SpaceUnplug.closeOnRemoved(7, 7))
    }

    private fun runs(started: Boolean = false, presented: Boolean = true, screenOn: Boolean = true, glassesThere: Boolean = true, keptAwake: Boolean = true, closing: Boolean = false) =
        PresentedSpace.runs(started, presented, screenOn, glassesThere, keptAwake, closing)

    @Test
    fun aPresentedSpaceKeepsRunningBehindAnotherAppOnThePhone() {
        assertTrue(runs())
        assertTrue(runs(started = true, screenOn = false))
        assertFalse(runs(screenOn = false))
        assertFalse(runs(glassesThere = false))
        assertFalse("a frozen process would leave a stuck picture", runs(keptAwake = false))
        assertFalse(runs(closing = true))
        // A Space on the glasses' own display stops with its activity, as before.
        assertFalse(runs(presented = false))
        assertTrue(runs(started = true, presented = false))
    }

    @Test
    fun aFoldedPhoneOpensThePresentedSpaceOnItsCover() {
        assertEquals(1, PresentedSpace.phoneScreen(1))
        assertEquals(0, PresentedSpace.phoneScreen(0))
        assertEquals(0, PresentedSpace.phoneScreen(null))
        val cmd = PresentedSpace.shellCommand(12, "pkg/.spatial.SpaceActivity", "present_on", PresentedSpace.phoneScreen(1))
        assertEquals("1", cmd[cmd.indexOf("--display") + 1])
    }

    @Test
    fun noAppIsSentToGlassesThatOnlyTakeAPresentation() {
        assertEquals(PresentedSpace.FullScreen.FILL_VIEW, PresentedSpace.fullScreen(presented = true, asked = true))
        assertEquals(PresentedSpace.FullScreen.KEEP_WINDOW, PresentedSpace.fullScreen(presented = true, asked = false))
        assertEquals(PresentedSpace.FullScreen.ON_GLASSES, PresentedSpace.fullScreen(presented = false, asked = true))
        assertEquals(PresentedSpace.FullScreen.ON_GLASSES, PresentedSpace.fullScreen(presented = false, asked = false))
    }

    @Test
    fun openTheSpaceSaysWhatIsMissingWhereTheFlatHomeIsRefusedToo() {
        val banner = FlatBanner.of(ShizukuStatus.NOT_RUNNING, helper = true)
        assertEquals(banner?.reason, PresentedSpace.insteadOfFlatHome(presents = true, banner = banner))
        assertNull(PresentedSpace.insteadOfFlatHome(presents = false, banner = banner))
        assertNull(PresentedSpace.insteadOfFlatHome(presents = true, banner = null))
    }

    @Test
    fun theShellStartsAPresentedSpaceOnThePhoneWithTheGlassesInItsExtra() {
        val cmd = PresentedSpace.shellCommand(12, "pkg/.spatial.SpaceActivity", "present_on")
        assertEquals("0", cmd[cmd.indexOf("--display") + 1])
        assertEquals(listOf("--ei", "present_on", "12"), cmd.takeLast(3))
        assertTrue("--windowingMode" !in cmd)
    }
}
