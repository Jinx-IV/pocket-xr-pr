package com.hayeco.flipspaces.core.spatial

import com.hayeco.flipspaces.core.pointer.HomeEvent
import com.hayeco.flipspaces.core.pointer.PadHaptic
import com.hayeco.flipspaces.core.pointer.PadSignal
import com.hayeco.flipspaces.core.pointer.Phase
import com.hayeco.flipspaces.core.pointer.PointerSignal
import com.hayeco.flipspaces.core.pointer.WindowAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unreleased (Mike, 23 Dec 2026): the spatial keyboard picked up, moved, pushed and dropped from the trackpad, as a window is. */
class KeyboardCarryTest {
    private val layout = SpaceLayout(listOf(SpacePanel(1, "Chrome", "com.android.chrome", "Main", yawDeg = 0f, pitchDeg = 20f)))
    private val pixels = { _: Int -> Pair(1280, 720) }
    private var now = 0L
    private val typed = ArrayList<KeyboardAction>()
    private val keyboard = SpaceKeyboard().apply { open(KeyboardPlace(0f, -10f, 1.5f), 0L) }
    private val pointer = SpatialPointer(ViewFrustum(1920, 1080, 70f)).apply {
        pressFilter = { keyboard.covers(it) }
        carryHandle = { keyboard.handle(it) }
        onCard = { keyboard.covers(it) }
        cardThere = { keyboard.isOpen && keyboard.holds(0) }
    }

    /** What the renderer does with what the pointer says. */
    private fun apply(out: List<SpaceAction>) = out.also {
        for (a in out) when (a) {
            is SpaceAction.Claimed -> typed += keyboard.down(0, a.ray, now)
            is SpaceAction.Launcher -> when (val i = a.input) {
                is LauncherInput.Move -> typed += keyboard.move(0, i.ray)
                is LauncherInput.Release -> typed += keyboard.up(0, i.cancel)
                else -> Unit
            }
            is SpaceAction.Card -> when (val i = a.input) {
                is CardInput.Push -> keyboard.push(i.dy)
                is CardInput.Scale -> keyboard.scale(i.ratio)
                is CardInput.Step -> keyboard.step(i.further, i.step)
            }
            else -> Unit
        }
    }

    private fun send(s: PointerSignal) = apply(pointer.handle(s, Quat.IDENTITY, layout, pixels))
    private fun tick(ms: Long = 16) {
        now += ms
        apply(pointer.frame(Quat.IDENTITY, layout, now))
        typed += keyboard.frame(now, null)
    }

    private fun aim(item: KeyboardItem) {
        val z = keyboard.layout.zone(item)
        val x = if (item == KeyboardItem.Move) KeyboardLayout.WIDTH_PX / 2f else z.cx
        val at = Angles.of(PanelCurve.point(keyboard.panel(), x / KeyboardLayout.WIDTH_PX - 0.5f, 0.5f - z.cy / KeyboardLayout.HEIGHT_PX))
        send(PadSignal.Move(0f, 0f, at.yawDeg - pointer.offsetYaw, at.pitchDeg - pointer.offsetPitch))
    }

    private fun click(ms: Long = 60): List<SpaceAction> {
        val down = send(PointerSignal.Down(pad = true))
        tick(ms)
        return down + send(PointerSignal.Up())
    }

    private fun pickUp(): List<SpaceAction> {
        tick()
        aim(KeyboardItem.Move)
        return click().also {
            tick()
            tick()
        }
    }

    private fun fingers(dy: Float) {
        send(PadSignal.TwoFinger(0f, 0f, 0f, 0f, 0.3f, Phase.BEGIN))
        repeat(5) { send(PadSignal.TwoFinger(0f, dy / 5f, 0f, dy / 5f, 0.3f, Phase.UPDATE)) }
        send(PadSignal.TwoFinger(0f, 0f, 0f, 0f, 0.3f, Phase.END))
    }

