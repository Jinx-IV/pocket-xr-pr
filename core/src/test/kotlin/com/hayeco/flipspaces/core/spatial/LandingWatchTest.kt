package com.hayeco.flipspaces.core.spatial

import com.hayeco.flipspaces.core.spatial.LandingWatch.Step
import com.hayeco.flipspaces.core.spatial.LaunchDisplay.PhoneTask
import org.junit.Assert.assertEquals
import org.junit.Test

/** A folded Galaxy Z Flip 6 on One UI 9 opens a window's app on the cover screen (task 1200 in the tester's log). */
class LandingWatchTest {
    private val twitch = "tv.twitch.android.app"
    private val pad = PhoneTask(10, "com.hayeco.flipspaces", visible = true)
    private fun app(id: Int = 1200, visible: Boolean? = true) = PhoneTask(id, twitch, visible = visible)
    private fun watch(newInstance: Boolean = true, before: List<PhoneTask> = listOf(pad)) = LandingWatch(twitch, newInstance, before, 0)

    @Test fun anAppOnTheCoverIsMovedOnceAndThenSeenToStay() {
        val w = watch()
        assertEquals(Step.Wait, w.check(emptyList(), listOf(pad), 100))
        assertEquals(Step.Move(1200), w.check(emptyList(), listOf(app(), pad), 200))
        val looks = (3..7).map { w.check(listOf(app()), listOf(pad), it * 100L) }
        assertEquals(List(4) { Step.Wait } + Step.Done, looks)
        assertEquals(1, w.moves)
    }

    @Test fun anAppInItsWindowIsNeverMoved() {
        val w = watch()
        repeat(LandingWatch.STEADY - 1) { assertEquals(Step.Wait, w.check(listOf(app()), listOf(pad), 100)) }
        assertEquals(Step.Done, w.check(listOf(app()), listOf(pad), 600))
        assertEquals(0, w.moves)
    }

    @Test fun theUsersOwnCopyOnThePhoneIsLeftAlone() {
        assertEquals(Step.Wait, watch(before = listOf(app(7))).check(emptyList(), listOf(app(7)), 100))
        // With new instances the start makes a task of its own, so an old one coming to the front is the user's doing.
        assertEquals(Step.Wait, watch(before = listOf(app(7, visible = false))).check(emptyList(), listOf(app(7)), 100))
        assertEquals(Step.Wait, watch(newInstance = false, before = listOf(app(7))).check(emptyList(), listOf(app(7)), 100))
    }

    @Test fun anOldTaskTheStartBroughtForwardIsMoved() {
        val w = watch(newInstance = false, before = listOf(app(7, visible = false), pad))
        assertEquals(Step.Move(7), w.check(emptyList(), listOf(app(7), pad), 100))
    }

    @Test fun anotherAppsTaskIsNeverMoved() {
        val picker = PhoneTask(1300, "com.android.settings", owner = twitch, visible = true)
        assertEquals(Step.Wait, watch().check(emptyList(), listOf(picker), 100))
    }

    @Test fun androidTakingItBackIsNotFoughtForever() {
        val w = watch()
        assertEquals(Step.Move(1200), w.check(emptyList(), listOf(app()), 100))
        assertEquals(Step.Move(1200), w.check(emptyList(), listOf(app()), 200))
        assertEquals(Step.Done, w.check(emptyList(), listOf(app()), 300))
    }

    @Test fun unreadableTasksWaitUntilTheWatchEnds() {
        val w = watch()
        assertEquals(Step.Wait, w.check(null, listOf(app()), 100))
        assertEquals(Step.Wait, w.check(emptyList(), null, 200))
        assertEquals(Step.Done, w.check(emptyList(), listOf(app()), LandingWatch.WATCH_MS + 1))
    }
}
