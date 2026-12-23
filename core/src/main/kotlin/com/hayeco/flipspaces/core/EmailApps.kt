package com.hayeco.flipspaces.core

/**
 * Unreleased (Mike's Galaxy Z Flip 7, Android 17: Send logs opened the share sheet, with Gmail installed): which of the
 * phone's apps an email with a file attached can go to.
 *
 * An app that opens mailto: links is an email app, but its mailto: screen takes no attachment on its own. So the email
 * goes to the same app's screen for sending a file, by name. One intent cannot ask for both: Android looks for a mailto:
 * selector with the type of the intent it sits in (application/zip), and no email app offers mailto: with a file type.
 */
object EmailApps {
    /** One screen of an app: its package and its activity. */
    data class Screen(val pkg: String, val activity: String)

    /**
     * The screens to send the file to, one for each email app, in Android's own order. [mailto]: the screens that open
     * mailto: links; [sendFile]: those that take the file. The app's own mailto: screen is used where it takes files too.
     */
    fun screens(mailto: List<Screen>, sendFile: List<Screen>): List<Screen> =
        mailto.map { it.pkg }.distinct().mapNotNull { pkg ->
            val takes = sendFile.filter { it.pkg == pkg }
            takes.firstOrNull { it in mailto } ?: takes.firstOrNull()
        }

    /**
     * The one to open without asking: the only email app, or the one the user made their default ([defaultPkg], from
     * Android; its own "which app" screen is no email app, so it is not among [screens]). Null: ask, or there is none.
     */
    fun direct(screens: List<Screen>, defaultPkg: String?): Screen? =
        screens.singleOrNull() ?: screens.firstOrNull { it.pkg == defaultPkg }
}
