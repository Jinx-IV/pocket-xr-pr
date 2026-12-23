package com.hayeco.flipspaces.core.spatial

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unreleased (John Davis: a virtual keyboard for hands and the cursor, resizable): the spatial keyboard's model. */
class SpaceKeyboardTest {
    private fun keyboard(typeable: Boolean = true) = SpaceKeyboard().apply {
        open(KeyboardPlace(10f, -15f, 1.3f), 0L)
        this.typeable = { typeable }
    }

    private fun SpaceKeyboard.ray(x: Float, y: Float): Ray {
        val p = panel()
        return Ray(Vec3.ZERO, PanelCurve.point(p, x / KeyboardLayout.WIDTH_PX - 0.5f, 0.5f - y / KeyboardLayout.HEIGHT_PX).normalized())
    }

    private fun SpaceKeyboard.ray(item: KeyboardItem, dx: Float = 0f): Ray = layout.zone(item).let { z ->
        if (item == KeyboardItem.Resize) ray(KeyboardLayout.WIDTH_PX, KeyboardLayout.HEIGHT_PX)
        else if (item == KeyboardItem.Move) ray(KeyboardLayout.WIDTH_PX / 2f, KeyboardLayout.HEADER_H / 2f)
        else ray(z.cx + dx, z.cy)
    }

    private fun SpaceKeyboard.item(c: Char) = layout.keys.first { ((it.item as KeyboardItem.Key).key as? SpaceKey.Type)?.lower == c }.item
    private fun key(k: SpaceKey) = KeyboardItem.Key(k)
    private fun mod(m: KeyMod) = key(SpaceKey.Mod(m))

    private fun SpaceKeyboard.tap(item: KeyboardItem, source: Int = 0): List<KeyboardAction> {
        val r = ray(item)
        return down(source, r, 0L).filter { it != KeyboardAction.Tick } + up(source, false)
    }

    private fun SpaceKeyboard.type(s: String): String = s.map { c -> (tap(item(c)).single() as KeyboardAction.Type).text }.joinToString("")

    @Test
    fun everyRowIsFifteenKeysWideInEveryArrangement() {
        for (a in KeyArrangement.entries) {
            val l = KeyboardLayout.of(a)
            for ((_, row) in l.keys.groupBy { it.top }) {
                assertEquals(KeyboardLayout.PAD, row.first().left, 0.01f)
                assertEquals("$a", KeyboardLayout.WIDTH_PX - KeyboardLayout.PAD, row.last().right, 0.01f)
                row.zipWithNext { x, y -> assertEquals(x.right, y.left, 0.01f) }
            }
            val typed = l.keys.mapNotNull { ((it.item as KeyboardItem.Key).key as? SpaceKey.Type) }.flatMap { listOf(it.lower, it.upper) }
            // Every printable character of a PC's keyboard, once.
            assertEquals("$a", ('!'..'~').toSet(), typed.toSet())
            assertEquals("$a", typed.size, typed.toSet().size)
        }
    }

    @Test
    fun aPressAnywhereOnTheRowsTypes() {
        val l = KeyboardLayout.of(KeyArrangement.QWERTY)
        var y = KeyboardLayout.HEADER_H + 1f
        while (y < KeyboardLayout.HEIGHT_PX - KeyboardLayout.BOTTOM_PAD) {
            var x = 1f
            while (x < KeyboardLayout.WIDTH_PX - KeyboardLayout.PAD) {
                assertTrue("$x, $y", l.at(x, y)?.item is KeyboardItem.Key)
                x += 7f
            }
            y += 7f
        }
        assertEquals("the corner is the handle, inside and out", KeyboardItem.Resize, l.at(KeyboardLayout.WIDTH_PX + 20f, KeyboardLayout.HEIGHT_PX + 20f)?.item)
        assertNull(l.at(-5f, 200f))
    }

    @Test
    fun itTypesOnThePressWithShiftForOneKeyAndCapsForLettersOnly() {
        val k = keyboard()
        assertEquals("hello1;", k.type("hello1;"))
        assertTrue(k.tap(mod(KeyMod.SHIFT)).isEmpty())
        assertEquals("Hi", k.type("hi"))
        k.tap(mod(KeyMod.SHIFT))
        assertEquals("!1", k.type("11"))
        k.tap(key(SpaceKey.CapsLock))
        assertEquals("AB1", k.type("ab1"))
        k.tap(mod(KeyMod.SHIFT))
        assertEquals("Shift turns Caps Lock round", "a", k.type("a"))
        // Shift tapped twice is let go.
        k.tap(key(SpaceKey.CapsLock))
        k.tap(mod(KeyMod.SHIFT)); k.tap(key(SpaceKey.Mod(KeyMod.SHIFT, right = true)))
        assertEquals("x", k.type("x"))
    }

