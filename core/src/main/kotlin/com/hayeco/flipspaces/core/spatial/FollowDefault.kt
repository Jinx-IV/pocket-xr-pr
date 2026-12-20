package com.hayeco.flipspaces.core.spatial

/**
 * Unreleased (Mike, 20 Dec 2026: "Luma only, 6DoF on"): the Space's follow mode when the user has not chosen one.
 *
 * A VITURE Luma Ultra through the Glasses Bridge gives a 6DoF position, so it starts in Space locked: lean in and step
 * aside and the windows stay put. Until its 6DoF source is live, Space locked draws as Body Anchor ([FollowMode.inUse]),
 * so a Luma Ultra without the bridge still gets the plain Space. Every other glasses start in Body Anchor as before. A
 * mode the user picked is always kept.
 */
object FollowDefault {
    /** The Luma Ultra's USB product ids on VITURE's vendor id (VITURE's SDK page). */
    val LUMA_ULTRA: Set<Int> = setOf(0x1101, 0x1104)

    /** The mode for a [stored] choice (a [FollowMode] name, or null with none) and the last [vitureProduct] seen. */
    fun of(stored: String?, vitureProduct: Int?): FollowMode =
        FollowMode.entries.firstOrNull { it.name == stored }
            ?: if (vitureProduct in LUMA_ULTRA) FollowMode.SPACE_LOCKED else FollowMode.BODY_ANCHOR
}
