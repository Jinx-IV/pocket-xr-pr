package com.hayeco.flipspaces.core.spatial

import org.junit.Assert.assertEquals
import org.junit.Test

/** Unreleased (Mike, 20 Dec 2026): a Luma Ultra starts in Space locked unless the user chose a mode. */
class FollowDefaultTest {
    @Test
    fun lumaUltraWithNoChoiceStartsSpaceLocked() {
        assertEquals(FollowMode.SPACE_LOCKED, FollowDefault.of(null, 0x1104))
        assertEquals(FollowMode.SPACE_LOCKED, FollowDefault.of(null, 0x1101))
    }

    @Test
    fun aChoiceTheUserMadeIsKept() {
        assertEquals(FollowMode.BODY_ANCHOR, FollowDefault.of("BODY_ANCHOR", 0x1104))
        assertEquals(FollowMode.SMOOTH_FOLLOW, FollowDefault.of("SMOOTH_FOLLOW", 0x1104))
    }

    @Test
    fun otherGlassesStillStartInBodyAnchor() {
        assertEquals(FollowMode.BODY_ANCHOR, FollowDefault.of(null, 0x1301))
        assertEquals(FollowMode.BODY_ANCHOR, FollowDefault.of(null, null))
    }

    @Test
    fun anUnknownStoredNameFallsBackToTheDefault() {
        assertEquals(FollowMode.SPACE_LOCKED, FollowDefault.of("GONE", 0x1104))
    }
}
