package com.hayeco.flipspaces.core.spatial

/**
 * Unreleased (a vivo V2562 on Android 17 with XREAL One Pro+, 1.9.3, 27 Dec 2026: "the phone is permanently locked"):
 * in that phone's log all 20 locks came within 0.6 s of a window's display being given a new size, with the phone awake
 * the whole time and no sleep before them. 4 displays made and started with no new size in the same seconds locked
 * nothing. Why that Android locks for it is not known.
 *
 * So on such a phone a window that changes size gets a new display of that size and its app is moved there
 * ([Way.MOVE]), in place of a new size for the display it has. Whether that phone also locks for a move could not be
 * tried, so the same watch goes on: a phone that does goes back to resizing ([Way.GAVE_UP]), as moving gains nothing.
 *
 * Every other phone keeps resizing. One not known to do this ([KNOWN_MODELS]) changes over only after [LOCKS] locks that
 * each came right after a size change with the phone awake. What was learnt is kept until Android is updated.
 *
 * Told of size changes and locks from different threads.
 */
class ResizeLockGuard(saved: String?, model: String, private val androidBuild: String) {
    enum class Way { RESIZE, MOVE, GAVE_UP }

    private var current: Way = read(saved) ?: if (KNOWN_MODELS.any { it.equals(model, ignoreCase = true) }) Way.MOVE else Way.RESIZE
    private var sentMs: Long? = null
    private var locks = 0

    val way: Way @Synchronized get() = current
    val moves: Boolean get() = way == Way.MOVE

    /** For the store. */
    val saved: String @Synchronized get() = "${current.name}$SEPARATOR$androidBuild"

    private fun read(saved: String?): Way? {
        val (name, build) = saved?.split(SEPARATOR, limit = 2)?.takeIf { it.size == 2 } ?: return null
        return if (build == androidBuild) Way.entries.firstOrNull { it.name == name } else null
    }

    /** A window's display was given a new size, or its app moved to a new display. */
    @Synchronized
    fun sent(nowMs: Long) {
        sentMs = nowMs
    }

    /** The phone was seen to lock; [awake] whether it was awake. A line for the log when it came right after a size change. */
    @Synchronized
    fun locked(nowMs: Long, awake: Boolean): String? {
        val since = nowMs - (sentMs ?: return null)
        // A lock with the phone asleep is the power button or the screen timeout.
        if (!awake || since !in 0..WITHIN_MS) return null
        // One change explains one lock.
        sentMs = null
        val what = if (current == Way.MOVE) "a window's app moved to a new display" else "a window's display changed size"
        val said = "the phone locked $since ms after $what, awake"
        if (current == Way.GAVE_UP) return "$said; both ways lock this phone"
        locks++
        if (locks < LOCKS) return "$said ($locks of $LOCKS before Pocket XR changes how it resizes windows)"
        locks = 0
        current = if (current == Way.RESIZE) Way.MOVE else Way.GAVE_UP
        return "$said, $LOCKS times now; " +
            if (current == Way.MOVE) "from here a resized window gets a new display" else "moving doesn't help, so windows are resized as before"
    }

    companion object {
        /** The one phone seen to do it. */
        val KNOWN_MODELS = setOf("V2562")

        /** The watch looks twice a second; the longest seen was 0.55 s. */
        const val WITHIN_MS = 1_200L
        const val LOCKS = 2

        /** After its display came up, a window's app is given this long to start before it can be moved, ms. */
        const val MOVE_AFTER_OPEN_MS = 1_500L

        private const val SEPARATOR = "|"

        /**
         * The root tasks to move from a window's display, bottom first so the top one ends on top. A root with no app of
         * its own ("-") is Android's.
         */
        fun toMove(topFirst: List<LaunchDisplay.PhoneTask>): List<Int> = topFirst.filter { it.packageName != "-" }.map { it.taskId }.reversed()
    }
}
