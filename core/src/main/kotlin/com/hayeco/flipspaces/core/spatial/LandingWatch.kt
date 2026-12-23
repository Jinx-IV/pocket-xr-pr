package com.hayeco.flipspaces.core.spatial

import com.hayeco.flipspaces.core.spatial.LaunchDisplay.PhoneTask

/**
 * Unreleased (a tester's folded Galaxy Z Flip 6 on One UI 9, 22 Dec 2026): `am start --display N` reported success, but
 * the app opened on the phone's cover screen and its window stayed blank. Moving its task to display N right after worked
 * every time in the tester's own logs. This follows one start: the phone's screens are read just before it ([before]) and
 * every [CHECK_MS] after it, and the app's task is moved when it turns up on the phone instead of in the window.
 *
 * What the user already had open on the phone is left alone: a task counts only if it was not there before the start, or
 * if this start brought it to the front ([newInstance] off, and it was not shown before).
 */
class LandingWatch(
    private val packageName: String,
    private val newInstance: Boolean,
    before: List<PhoneTask>,
    private val startedMs: Long,
) {
    sealed interface Step {
        /** Look again in [CHECK_MS]. */
        data object Wait : Step

        /** The app is in its window, or never turned up on the phone: nothing more to do. */
        data object Done : Step

        /** Move [taskId] onto the window's display, then look again. */
        data class Move(val taskId: Int) : Step
    }

    private val known = before.associate { it.taskId to it.visible }
    private var seenInWindow = 0

    /** How many moves were asked for. */
    var moves = 0
        private set

    /** One look: the tasks on the window's display and on the phone's screens, or null when either could not be read. */
    fun check(window: List<PhoneTask>?, phone: List<PhoneTask>?, nowMs: Long): Step {
        if (nowMs - startedMs > WATCH_MS) return Step.Done
        if (window == null || phone == null) return Step.Wait
        if (window.any { it.isOf(packageName) }) return if (++seenInWindow >= STEADY) Step.Done else Step.Wait
        seenInWindow = 0
        val stray = phone.firstOrNull { it.packageName == packageName && startedHere(it) } ?: return Step.Wait
        if (moves >= MAX_MOVES) return Step.Done
        moves++
        return Step.Move(stray.taskId)
    }

    private fun startedHere(t: PhoneTask): Boolean =
        t.taskId !in known || (!newInstance && t.visible == true && known[t.taskId] == false)

    companion object {
        const val CHECK_MS = 100L

        /** Long enough for a slow app's first start. */
        const val WATCH_MS = 5_000L

        /** Looks in a row that must find the app in its window. */
        const val STEADY = 5

        /** Android taking the app back after this many moves is left to have it. */
        const val MAX_MOVES = 2
    }
}