    @Test
    fun shortcutsGoAsKeysWithTheirModifiers() {
        val k = keyboard()
        k.tap(mod(KeyMod.CTRL)); k.tap(mod(KeyMod.SHIFT))
        val t = (k.item('t') as KeyboardItem.Key).key
        assertEquals(listOf(KeyboardAction.Press(t, setOf(KeyMod.CTRL, KeyMod.SHIFT))), k.tap(k.item('t')))
        assertTrue("spent", k.mods.isEmpty())
        k.tap(mod(KeyMod.SHIFT))
        assertEquals(listOf(KeyboardAction.Press(SpaceKey.Plain.LEFT, setOf(KeyMod.SHIFT))), k.tap(key(SpaceKey.Plain.LEFT)))
        k.tap(mod(KeyMod.WIN))
        assertEquals(listOf(KeyboardAction.WinAlone), k.tap(mod(KeyMod.WIN)))
        assertTrue(k.mods.isEmpty())
    }

    @Test
    fun oneHandHoldsShiftWhileTheOtherTypes() {
        val k = keyboard()
        k.down(1, k.ray(mod(KeyMod.SHIFT)), 0L)
        assertEquals(listOf(KeyboardAction.Type('A'), KeyboardAction.Type('B')), k.tap(k.item('a'), 2) + k.tap(k.item('b'), 2))
        k.up(1, false)
        assertEquals(listOf(KeyboardAction.Type('c')), k.tap(k.item('c'), 2))
    }

    @Test
    fun backspaceRepeatsWhileHeldAndALetterDoesNot() {
        val k = keyboard(typeable = false)
        val back = KeyboardAction.Press(SpaceKey.Plain.BACKSPACE, emptySet())
        assertEquals(listOf(KeyboardAction.Tick, back), k.down(0, k.ray(key(SpaceKey.Plain.BACKSPACE)), 1_000L))
        var n = 0
        for (t in 1_000L..2_000L step 10L) n += k.frame(t, null).count { it == back }
        assertTrue("$n", n in 8..11)
        k.up(0, false)
        assertTrue(k.frame(3_000L, null).isEmpty())
        k.down(0, k.ray(k.item('k')), 4_000L)
        assertTrue((4_000L..6_000L step 10L).all { k.frame(it, null).isEmpty() })
    }

    @Test
    fun aHeldLetterOffersItsAccents() {
        val k = keyboard()
        val e = k.item('e')
        assertEquals(KeyboardAction.Type('e'), k.down(2, k.ray(e), 0L).last())
        k.frame(100L, null)
        assertNull(k.accents)
        k.frame(500L, null)
        val strip = k.accents!!
        assertEquals(listOf('è', 'é', 'ê', 'ë'), strip.chars)
        assertNull("still on the key: the plain letter stays", strip.picked)
        k.move(2, k.ray(strip.left + 1.5f * KeyboardLayout.ACCENT_W, (strip.top + strip.bottom) / 2f))
        assertEquals(1, k.accents!!.picked)
        assertEquals(listOf(KeyboardAction.Tick, KeyboardAction.Replace('é')), k.up(2, false))
        assertNull(k.accents)
        // Let go on the key itself: nothing more.
        k.down(2, k.ray(e), 1_000L)
        k.frame(1_500L, null)
        assertNotNull(k.accents)
        assertTrue(k.up(2, false).isEmpty())
        // Capitals, and none that has no single capital (ß).
        k.tap(mod(KeyMod.SHIFT))
        k.down(2, k.ray(k.item('u')), 2_000L)
        k.frame(2_500L, null)
        assertEquals(listOf('Ù', 'Ú', 'Û', 'Ü'), k.accents!!.chars)
        assertTrue(KeyAccents.of(SpaceKey.Type('s', 'S'), true) { true }.isEmpty())
        assertTrue("the strip stays on the card", strip.left >= 0f && AccentStrip(0, k.layout.zone(k.item('a')), "àáâäãå".toList(), null).left >= KeyboardLayout.PAD)
    }

