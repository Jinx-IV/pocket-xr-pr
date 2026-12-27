package com.hayeco.flipspaces.core.spatial

import com.hayeco.flipspaces.core.UiText

/**
 * An app that may still draw at the density its window had when the app was started (Anton Kravchenko's video, 27 Dec 2026:
 * YouTube at 330 dpi, then Wide view's 165; the text and channel pictures beside its player measured about twice their
 * usual size while its filter buttons did not, so titles broke in the middle of words). That YouTube keeps the old density
 * is the likely reading of those numbers; it has not been reproduced on a phone.
 *
 * So nothing is restarted by itself: after a Wide view press that moves the density this far the window says how to put it
 * right ([HINT]), and its Refresh then closes the app's task first, as a swipe in Recent apps does, so that Android can end
 * its process and the app starts at the density it has now.
 */
object StaleDensity {
    /** Under this ratio a size kept from the old density is hard to tell from the app's own. */
    const val RATIO = 1.25f

    /** Whether an app started at [startedDpi] (0: not known) is now at a clearly different density, [dpi]. */
    fun stale(startedDpi: Int, dpi: Int): Boolean =
        startedDpi > 0 && dpi > 0 && maxOf(startedDpi, dpi).toFloat() / minOf(startedDpi, dpi) >= RATIO

    val HINT: String get() = UiText.get("spatial_stale_density_hint", "If text looks the wrong size, press the round arrow above this window to start the app again.")
}
