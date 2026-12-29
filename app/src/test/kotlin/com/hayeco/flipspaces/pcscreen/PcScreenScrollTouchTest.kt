package com.hayeco.flipspaces.pcscreen

import android.view.InputDevice
import android.view.MotionEvent
import com.limelight.nvstream.input.MouseButtonPacket
import com.limelight.nvstream.jni.MoonBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PcScreenScrollTouchTest {
    private data class Click(val action: Byte, val button: Byte)
    private data class Touch(val type: Byte, val id: Int, val x: Float, val y: Float)

    private class Harness(var touchResult: Int = 0) {
        val clicks = mutableListOf<Click>()
        val touches = mutableListOf<Touch>()
        val vScrolls = mutableListOf<Short>()
        val hScrolls = mutableListOf<Short>()
        val placed = mutableListOf<Pair<Int, Int>>()
        var moves = 0
        var fallbacks = 0
        var pendingTask: Runnable? = null

        val ctrl = PcScreenScrollTouch(
            scheduleDelayed = { _, task -> pendingTask = task },
            cancelDelayed = { task -> if (pendingTask === task) pendingTask = null },
            onPlaceCursor = { x, y, _, _ -> placed += x to y },
            onMoveCursor = { moves++ },
            onButton = { a, b -> clicks += Click(a, b) },
            onVScroll = { vScrolls += it },
            onHScroll = { hScrolls += it },
            onTouch = { t, id, x, y, _, _, _, _ ->
                touches += Touch(t, id, x, y)
                touchResult
            },
            onTouchFallback = { fallbacks++ },
            onPicturePoint = { ev, idx ->
                PcScreenScrollTouch.PictureCoord(
                    x = ev.getX(idx).toInt().coerceIn(0, 1919),
                    y = ev.getY(idx).toInt().coerceIn(0, 1079),
                    width = 1920,
                    height = 1080,
                )
            },
        ).apply {
            slopPx = 28f
            density = 1f
        }
    }

    private fun finger(
        action: Int,
        x: Float,
        y: Float,
        downTime: Long = 1000L,
        eventTime: Long = 1000L,
        deviceId: Int = 10,
    ): MotionEvent {
        val props = arrayOf(MotionEvent.PointerProperties().apply { id = 5; toolType = MotionEvent.TOOL_TYPE_FINGER })
        val coords = arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = 1f })
        return MotionEvent.obtain(downTime, eventTime, action, 1, props, coords, 0, 0, 1f, 1f, deviceId, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
    }

    private fun mouse(action: Int, x: Float, y: Float, buttonState: Int, deviceId: Int = 20): MotionEvent {
        val props = arrayOf(MotionEvent.PointerProperties().apply { id = 1; toolType = MotionEvent.TOOL_TYPE_MOUSE })
        val coords = arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = 1f })
        return MotionEvent.obtain(1000L, 1000L, action, 1, props, coords, 0, buttonState, 1f, 1f, deviceId, 0, InputDevice.SOURCE_MOUSE, 0)
    }

    @Test
    fun hardwareMouseBypassesScrollAndHoldCompletely() {
        val h = Harness()
        h.ctrl.onTouchEvent(mouse(MotionEvent.ACTION_DOWN, 200f, 300f, MotionEvent.BUTTON_PRIMARY))
        h.ctrl.onTouchEvent(mouse(MotionEvent.ACTION_MOVE, 260f, 320f, MotionEvent.BUTTON_PRIMARY))
        h.ctrl.onTouchEvent(mouse(MotionEvent.ACTION_UP, 260f, 320f, 0))
        assertEquals(listOf(Click(MouseButtonPacket.PRESS_EVENT, MouseButtonPacket.BUTTON_LEFT),
            Click(MouseButtonPacket.RELEASE_EVENT, MouseButtonPacket.BUTTON_LEFT)), h.clicks)
        assertTrue(h.touches.isEmpty())
        assertTrue(h.vScrolls.isEmpty())
        assertEquals(3, h.moves)
    }

    @Test
    fun quickSinglePinchEmitsLeftClickImmediately() {
        val h = Harness()
        h.ctrl.onTouchEvent(finger(MotionEvent.ACTION_DOWN, 400f, 500f, 1000L, 1000L))
        assertTrue(h.clicks.isEmpty() && h.touches.isEmpty())
        h.ctrl.onTouchEvent(finger(MotionEvent.ACTION_UP, 405f, 502f, 1000L, 1120L))
        assertEquals(listOf(Click(MouseButtonPacket.PRESS_EVENT, MouseButtonPacket.BUTTON_LEFT),
            Click(MouseButtonPacket.RELEASE_EVENT, MouseButtonPacket.BUTTON_LEFT)), h.clicks)
    }

    @Test
    fun hold800MsEmitsRightClickWithoutTouchDown() {
        val h = Harness()
        h.ctrl.onTouchEvent(finger(MotionEvent.ACTION_DOWN, 400f, 500f, 1000L, 1000L))
        h.pendingTask!!.run()
        h.ctrl.onTouchEvent(finger(MotionEvent.ACTION_UP, 405f, 505f, 1000L, 1850L))
        assertEquals(listOf(Click(MouseButtonPacket.PRESS_EVENT, MouseButtonPacket.BUTTON_RIGHT),
            Click(MouseButtonPacket.RELEASE_EVENT, MouseButtonPacket.BUTTON_RIGHT)), h.clicks)
        assertTrue(h.touches.isEmpty())
    }

    @Test
    fun singlePinchDragStreamsNativeTouchWithoutLeftClickOrSlopTeleport() {
        val h = Harness()
        h.ctrl.onTouchEvent(finger(MotionEvent.ACTION_DOWN, 500f, 600f, 1000L, 1000L))
        // First move past 28 px slop starts native touch smoothly at post-slop position (no 0ms teleport MOVE).
        h.ctrl.onTouchEvent(finger(MotionEvent.ACTION_MOVE, 500f, 520f, 1000L, 1050L))
        h.ctrl.onTouchEvent(finger(MotionEvent.ACTION_MOVE, 500f, 470f, 1000L, 1080L))
        // Unpinch recoil spike on ACTION_UP (jumps back to 510) must release at last smoothed coord, not jump back.
        h.ctrl.onTouchEvent(finger(MotionEvent.ACTION_UP, 500f, 510f, 1000L, 1100L))
        assertTrue(h.clicks.isEmpty())
        assertEquals(
            listOf(MoonBridge.LI_TOUCH_EVENT_DOWN, MoonBridge.LI_TOUCH_EVENT_MOVE, MoonBridge.LI_TOUCH_EVENT_UP),
            h.touches.map { it.type },
        )
        assertEquals(520f / 1079f, h.touches[0].y, 0.001f)
        assertEquals(h.touches[1].y, h.touches[2].y, 0.0001f)
        assertTrue(h.vScrolls.isEmpty())
    }

    @Test
    fun unsupportedTouchLatchesAndFallsBackToHighResWheelScroll() {
        val h = Harness(touchResult = MoonBridge.LI_ERR_UNSUPPORTED)
        h.ctrl.onTouchEvent(finger(MotionEvent.ACTION_DOWN, 500f, 600f, 1000L, 1000L))
        h.ctrl.onTouchEvent(finger(MotionEvent.ACTION_MOVE, 500f, 520f, 1000L, 1050L))
        h.ctrl.onTouchEvent(finger(MotionEvent.ACTION_MOVE, 500f, 460f, 1000L, 1080L))
        h.ctrl.onTouchEvent(finger(MotionEvent.ACTION_UP, 500f, 460f, 1000L, 1100L))
        assertFalse(h.ctrl.hostTouchSupported)
        assertEquals(1, h.fallbacks)
        assertTrue(h.vScrolls.isNotEmpty() && h.vScrolls.sumOf { it.toInt() } < 0)
        assertTrue(h.clicks.isEmpty())
        assertEquals(listOf(500 to 520), h.placed)
    }

    @Test
    fun doublePinchDragHighlightsWithLeftMouseButton() {
        val h = Harness()
        h.ctrl.onTouchEvent(finger(MotionEvent.ACTION_DOWN, 400f, 500f, 1000L, 1000L))
        h.ctrl.onTouchEvent(finger(MotionEvent.ACTION_UP, 400f, 500f, 1000L, 1100L))
        h.clicks.clear()

        // Second pinch within 350 ms window and slop -> left button drag.
        h.ctrl.onTouchEvent(finger(MotionEvent.ACTION_DOWN, 408f, 504f, 1250L, 1250L))
        h.ctrl.onTouchEvent(finger(MotionEvent.ACTION_MOVE, 650f, 504f, 1250L, 1350L))
        h.ctrl.onTouchEvent(finger(MotionEvent.ACTION_UP, 650f, 504f, 1250L, 1400L))
        assertEquals(listOf(Click(MouseButtonPacket.PRESS_EVENT, MouseButtonPacket.BUTTON_LEFT),
            Click(MouseButtonPacket.RELEASE_EVENT, MouseButtonPacket.BUTTON_LEFT)), h.clicks)
        assertTrue(h.touches.isEmpty())
        assertEquals(3, h.moves)
    }

    @Test
    fun pinchScrollDisabledRevertsToClassicLeftDrag() {
        val h = Harness()
        h.ctrl.pinchScrollEnabled = false
        h.ctrl.onTouchEvent(finger(MotionEvent.ACTION_DOWN, 300f, 300f, 1000L, 1000L))
        h.ctrl.onTouchEvent(finger(MotionEvent.ACTION_MOVE, 420f, 300f, 1000L, 1080L))
        h.ctrl.onTouchEvent(finger(MotionEvent.ACTION_UP, 420f, 300f, 1000L, 1120L))
        assertEquals(listOf(Click(MouseButtonPacket.PRESS_EVENT, MouseButtonPacket.BUTTON_LEFT),
            Click(MouseButtonPacket.RELEASE_EVENT, MouseButtonPacket.BUTTON_LEFT)), h.clicks)
        assertTrue(h.touches.isEmpty())
    }

    @Test
    fun resetDuringNativeTouchEmitsCancelAll() {
        val h = Harness()
        h.ctrl.onTouchEvent(finger(MotionEvent.ACTION_DOWN, 500f, 600f, 1000L, 1000L))
        h.ctrl.onTouchEvent(finger(MotionEvent.ACTION_MOVE, 500f, 520f, 1000L, 1050L))
        h.ctrl.reset(sendCancelAll = true)
        assertEquals(MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL, h.touches.last().type)
    }

    @Test
    fun crossDeviceEventsIgnoredWhileGestureActiveAndMiddleButtonMapped() {
        val h = Harness()
        h.ctrl.onTouchEvent(finger(MotionEvent.ACTION_DOWN, 500f, 600f, 1000L, 1000L, deviceId = 10))
        // Mouse event from different deviceId must not corrupt active pinch.
        h.ctrl.onTouchEvent(mouse(MotionEvent.ACTION_DOWN, 100f, 100f, MotionEvent.BUTTON_TERTIARY, deviceId = 20))
        assertTrue(h.clicks.isEmpty())
        h.ctrl.onTouchEvent(finger(MotionEvent.ACTION_UP, 500f, 600f, 1000L, 1050L, deviceId = 10))
        assertEquals(listOf(Click(MouseButtonPacket.PRESS_EVENT, MouseButtonPacket.BUTTON_LEFT),
            Click(MouseButtonPacket.RELEASE_EVENT, MouseButtonPacket.BUTTON_LEFT)), h.clicks)
        h.clicks.clear()

        // Once idle, mouse middle button maps cleanly.
        h.ctrl.onTouchEvent(mouse(MotionEvent.ACTION_DOWN, 100f, 100f, MotionEvent.BUTTON_TERTIARY, deviceId = 20))
        h.ctrl.onTouchEvent(mouse(MotionEvent.ACTION_UP, 100f, 100f, 0, deviceId = 20))
        assertEquals(listOf(Click(MouseButtonPacket.PRESS_EVENT, MouseButtonPacket.BUTTON_MIDDLE),
            Click(MouseButtonPacket.RELEASE_EVENT, MouseButtonPacket.BUTTON_MIDDLE)), h.clicks)
    }

    @Test
    fun nonFiniteCoordinatesDoNotPoisonWheelAccumulatorOrSlop() {
        val h = Harness(touchResult = MoonBridge.LI_ERR_UNSUPPORTED)
        h.ctrl.onTouchEvent(finger(MotionEvent.ACTION_DOWN, Float.NaN, 500f, 1000L, 1000L))
        assertTrue(h.touches.isEmpty() && h.clicks.isEmpty())

        h.ctrl.onTouchEvent(finger(MotionEvent.ACTION_DOWN, 500f, 600f, 1000L, 1000L))
        h.ctrl.onTouchEvent(finger(MotionEvent.ACTION_MOVE, Float.NaN, 520f, 1000L, 1020L))
        assertTrue(h.vScrolls.isEmpty())
        h.ctrl.onTouchEvent(finger(MotionEvent.ACTION_MOVE, 500f, 520f, 1000L, 1050L))
        h.ctrl.onTouchEvent(finger(MotionEvent.ACTION_MOVE, Float.POSITIVE_INFINITY, Float.NaN, 1000L, 1060L))
        h.ctrl.onTouchEvent(finger(MotionEvent.ACTION_MOVE, 500f, 460f, 1000L, 1080L))
        assertTrue(h.vScrolls.isNotEmpty() && h.vScrolls.sumOf { it.toInt() } < 0)
    }

    @Test
    fun unsupportedOnTouchUpDoesNotEnterWheelScroll() {
        val h = Harness()
        h.ctrl.onTouchEvent(finger(MotionEvent.ACTION_DOWN, 500f, 600f, 1000L, 1000L))
        h.ctrl.onTouchEvent(finger(MotionEvent.ACTION_MOVE, 500f, 520f, 1000L, 1050L))
        h.touchResult = MoonBridge.LI_ERR_UNSUPPORTED
        h.ctrl.onTouchEvent(finger(MotionEvent.ACTION_UP, 500f, 520f, 1000L, 1090L))
        // Subsequent move after UP must NOT emit wheel scrolls.
        h.ctrl.onTouchEvent(finger(MotionEvent.ACTION_MOVE, 500f, 300f, 1000L, 1120L))
        assertTrue(h.vScrolls.isEmpty())
    }
}