    @Test
    fun aTremblingHandStaysOnItsKey() {
        val k = keyboard()
        val g = k.layout.zone(k.item('g'))
        k.hover(listOf(2 to k.ray(g.cx, g.cy)))
        val justOver = k.ray(g.right + 0.08f * KeyboardLayout.UNIT, g.cy)
        k.hover(listOf(2 to justOver))
        assertEquals(g, k.hovered.single())
        assertEquals("what is lit is what is typed", KeyboardAction.Type('g'), k.down(2, justOver, 0L).last())
        k.up(2, false)
        k.hover(listOf(2 to k.ray(g.right + 0.3f * KeyboardLayout.UNIT, g.cy)))
        assertEquals(k.item('h'), k.hovered.single().item)
    }

    @Test
    fun draggedItStaysAndUnpinnedItGoesBackToItsWindow() {
        val k = keyboard()
        k.down(0, k.ray(KeyboardItem.Move), 0L)
        val start = k.place
        val from = Angles.of(k.ray(KeyboardItem.Move).dir)
        fun to(dYaw: Float, dPitch: Float) = Ray(Vec3.ZERO, Vec3.direction(from.yawDeg + dYaw, from.pitchDeg + dPitch))
        assertTrue("a tremble is not a move", k.move(0, to(0.2f, 0.1f)).isEmpty())
        assertEquals(start, k.place)
        assertEquals(listOf(KeyboardAction.Pinned(true)), k.move(0, to(8f, 5f)))
        assertEquals(start.yawDeg + 8f, k.place.yawDeg, 0.1f)
        assertEquals(start.pitchDeg + 5f, k.place.pitchDeg, 0.1f)
        k.up(0, false)
        val dock = KeyboardPlace(-30f, -20f, 1f)
        for (t in 0L..2_000L step 16L) k.frame(t, dock)
        assertEquals("pinned", start.yawDeg + 8f, k.place.yawDeg, 0.1f)
        assertEquals(listOf(KeyboardAction.Pinned(false)), k.tap(KeyboardItem.Pin))
        for (t in 2_000L..4_000L step 16L) k.frame(t, dock)
        assertEquals(dock, k.place)
    }

    @Test
    fun theCornerSizesItWithinItsLimits() {
        val k = keyboard()
        val h = k.heightDeg / k.widthDeg
        k.down(0, k.ray(KeyboardItem.Resize), 0L)
        val from = Angles.of(k.ray(KeyboardItem.Resize).dir)
        fun to(d: Float) = Ray(Vec3.ZERO, Vec3.direction(from.yawDeg + d, from.pitchDeg))
        k.move(0, to(3f))
        assertEquals(SpaceKeyboard.DEFAULT_WIDTH_DEG + 6f, k.widthDeg, 0.2f)
        assertEquals("the same shape", h, k.heightDeg / k.widthDeg, 1e-4f)
        k.move(0, to(40f))
        assertEquals(SpaceKeyboard.MAX_WIDTH_DEG, k.widthDeg, 0f)
        k.move(0, to(-17f))
        assertEquals(SpaceKeyboard.MIN_WIDTH_DEG, k.widthDeg, 0f)
        assertEquals(listOf(KeyboardAction.Resized(SpaceKeyboard.MIN_WIDTH_DEG)), k.up(0, false))
        assertFalse("resizing does not pin it", k.pinned)
    }

    @Test
    fun itDocksUnderItsWindowAndInsideAViewThatStandsStill() {
        val w = SpaceKeyboard.DEFAULT_WIDTH_DEG
        val h = SpaceKeyboard.heightDeg(w)
        val window = SpacePanel(1, "Chat", "chat", "a", 25f, 5f)
        val at = KeyboardDock.place(window, 0f, 0f, w, h, null)
        assertEquals(25f, at.yawDeg, 0f)
        assertTrue("clear of the window", at.pitchDeg + h / 2f < window.pitchDeg - window.heightDeg / 2f)
        assertTrue("in front of it", at.distanceM < window.distanceM)
        val tall = KeyboardDock.place(window.copy(heightDeg = 60f), 0f, 0f, w, h, null)
        assertEquals(5f - KeyboardDock.MAX_DROP_DEG, tall.pitchDeg, 1e-3f)
        val view = KeyboardDock.View(0f, 0f, 45f, 26f)
        val fixed = KeyboardDock.place(window, 0f, 0f, w, h, view)
        assertTrue(fixed.yawDeg + w / 2f <= 22.5f && fixed.pitchDeg - h / 2f >= -13f)
        assertEquals(KeyboardDock.ALONE_M, KeyboardDock.place(null, 3f, 0f, w, h, null).distanceM, 0f)
    }

