package com.hayeco.flipspaces.core.spatial

/**
 * Unreleased (a vivo V2562 with XREAL One Pro+, 1.9.0, 24 Dec 2026: "the phone locks during use", with a clock over the
 * Space): nothing in the logs said whether the phone was locked, or why. While the Space is up, each change of the
 * phone's lock and of either display's power becomes one log line, and the changes worth explaining ask Android for its
 * own reason ([REASON_COMMAND]). It only watches: nothing is locked, unlocked or kept awake here.
 *
 * Android draws a lock screen clock of its own on every other display while the phone is locked, above any app's window
 * (AOSP's KeyguardDisplayManager), so on glasses a phone only mirrors to a lock can put a clock over the Space.
 */
class PhoneLockWatch {
    /** [phoneDisplay] and [glassesDisplay]: android.view.Display's state, or [NO_DISPLAY] when it is gone. */
    data class Sample(val locked: Boolean, val awake: Boolean, val phoneDisplay: Int, val glassesDisplay: Int)

    /** [line]: what changed. [askWhy]: Android's own reason is worth reading now. [justLocked]: it was seen unlocked before. */
    data class Change(val line: String, val askWhy: Boolean, val justLocked: Boolean = false)

    private var last: Sample? = null
    private var sinceMs = 0L

    /** The change since the last sample, or null. The first sample is always said, so a log shows the watch ran. */
    fun sample(now: Sample, nowMs: Long): Change? {
        val was = last
        if (was == now) return null
        val heldMs = nowMs - sinceMs
        last = now
        sinceMs = nowMs
        val state = "phone ${if (now.locked) "locked" else "not locked"}, ${if (now.awake) "awake" else "asleep"}, " +
            "its screen ${stateName(now.phoneDisplay)}, the glasses' display ${stateName(now.glassesDisplay)}"
        if (was == null) return Change("lock watch: $state", askWhy = now.locked || !now.awake)
        val worse = (now.locked && !was.locked) || (!now.awake && was.awake) ||
            (now.phoneDisplay != STATE_ON && was.phoneDisplay == STATE_ON) ||
            (now.glassesDisplay != STATE_ON && now.glassesDisplay != NO_DISPLAY && was.glassesDisplay == STATE_ON)
        return Change("lock watch: $state (as before for ${heldMs / 100 / 10.0} s)", askWhy = worse, justLocked = now.locked && !was.locked)
    }

    companion object {
        const val NO_DISPLAY = -1
        private const val STATE_ON = 2

        /** android.view.Display's STATE_ values in words. Doze is what an always-on clock uses. */
        fun stateName(state: Int): String = when (state) {
            NO_DISPLAY -> "gone"
            1 -> "off"
            STATE_ON -> "on"
            3 -> "in doze (always-on)"
            4 -> "in doze, suspended (always-on)"
            5 -> "on for VR"
            6 -> "on, suspended"
            else -> "in state $state"
        }

        /**
         * Read by the shell: why Android last slept and woke, the screen timeout, what keeps the screen on, and which
         * displays have a lock screen window. Only these lines are kept, so nothing else of the dump reaches the log.
         */
        val REASON_COMMAND: List<String> = listOf(
            "sh", "-c",
            "dumpsys power | grep -E 'mWakefulness=|mLast(Global)?(Sleep|Wake)(Time|Reason)=|mScreenOffTimeoutSetting=|SCREEN_(BRIGHT|DIM)_WAKE_LOCK'; " +
                "dumpsys window windows | grep -B6 'ty=KEYGUARD_DIALOG' | grep -o 'mDisplayId=[0-9]*' | sed 's/^/lock screen window on /'",
        )

        /** [output] of [REASON_COMMAND] as one line of at most [max] characters. */
        fun reasonLine(output: String, max: Int = 900): String {
            val lines = output.lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            return if (lines.isEmpty()) "nothing read" else lines.joinToString("; ").take(max)
        }
    }
}
