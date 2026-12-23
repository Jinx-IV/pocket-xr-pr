package com.hayeco.flipspaces.core.spatial

/**
 * Unreleased (an Oppo Find N5 on ColorOS with XREAL glasses): some phones only ever mirror their screen to the glasses.
 * The glasses' display is there, but no task may open on it, so Android refuses the Space ("Permission Denial ...
 * launchDisplayId"), and the phone offers no setting for an extended screen. A Presentation is still allowed there.
 *
 * Presentation mode: the Space's activity opens on the phone's own screen, with a see-through trackpad over it in the
 * same task. It draws the Space into a Presentation on the glasses. The glasses show the Space and the phone shows the
 * trackpad. The Space keeps running while another app is in front on the phone too ([runs]).
 */
object PresentedSpace {
    /** No display: the Space is not presented. */
    const val NONE = -1

    /**
     * Whether the Space is presented on a display instead of opened on it. [mirror] is the hosting assessment's mirror
     * mode, [refused] an open there that Android just refused for the display (FailureKind.DISPLAY_DENIED),
     * [flags] the display's flags. The display has to take a Presentation ([DisplayFlags.takesPresentation]), or
     * Android refuses that too.
     */
    fun wanted(mirror: Boolean, refused: Boolean, flags: Int): Boolean = (mirror || refused) && DisplayFlags.takesPresentation(flags)

    /** The display the Space draws on: [presentedOn] in Presentation mode, otherwise its activity's own display. */
    fun drawnOn(activityDisplay: Int?, presentedOn: Int): Int? = if (presentedOn >= 0) presentedOn else activityDisplay

    /**
     * The display whose tasks the Space holds, lowers and closes on the glasses (its task hold, DeX windows, the
     * root task left on close). None in Presentation mode: the Space's task is on the phone, and moving it would take
     * the phone's screen with it.
     */
    fun taskDisplay(openedOn: Int, presentedOn: Int): Int = if (presentedOn >= 0) NONE else openedOn

    /** What an app that would leave its window for the glasses' own display does instead ([fullScreen]). */
    enum class FullScreen {
        /** It opens on the glasses' own display. */
        ON_GLASSES,

        /** Its window stays and fills the view (Immersive). */
        FILL_VIEW,

        /** It stays, or opens, in a window. */
        KEEP_WINDOW,
    }

    /**
     * Unreleased (a vivo V2562 with XREAL One Pro+, 1.8.0 logs, 23 Dec 2026: Full screen closed YouTube's window and
     * nothing took its place). In Presentation mode Android opens no app on the glasses' display, not even from the
     * shell, so an app sent there is lost. Its own Full screen button ([asked]) fills the view with the window instead;
     * an app that goes there only because it protects its video keeps its window.
     */
    fun fullScreen(presented: Boolean, asked: Boolean): FullScreen = when {
        !presented -> FullScreen.ON_GLASSES
        asked -> FullScreen.FILL_VIEW
        else -> FullScreen.KEEP_WINDOW
    }

    /**
     * What Open the Space answers while [banner] says why only the flat home can open. On a display the Space would be
     * presented on ([presents]) Android refuses the flat home as well, so the banner's reason is the answer, not Android's
     * "Permission Denial" (the same vivo, before its helper was running). Null: open the flat home as usual.
     */
    fun insteadOfFlatHome(presents: Boolean, banner: FlatBanner?): String? = if (presents) banner?.reason else null

    /**
     * Whether the Space draws and tracks the head now. [started]: Android shows its activity. A [presented] Space also
     * runs with another app over it on the phone (a Galaxy Z Flip 6, 22 Dec 2026: One UI opened a window's app on the
     * cover screen, over Pocket XR; the Space stopped, hid its Presentation, and the glasses went back to mirroring).
     * Not with the phone's screen off, without the glasses' display, or [closing]. Nor without a foreground service
     * ([keptAwake]): Android may freeze an app with nothing in front, and the glasses would show a stuck picture.
     */
    fun runs(started: Boolean, presented: Boolean, screenOn: Boolean, glassesThere: Boolean, keptAwake: Boolean, closing: Boolean): Boolean =
        started || (presented && screenOn && glassesThere && keptAwake && !closing)

    /**
     * The phone's screen a presented Space opens on: the one in use ([inUse]). A folded Flip's main screen, display 0, is
     * off, and an activity there is never started. Display 0 when no screen is known to be on.
     */
    fun phoneScreen(inUse: Int?): Int = inUse?.takeIf { it >= 0 } ?: SpaceUnplug.PHONE_DISPLAY

    /**
     * The shell command that starts the Space on the phone's screen [phoneDisplay] ([phoneScreen]), presented on
     * [displayId]: the plug-in check's background start through Shizuku. [extra] is the activity's int extra for the
     * glasses display.
     */
    fun shellCommand(displayId: Int, spaceComponent: String, extra: String, phoneDisplay: Int = SpaceUnplug.PHONE_DISPLAY): List<String> =
        listOf("am", "start", "--user", "current", "--display", phoneDisplay.toString(), "-f", "0x10000000", "-n", spaceComponent, "--ei", extra, displayId.toString())

    /** The FlipSpaces/Mode line for a Space presented on [displayId] from the phone, and [why]. */
    fun line(displayId: Int, why: String): String =
        "the Space opens on the phone's screen and is drawn in a Presentation on display $displayId ($why): the phone shows the trackpad"
}
