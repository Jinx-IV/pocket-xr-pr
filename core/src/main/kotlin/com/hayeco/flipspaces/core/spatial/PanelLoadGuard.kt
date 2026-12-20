package com.hayeco.flipspaces.core.spatial

import java.util.Locale

/**
 * 1.7.4 (Crr66, Galaxy S20 SM-G980F with an Exynos 990 and VITURE Luma XR glasses, 1.7.3 logs of 19 Dec 2026: "Start
 * the movie and move the head. In the beginning its fluid but then framerate starts to drop and it gets shaky"): every
 * time YouTube's window sent 60 frames a second, the Space's draws began to wait for a GPU busy with other work (wait
 * p90 15 to 50 ms, its own GPU time only 6 ms), its queue filled (depth 3, pose to photons 90 ms instead of 35) and its
 * rate sank from 60 to 23 fps over about 40 s. It came back to 60 each time the video paused. [ThermalGuard] steps the
 * windows' copies down only from severe heat, and the phone was at moderate. In the same logs, with YouTube also sending
 * 60 frames a second but the window held to 30 copies by critical heat (1.7.0, 21:05), the Space stayed at 60 fps.
 *
 * So the Space now steps its windows' copies down by its own misses as well as by heat. [LINES] timing lines in a row
 * (5 s each) with over [MISS_LIMIT] of the frames missed, the draws waiting over [WAIT_LIMIT_MS] (p90) for other GPU
 * work, and a window whose app sends over [FAST_APP_FPS] frames a second: every window is copied at most [CAP_FPS] times
 * a second. After [holdLines] lines held, it lifts once [LINES] lines in a row miss under [CLEAR_LIMIT]. If the misses
 * come back within [RELAPSE_LINES] lines of a lift, the next hold is twice as long (at most [MAX_HOLD_LINES]).
 *
 * Why the GPU is busy is not proven: the logs show the Space waits, not what it waits behind (the panel's own
 * composition by SurfaceFlinger is the likely one). The cap is the step that was seen to work.
 */
class PanelLoadGuard {
    /** The copy cap now, or null for none. */
    var capFps: Int? = null
        private set

    var holdLines = HOLD_LINES
        private set

    private var bad = 0
    private var clear = 0
    private var held = 0
    private var sinceLift = Int.MAX_VALUE

    /**
     * One timing line: [missShare] of the last frames missed, [gpuWaitP90Ms] the draws' wait for other GPU work
     * ([SpaceGpuGuard.waitP90Ms]), [fastestAppFps] the most frames a second any visible window's app sent since the last
     * line. Returns a line for the log when the cap changes, else null.
     */
    fun line(missShare: Double, gpuWaitP90Ms: Double, fastestAppFps: Double): String? {
        if (sinceLift < Int.MAX_VALUE) sinceLift++
        if (capFps == null) {
            bad = if (missShare > MISS_LIMIT && gpuWaitP90Ms > WAIT_LIMIT_MS && fastestAppFps > FAST_APP_FPS) bad + 1 else 0
            if (bad < LINES) return null
            bad = 0
            clear = 0
            held = 0
            val relapse = sinceLift <= RELAPSE_LINES
            if (relapse) holdLines = minOf(holdLines * 2, MAX_HOLD_LINES)
            capFps = CAP_FPS
            return String.format(
                Locale.ROOT,
                "windows held to %d fps: the Space missed %.1f %% of its frames waiting %.1f ms (p90) for a GPU busy with other work, %d lines in a row, with a window's app sending %.0f frames a second%s; held for at least %d s",
                CAP_FPS, missShare * 100, gpuWaitP90Ms, LINES, fastestAppFps,
                if (relapse) " (again within ${RELAPSE_LINES * LINE_SECONDS} s of the last lift, so held twice as long)" else "",
                holdLines * LINE_SECONDS,
            )
        }
        held++
        clear = if (missShare < CLEAR_LIMIT) clear + 1 else 0
        if (held < holdLines || clear < LINES) return null
        capFps = null
        clear = 0
        sinceLift = 0
        return String.format(
            Locale.ROOT,
            "windows back to their full rate: the Space missed %.1f %% of its frames, under %.0f %% for %d lines, after %d s held",
            missShare * 100, CLEAR_LIMIT * 100, LINES, held * LINE_SECONDS,
        )
    }

    /** The copy cap with this guard taken in. */
    fun capFps(fps: Int): Int = capFps?.let { minOf(fps, it) } ?: fps

    companion object {
        const val CAP_FPS = 30
        const val LINES = 2
        const val LINE_SECONDS = 5
        const val MISS_LIMIT = 0.5
        const val WAIT_LIMIT_MS = 8.0
        const val FAST_APP_FPS = 40.0
        const val CLEAR_LIMIT = 0.15
        const val HOLD_LINES = 6
        const val MAX_HOLD_LINES = 60
        const val RELAPSE_LINES = 12
    }
}