    @Test
    fun itTakesOnlyPressesOnItself() {
        val k = keyboard()
        assertTrue(k.covers(k.ray(800f, 300f)))
        assertFalse(k.covers(k.ray(800f, -40f)))
        assertEquals(listOf(KeyboardAction.Closed), k.tap(KeyboardItem.Close))
        assertFalse(k.isOpen)
        assertFalse(k.covers(k.ray(800f, 300f)))
    }

    @Test
    fun theLettersStartWhereTheLanguageHasThem() {
        assertEquals(KeyArrangement.AZERTY, KeyArrangement.forLocale("fr", "FR"))
        assertEquals(KeyArrangement.QWERTY, KeyArrangement.forLocale("fr", "CA"))
        assertEquals(KeyArrangement.QWERTZ, KeyArrangement.forLocale("de", "AT"))
        assertEquals(KeyArrangement.QWERTY, KeyArrangement.forLocale("es", "ES"))
        val k = keyboard()
        assertEquals(listOf(KeyboardAction.Arranged(KeyArrangement.QWERTZ)), k.tap(key(SpaceKey.Arrangement)))
        assertEquals("zy", k.type("zy"))
    }

    // Unreleased (Mike, 23 Dec 2026: "i cant move the keyboard close or further to me").

    @Test
    fun theButtonsByTheBarBringItNearerAndTakeItAwayOnAndOnWhileHeld() {
        val k = keyboard()
        val out = k.tap(KeyboardItem.Closer)
        val near = k.place.distanceM
        assertEquals(1.3f / SpaceKeyboard.STEP, near, 0.001f)
        assertEquals(near, out.filterIsInstance<KeyboardAction.Distanced>().single().distanceM, 0.001f)
        assertFalse("its distance is not a pin", k.pinned)
        k.down(0, k.ray(KeyboardItem.Further), 1_000L)
        val first = k.place.distanceM
        for (t in 1_000L..2_500L step 16L) k.frame(t, null)
        assertTrue("$first to ${k.place.distanceM}", k.place.distanceM > first * 1.5f)
        k.up(0, false)
        val at = k.place.distanceM
        for (t in 2_500L..3_000L step 16L) k.frame(t, null)
        assertEquals(at, k.place.distanceM, 0.001f)
    }

    @Test
    fun itKeepsItsSizeInTheRoomAndStaysWithinReachAndView() {
        val k = keyboard()
        val width = k.panel().widthM
        k.step(true, 4f)
        assertEquals(width, k.panel().widthM, 0.02f)
        k.settle()
        repeat(60) { k.step(false, 4f) }
        assertEquals(KeyboardDock.HAND_NEAREST_M, k.place.distanceM, 0.01f)
        assertTrue("${k.widthDeg}", k.widthDeg <= SpaceKeyboard.NEAR_WIDTH_DEG)
        repeat(120) { k.step(true, 4f) }
        assertTrue("${k.place.distanceM}", k.place.distanceM <= KeyboardDock.HAND_FARTHEST_M + 0.01f && k.place.distanceM > 3f)
        assertTrue(k.widthDeg >= SpaceKeyboard.MIN_WIDTH_DEG)
    }

    @Test
    fun theChosenDistanceGoesWithItsWindowAndIsKept() {
        val k = keyboard()
        val window = SpacePanel(1, "Chrome", "com.android.chrome", "Main", yawDeg = 0f, pitchDeg = 0f, distanceM = 2f)
        fun dock(w: SpacePanel) = KeyboardDock.place(w, 0f, 0f, k.widthDeg, k.heightDeg, null, k.nearness)
        k.open(dock(window), 0L)
        k.step(false, 4f)
        val near = k.place.distanceM
        assertTrue(near < 1.7f)
        // It stays: its own place is that far away now.
        for (t in 16L..2_000L step 16L) k.frame(t, dock(window))
        assertEquals(near, k.place.distanceM, 0.02f)
        val kept = k.settle().filterIsInstance<KeyboardAction.Distanced>().single().nearness
        k.close()
        k.nearness = kept
        k.open(dock(window), 5_000L)
        assertEquals(near, k.place.distanceM, 0.02f)
        assertTrue("nothing new to keep", k.settle().isEmpty())
    }

    @Test
    fun overTheLauncherItIsNeverBehindIt() {
        val k = SpaceKeyboard().apply {
            nearness = 3f
            open(KeyboardPlace(0f, -10f, 1f), 0L, forLauncher = true)
        }
        k.step(true, 4f)
        assertEquals(1f, k.place.distanceM, 0.001f)
        k.step(false, 4f)
        assertTrue("${k.place.distanceM}", k.place.distanceM < 0.99f)
    }
}