    @Test
    fun oneClickOnTheBarPicksItUpAndTheCursorCarriesItUntilATap() {
        val out = pickUp()
        assertTrue(SpaceAction.Haptic(PadHaptic.PICKUP) in out)
        assertTrue(pointer.carrying)
        send(PadSignal.Move(0.2f, 0f, 12f, 0f))
        assertEquals(12f, keyboard.place.yawDeg, 1f)
        assertEquals(1.5f, keyboard.place.distanceM, 0.01f)
        click()
        assertFalse(pointer.carrying)
        assertFalse(keyboard.holds(0))
        send(PadSignal.Move(0.2f, 0f, 12f, 0f))
        assertEquals(12f, keyboard.place.yawDeg, 1f)
    }

    @Test
    fun heldAndDraggedItIsDroppedAtTheRelease() {
        tick()
        aim(KeyboardItem.Move)
        send(PointerSignal.Down(pad = true))
        tick()
        send(PadSignal.Move(0.3f, 0f, 9f, 0f))
        tick(500)
        send(PointerSignal.Up())
        assertFalse(pointer.carrying)
        assertEquals(9f, keyboard.place.yawDeg, 1f)
    }

    @Test
    fun twoFingersAndTheStripPushItAwayAndPullItNearer() {
        pickUp()
        val before = keyboard.place.distanceM
        fingers(0.4f)
        val a = keyboard.place.distanceM
        fingers(-0.8f)
        val b = keyboard.place.distanceM
        assertTrue("$before, $a, $b", (a - before) * (b - a) < 0f)
        assertTrue(kotlin.math.abs(a - before) > 0.1f)
        send(PadSignal.Scroll(0f, 0f, 0f, 0f, Phase.BEGIN, strip = true))
        send(PadSignal.Scroll(0f, 0f, 0f, 0.4f, Phase.UPDATE, strip = true))
        assertEquals("the strip goes the way two fingers do", a > before, keyboard.place.distanceM > b)
        assertTrue(pointer.carrying)
        // Pushed with nothing dragged: it stays under the cursor, and where it was.
        assertEquals(0f, keyboard.place.yawDeg, 0.3f)
    }

    @Test
    fun fingersSpreadSizeIt() {
        pickUp()
        val before = keyboard.widthDeg
        val far = keyboard.place.distanceM
        send(PadSignal.TwoFinger(0f, 0f, 0f, 0f, 0.3f, Phase.BEGIN))
        repeat(5) { send(PadSignal.TwoFinger(0f, -0.03f, 0f, 0.03f, 0.3f + 0.015f * (it + 1), Phase.UPDATE)) }
        assertTrue("$before to ${keyboard.widthDeg}", keyboard.widthDeg > before + 2f)
        assertEquals(far, keyboard.place.distanceM, 0.001f)
    }

    @Test
    fun closerAndFurtherOnTheTrackpadStepItWithTheCursorOnIt() {
        tick()
        aim(KeyboardItem.Pin)
        send(PadSignal.Window(WindowAction.CLOSER, 2f))
        val near = keyboard.place.distanceM
        assertTrue("$near", near < 1.45f)
        send(PadSignal.Window(WindowAction.FURTHER, 2f))
        assertTrue(keyboard.place.distanceM > near)
    }

    @Test
    fun itsClosingAndHomeLetGoOfIt() {
        pickUp()
        keyboard.close()
        tick()
        assertFalse(pointer.carrying)
        keyboard.open(KeyboardPlace(0f, -10f, 1.5f), now)
        pickUp()
        assertTrue(pointer.carrying)
        send(PadSignal.Home(HomeEvent.PRESS))
        assertFalse(pointer.carrying)
    }

    @Test
    fun aKeyIsStillOnlyPressed() {
        tick()
        aim(keyboard.layout.keys.first { (it.item as KeyboardItem.Key).key is SpaceKey.Type }.item)
        click()
        assertFalse(pointer.carrying)
        assertEquals(1, typed.count { it is KeyboardAction.Type })
    }
}
