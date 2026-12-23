package com.hayeco.flipspaces.core.spatial

/**
 * Unreleased (Mike, 23 Dec 2026, the spatial keyboard: "it will come back next time the user goes into an input field"):
 * whether an app in a window asked for a keyboard, read from Android's own record of who did (`dumpsys input_method`).
 *
 * Three of its lists tell, each with the display and the time: every request to show a keyboard ("mImeTrackerService#History",
 * with the display since Android 16 or so), the ones acted on ("mSoftInputShowHideHistory"), and every field given to the
 * keyboard ("mStartInputHistory"). A field that only has the focus is not enough: it keeps it after the keyboard was closed,
 * and a tap beside it must not bring the keyboard back. Text and hints are never read.
 */
object TextFieldProbe {
    enum class Answer {
        WANTED, NOT_WANTED,

        /** None of the lists is there: this Android can't tell. */
        UNREADABLE;

        companion object {
            /** What the service replied, or null for an error's words: it may answer the next time. */
            fun of(reply: String): Answer? = entries.firstOrNull { it.name == reply }
        }
    }

    /** Whether an app on [displayId] asked since [sinceUptimeMs]; [sinceElapsedMs] is the same moment on the clock that counts sleep. */
    fun read(dump: String, displayId: Int, sinceUptimeMs: Long, sinceElapsedMs: Long): Answer {
        var list = List.NONE
        var readable = false
        var entry = Entry()
        var wanted = false
        fun done() {
            if (entry.wants(list, displayId, if (list == List.REQUESTS) sinceElapsedMs else sinceUptimeMs)) wanted = true
            entry = Entry()
        }
        for (raw in dump.lineSequence()) {
            val line = raw.trim()
            val heading = when {
                line.startsWith("mImeTrackerService#History") -> List.REQUESTS
                line == "mSoftInputShowHideHistory:" -> List.SHOWN
                line == "mStartInputHistory:" -> List.STARTED
                line.startsWith("UserId=") || line.startsWith("Input method client state") -> List.NONE
                else -> null
            }
            if (heading != null) {
                done()
                list = heading
                if (heading == List.SHOWN || heading == List.STARTED) readable = true
                continue
            }
            if (list == List.NONE) continue
            if (ENTRY.containsMatchIn(line)) {
                done()
                entry.show = list != List.REQUESTS || " TYPE_SHOW " in line
                continue
            }
            // The first of each only: what follows on the line can be an app's own words.
            if (entry.timeMs == null) entry.timeMs = TIME.find(line)?.groupValues?.get(1)?.toLongOrNull()
            if (entry.reason == null) entry.reason = REASON.find(line)?.groupValues?.get(1)
            if (entry.displayId == null) {
                entry.displayId = DISPLAY[list]?.find(line)?.groupValues?.get(1)?.toIntOrNull()
                if (entry.displayId != null) readable = true
            }
            if (list == List.STARTED && entry.inputType == null) entry.inputType = TYPE.find(line)?.groupValues?.get(1)
        }
        done()
        return if (wanted) Answer.WANTED else if (readable) Answer.NOT_WANTED else Answer.UNREADABLE
    }

    private enum class List { NONE, REQUESTS, SHOWN, STARTED }

    private class Entry {
        var show = false
        var timeMs: Long? = null
        var reason: String? = null
        var displayId: Int? = null
        var inputType: String? = null

        fun wants(list: List, display: Int, sinceMs: Long): Boolean {
            val why = reason ?: return false
            if (!show || displayId != display || (timeMs ?: return false) < sinceMs) return false
            return when (list) {
                List.NONE -> false
                // An app's own request, or a screen that opens with its keyboard up; not Android moving one about.
                List.REQUESTS, List.SHOWN -> why.startsWith("SHOW_SOFT_INPUT") || why.startsWith("SHOW_STATE_") || why.startsWith("SHOW_AUTO_EDITOR")
                // Another field, not the same one again because its window or its display has the focus back.
                List.STARTED -> why in FIELD_REASONS && inputType.let { it != null && it.trimStart('0').isNotEmpty() }
            }
        }
    }

    private val ENTRY = Regex("^(StartInput #|SoftInputShowHide\\S* #|#)\\d+")
    private val TIME = Regex("\\(timestamp=(\\d+)\\)")
    private val REASON = Regex("\\breason=([A-Z_]+)")
    private val TYPE = Regex("^inputType=0x([0-9a-f]+)")
    private val DISPLAY = mapOf(
        List.REQUESTS to Regex("\\bdisplayId=(-?\\d+)"),
        List.SHOWN to Regex("\\bmSelfReportedDisplayId=(-?\\d+)"),
        List.STARTED to Regex("\\btargetDisplayId=(-?\\d+)"),
    )
    private val FIELD_REASONS = setOf("VIEW_CHANGED", "CHECK_FOCUS", "APP_CALLED_RESTART_INPUT_API")
}
