package com.hayeco.flipspaces.pcscreen

import android.view.MotionEvent
import com.limelight.nvstream.input.MouseButtonPacket
import com.limelight.nvstream.jni.MoonBridge
import kotlin.math.hypot

/**
 * Bare-hand Android XR & touchscreen scrolling state machine layered alongside [PcScreenLongPress].
 *
 * Gesture matrix (hardware/Bluetooth/USB mice, styli, and secondary buttons bypass completely):
 * - Quick single pinch (<800 ms, inside slop): immediate left click on release; records tap for double-pinch detection.
 * - Single pinch-hold (800 ms, inside slop): radial ring -> right click on release (no touch DOWN sent while pending).
 * - Single pinch-drag (moves past slop before 800 ms):
 *   - Cancels the pending right-click hold WITHOUT pressing left button.
 *   - If host supports `LI_FF_PEN_TOUCH_EVENTS`, sends `LI_TOUCH_EVENT_DOWN`/`MOVE`/`UP` (native smooth scrolling
 *     on content and native title-bar/scrollbar dragging).
 *   - If host returns `LI_ERR_UNSUPPORTED` (`-5501`) or was already latched unsupported, sends anchored
 *     `sendMouseHighResScroll` / `sendMouseHighResHScroll` deltas in natural touch direction.
 * - Double-pinch-drag (2nd pinch within [DOUBLE_PINCH_WINDOW_MS] and double-tap slop of last quick tap):
 *   - Immediately emits `BUTTON_LEFT` press at down point and tracks normal cursor moves for precision text
 *     highlighting, marquee selection, and border dragging (or normal double-click if lifted without dragging).
 * - When [pinchScrollEnabled] is `false`: exact classic [PcScreenLongPress] behavior (drag = left button drag).
 */
internal class PcScreenScrollTouch(
    private val holdMs: Long = PcScreenLongPress.HOLD_MS,
    private val scheduleDelayed: ((Long, Runnable) -> Unit)? = null,
    private val cancelDelayed: ((Runnable) -> Unit)? = null,
    private val onArmed: ((Boolean) -> Unit)? = null,
    private val onVisual: ((active: Boolean, armed: Boolean, x: Float, y: Float, durationMs: Long) -> Unit)? = null,
    private val onPlaceCursor: (x: Int, y: Int, w: Int, h: Int) -> Unit,
    private val onMoveCursor: (event: MotionEvent) -> Unit,
    private val onButton: (action: Byte, button: Byte) -> Unit,
    private val onVScroll: (amount: Short) -> Unit,
    private val onHScroll: (amount: Short) -> Unit,
    private val onTouch: (eventType: Byte, pointerId: Int, x: Float, y: Float, pressure: Float, major: Float, minor: Float, rotation: Short) -> Int,
    private val onTouchFallback: (() -> Unit)? = null,
    private val onPicturePoint: (event: MotionEvent, pointerIndex: Int) -> PictureCoord,
    private val pressAction: Byte = MouseButtonPacket.PRESS_EVENT,
    private val releaseAction: Byte = MouseButtonPacket.RELEASE_EVENT,
    private val leftButton: Byte = MouseButtonPacket.BUTTON_LEFT,
    private val rightButton: Byte = MouseButtonPacket.BUTTON_RIGHT,
) {
    data class PictureCoord(val x: Int, val y: Int, val width: Int, val height: Int) {
        val normX: Float get() = (x.toFloat() / (width - 1).coerceAtLeast(1)).coerceIn(0f, 1f)
        val normY: Float get() = (y.toFloat() / (height - 1).coerceAtLeast(1)).coerceIn(0f, 1f)
    }

    private enum class Mode {
        IDLE,
        MOUSE_DIRECT,
        PENDING_HOLD,
        CLASSIC_DRAG,
        DOUBLE_PINCH_DRAG,
        NATIVE_TOUCH,
        WHEEL_SCROLL,
    }

    @Volatile var pinchScrollEnabled: Boolean = true
    @Volatile var hostTouchSupported: Boolean = true
    @Volatile var slopPx: Float = PcScreenLongPress.DEFAULT_SLOP_PX
        set(value) {
            field = value
            longPress.slopPx = value
        }
    @Volatile var density: Float = 1f

    private var mode: Mode = Mode.IDLE
    private var activeDeviceId: Int = NO_DEVICE
    private var heldButton: Byte = 0
    private var pendingDown: PcScreenLongPress.DownPoint? = null
    private var pendingDownCoord: PictureCoord? = null
    private val activeTouchPointers = LinkedHashSet<Int>()
    private val smoothTouchX = HashMap<Int, Float>()
    private val smoothTouchY = HashMap<Int, Float>()

    private var wheelPointerId: Int = MotionEvent.INVALID_POINTER_ID
    private var wheelLastX: Float = 0f
    private var wheelLastY: Float = 0f
    private var wheelRestV: Float = 0f
    private var wheelRestH: Float = 0f

    private var lastTapUpMs: Long = Long.MIN_VALUE
    private var lastTapX: Float = Float.NaN
    private var lastTapY: Float = Float.NaN
    private var lastTapWasQuickLeft: Boolean = false
    private var pendingHoldArmed: Boolean = false

    internal val longPress = PcScreenLongPress(
        holdMs = holdMs,
        scheduleDelayed = scheduleDelayed,
        cancelDelayed = cancelDelayed,
        onArmed = { armed ->
            pendingHoldArmed = armed
            onArmed?.invoke(armed)
        },
        onVisual = onVisual,
        onPlaceCursor = onPlaceCursor,
        onButton = onButton,
        pressAction = pressAction,
        releaseAction = releaseAction,
        leftButton = leftButton,
        rightButton = rightButton,
    )

    val isHoldPending: Boolean
        @Synchronized get() = longPress.isPending

    @Synchronized
    fun onNewStream() {
        reset(sendCancelAll = false)
        hostTouchSupported = true
        clearLastTap()
    }

    @Synchronized
    fun reset(sendCancelAll: Boolean) {
        longPress.cancel()
        pendingHoldArmed = false
        pendingDown = null
        pendingDownCoord = null
        releaseHeldButton()
        if (activeTouchPointers.isNotEmpty()) {
            if (sendCancelAll) {
                onTouch(MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL, 0, 0f, 0f, 0f, 0f, 0f, ROT_UNKNOWN)
            }
            activeTouchPointers.clear()
        }
        smoothTouchX.clear()
        smoothTouchY.clear()
        wheelPointerId = MotionEvent.INVALID_POINTER_ID
        wheelRestV = 0f
        wheelRestH = 0f
        setIdle()
    }

    private fun setIdle() {
        mode = Mode.IDLE
        activeDeviceId = NO_DEVICE
    }

    @Synchronized
    fun onTouchEvent(event: MotionEvent) {
        if (mode != Mode.IDLE && activeDeviceId != NO_DEVICE && event.deviceId != activeDeviceId) {
            return
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> handleDown(event)
            MotionEvent.ACTION_POINTER_DOWN -> handlePointerDown(event)
            MotionEvent.ACTION_MOVE -> handleMove(event)
            MotionEvent.ACTION_POINTER_UP -> handlePointerUp(event)
            MotionEvent.ACTION_UP -> handleUp(event)
            MotionEvent.ACTION_CANCEL -> reset(sendCancelAll = true)
            else -> if (isPointerDragMode()) onMoveCursor(event)
        }
    }

    private fun isPointerDragMode(): Boolean =
        mode == Mode.MOUSE_DIRECT || mode == Mode.CLASSIC_DRAG || mode == Mode.DOUBLE_PINCH_DRAG

    private fun handleDown(event: MotionEvent) {
        reset(sendCancelAll = activeTouchPointers.isNotEmpty())
        val idx = event.actionIndex
        val rawX = event.getX(idx)
        val rawY = event.getY(idx)
        if (!rawX.isFinite() || !rawY.isFinite()) return
        activeDeviceId = event.deviceId
        val coord = onPicturePoint(event, idx)
        if (PcScreenLongPress.shouldBypass(event)) {
            clearLastTap()
            mode = Mode.MOUSE_DIRECT
            onMoveCursor(event)
            heldButton = resolveMouseButton(event.buttonState)
            onButton(pressAction, heldButton)
            return
        }

        if (pinchScrollEnabled && isDoublePinch(event.eventTime, rawX, rawY)) {
            clearLastTap()
            mode = Mode.DOUBLE_PINCH_DRAG
            onMoveCursor(event)
            heldButton = leftButton
            onButton(pressAction, heldButton)
            return
        }

        val dp = PcScreenLongPress.DownPoint(
            pointerId = event.getPointerId(idx),
            viewX = rawX,
            viewY = rawY,
            picX = coord.x,
            picY = coord.y,
            picW = coord.width,
            picH = coord.height,
            downTimeMs = event.eventTime,
        )
        pendingDown = dp
        pendingDownCoord = coord
        pendingHoldArmed = false
        mode = Mode.PENDING_HOLD
        longPress.onDown(dp)
    }

    private fun resolveMouseButton(buttonState: Int): Byte = when {
        buttonState and MotionEvent.BUTTON_SECONDARY != 0 -> rightButton
        buttonState and MotionEvent.BUTTON_TERTIARY != 0 -> MouseButtonPacket.BUTTON_MIDDLE
        buttonState and MotionEvent.BUTTON_BACK != 0 -> MouseButtonPacket.BUTTON_X1
        buttonState and MotionEvent.BUTTON_FORWARD != 0 -> MouseButtonPacket.BUTTON_X2
        else -> leftButton
    }

    private fun handlePointerDown(event: MotionEvent) {
        when (mode) {
            Mode.PENDING_HOLD -> promotePendingOnExtraPointer(event)
            Mode.NATIVE_TOUCH -> {
                val secIdx = event.actionIndex
                val secPid = event.getPointerId(secIdx)
                if (emitPointerEvent(event, secIdx, MoonBridge.LI_TOUCH_EVENT_DOWN) == 0) {
                    activeTouchPointers.add(secPid)
                }
            }
            Mode.MOUSE_DIRECT, Mode.CLASSIC_DRAG, Mode.DOUBLE_PINCH_DRAG -> Unit
            else -> Unit
        }
    }

    private fun promotePendingOnExtraPointer(event: MotionEvent) {
        if (!pinchScrollEnabled) {
            if (longPress.flushLeftDown()) {
                heldButton = leftButton
                mode = Mode.CLASSIC_DRAG
            }
            return
        }
        val downCoord = pendingDownCoord
        val dp = pendingDown
        longPress.cancel()
        pendingDown = null
        pendingDownCoord = null
        if (hostTouchSupported && dp != null && downCoord != null) {
            val res = emitTouchAt(MoonBridge.LI_TOUCH_EVENT_DOWN, dp.pointerId, downCoord.normX, downCoord.normY, 1f)
            if (res == 0) {
                activeTouchPointers.add(dp.pointerId)
                smoothTouchX[dp.pointerId] = downCoord.normX
                smoothTouchY[dp.pointerId] = downCoord.normY
                mode = Mode.NATIVE_TOUCH
                val secIdx = event.actionIndex
                val secPid = event.getPointerId(secIdx)
                if (emitPointerEvent(event, secIdx, MoonBridge.LI_TOUCH_EVENT_DOWN) == 0) {
                    activeTouchPointers.add(secPid)
                }
                return
            }
            if (res != MoonBridge.LI_ERR_UNSUPPORTED) {
                setIdle()
                return
            }
        }
        if (dp != null) startWheelScroll(dp.pointerId, dp.viewX, dp.viewY, dp.picX, dp.picY, dp.picW, dp.picH)
    }

    private fun handleMove(event: MotionEvent) {
        when (mode) {
            Mode.PENDING_HOLD -> handlePendingMove(event)
            Mode.NATIVE_TOUCH -> {
                for (i in 0 until event.pointerCount) {
                    val pid = event.getPointerId(i)
                    if (pid in activeTouchPointers) emitPointerEvent(event, i, MoonBridge.LI_TOUCH_EVENT_MOVE)
                }
            }
            Mode.WHEEL_SCROLL -> handleWheelMove(event)
            Mode.MOUSE_DIRECT, Mode.CLASSIC_DRAG, Mode.DOUBLE_PINCH_DRAG -> onMoveCursor(event)
            Mode.IDLE -> Unit
        }
    }

    private fun handlePendingMove(event: MotionEvent) {
        val dp = pendingDown ?: return
        val idx = event.findPointerIndex(dp.pointerId)
        val curX = if (idx >= 0) event.getX(idx) else dp.viewX
        val curY = if (idx >= 0) event.getY(idx) else dp.viewY
        if (!curX.isFinite() || !curY.isFinite()) return
        val limit = if (pendingHoldArmed) slopPx * PcScreenLongPress.POST_ARM_SLOP_MULTIPLIER else slopPx
        if (idx >= 0 && hypot(curX - dp.viewX, curY - dp.viewY) <= limit) return

        if (!pinchScrollEnabled) {
            if (idx >= 0) longPress.onMove(curX, curY) else longPress.flushLeftDown()
            heldButton = leftButton
            pendingDown = null
            pendingDownCoord = null
            mode = Mode.CLASSIC_DRAG
            return
        }

        beginScrollAfterSlop(dp, idx, curX, curY, event)
    }

    private fun beginScrollAfterSlop(
        dp: PcScreenLongPress.DownPoint,
        idx: Int,
        curX: Float,
        curY: Float,
        event: MotionEvent,
    ) {
        val downCoord = pendingDownCoord
        longPress.cancel()
        pendingDown = null
        pendingDownCoord = null
        clearLastTap()

        // Start native touch at the current post-slop position (NOT downCoord + instant teleport MOVE),
        // preventing a 64-96 px 0ms velocity spike that makes Chrome/Wayland jerk on scroll start.
        val startCoord = if (idx >= 0) onPicturePoint(event, idx) else downCoord
        if (hostTouchSupported && startCoord != null) {
            val res = emitTouchAt(MoonBridge.LI_TOUCH_EVENT_DOWN, dp.pointerId, startCoord.normX, startCoord.normY, 1f)
            if (res == 0) {
                activeTouchPointers.add(dp.pointerId)
                smoothTouchX[dp.pointerId] = startCoord.normX
                smoothTouchY[dp.pointerId] = startCoord.normY
                mode = Mode.NATIVE_TOUCH
                return
            }
            if (res != MoonBridge.LI_ERR_UNSUPPORTED) {
                setIdle()
                return
            }
        }

        val anchor = startCoord ?: PictureCoord(dp.picX, dp.picY, dp.picW, dp.picH)
        startWheelScroll(dp.pointerId, curX, curY, anchor.x, anchor.y, anchor.width, anchor.height)
    }

    private fun handlePointerUp(event: MotionEvent) {
        val idx = event.actionIndex
        val pid = event.getPointerId(idx)
        when (mode) {
            Mode.PENDING_HOLD -> if (longPress.onPointerUp(pid)) {
                pendingDown = null
                pendingDownCoord = null
                setIdle()
            }
            Mode.NATIVE_TOUCH -> if (activeTouchPointers.remove(pid)) {
                emitPointerEvent(event, idx, MoonBridge.LI_TOUCH_EVENT_UP)
            }
            Mode.WHEEL_SCROLL -> if (pid == wheelPointerId) wheelPointerId = MotionEvent.INVALID_POINTER_ID
            Mode.MOUSE_DIRECT, Mode.CLASSIC_DRAG, Mode.DOUBLE_PINCH_DRAG -> Unit
            Mode.IDLE -> Unit
        }
    }

    private fun handleUp(event: MotionEvent) {
        val canceled = (event.flags and MotionEvent.FLAG_CANCELED) != 0
        when (mode) {
            Mode.PENDING_HOLD -> handleUpPending(event, canceled)
            Mode.NATIVE_TOUCH -> handleUpNativeTouch(event, canceled)
            Mode.WHEEL_SCROLL -> {
                wheelPointerId = MotionEvent.INVALID_POINTER_ID
                wheelRestV = 0f
                wheelRestH = 0f
                setIdle()
            }
            Mode.MOUSE_DIRECT, Mode.CLASSIC_DRAG, Mode.DOUBLE_PINCH_DRAG -> {
                onMoveCursor(event)
                releaseHeldButton()
                setIdle()
            }
            Mode.IDLE -> Unit
        }
    }

    private fun handleUpPending(event: MotionEvent, canceled: Boolean) {
        val dp = pendingDown
        val wasArmed = pendingHoldArmed || (scheduleDelayed == null && dp != null && event.eventTime - dp.downTimeMs >= holdMs)
        val handled = longPress.onUp(event.eventTime, canceled)
        pendingDown = null
        pendingDownCoord = null
        pendingHoldArmed = false
        heldButton = 0
        setIdle()
        if (handled && !canceled && !wasArmed && dp != null) {
            lastTapUpMs = event.eventTime
            lastTapX = dp.viewX
            lastTapY = dp.viewY
            lastTapWasQuickLeft = true
        } else {
            clearLastTap()
        }
    }

    private fun handleUpNativeTouch(event: MotionEvent, canceled: Boolean) {
        val idx = event.actionIndex
        val pid = event.getPointerId(idx)
        val type = if (canceled) MoonBridge.LI_TOUCH_EVENT_CANCEL else MoonBridge.LI_TOUCH_EVENT_UP
        if (activeTouchPointers.remove(pid)) {
            emitPointerEvent(event, idx, type)
        }
        if (activeTouchPointers.isNotEmpty()) {
            onTouch(MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL, 0, 0f, 0f, 0f, 0f, 0f, ROT_UNKNOWN)
            activeTouchPointers.clear()
        }
        smoothTouchX.clear()
        smoothTouchY.clear()
        setIdle()
    }

    private fun startWheelScroll(pointerId: Int, startX: Float, startY: Float, picX: Int, picY: Int, picW: Int, picH: Int) {
        mode = Mode.WHEEL_SCROLL
        wheelPointerId = pointerId
        wheelLastX = startX
        wheelLastY = startY
        wheelRestV = 0f
        wheelRestH = 0f
        onPlaceCursor(picX, picY, picW, picH)
    }

    private fun handleWheelMove(event: MotionEvent) {
        val idx = event.findPointerIndex(wheelPointerId)
        if (idx < 0) return
        val x = event.getX(idx)
        val y = event.getY(idx)
        if (!x.isFinite() || !y.isFinite()) return
        val pxPerTick = (WHEEL_TICK_DP * density.coerceAtLeast(1f)).coerceAtLeast(16f)
        // Natural touch direction: dragging UP (dy < 0) scrolls page DOWN (negative wheel delta).
        wheelRestV += (y - wheelLastY) / pxPerTick * WHEEL_UNITS_PER_TICK
        wheelRestH += (x - wheelLastX) / pxPerTick * WHEEL_UNITS_PER_TICK
        wheelLastX = x
        wheelLastY = y

        val dv = wheelRestV.toInt()
        if (dv != 0) {
            wheelRestV -= dv
            onVScroll(dv.coerceIn(-32000, 32000).toShort())
        }
        val dh = wheelRestH.toInt()
        if (dh != 0) {
            wheelRestH -= dh
            onHScroll(dh.coerceIn(-32000, 32000).toShort())
        }
    }

    private fun emitPointerEvent(event: MotionEvent, index: Int, eventType: Byte): Int {
        val pid = event.getPointerId(index)
        val coord = onPicturePoint(event, index)
        val pressure = event.getPressure(index).takeIf { it.isFinite() && it > 0f } ?: 1f
        val (nx, ny) = resolveSmoothedTouchCoord(eventType, pid, coord.normX, coord.normY)
        val res = emitTouchAt(eventType, pid, nx, ny, pressure)
        val isActiveEvent = eventType == MoonBridge.LI_TOUCH_EVENT_DOWN || eventType == MoonBridge.LI_TOUCH_EVENT_MOVE
        if (res == MoonBridge.LI_ERR_UNSUPPORTED && isActiveEvent) {
            activeTouchPointers.clear()
            smoothTouchX.clear()
            smoothTouchY.clear()
            val ex = event.getX(index)
            val ey = event.getY(index)
            if (ex.isFinite() && ey.isFinite()) {
                startWheelScroll(pid, ex, ey, coord.x, coord.y, coord.width, coord.height)
            } else {
                setIdle()
            }
        }
        return res
    }

    private fun resolveSmoothedTouchCoord(eventType: Byte, pid: Int, rawX: Float, rawY: Float): Pair<Float, Float> {
        if (eventType == MoonBridge.LI_TOUCH_EVENT_DOWN) {
            smoothTouchX[pid] = rawX
            smoothTouchY[pid] = rawY
            return rawX to rawY
        }
        if (eventType == MoonBridge.LI_TOUCH_EVENT_UP || eventType == MoonBridge.LI_TOUCH_EVENT_CANCEL) {
            // Release at last smoothed position to eliminate XR unpinch finger-separation recoil.
            val lx = smoothTouchX.remove(pid) ?: rawX
            val ly = smoothTouchY.remove(pid) ?: rawY
            return lx to ly
        }
        val prevX = smoothTouchX[pid]
        val prevY = smoothTouchY[pid]
        if (prevX == null || prevY == null) {
            smoothTouchX[pid] = rawX
            smoothTouchY[pid] = rawY
            return rawX to rawY
        }
        val dist = hypot(rawX - prevX, rawY - prevY)
        val alpha = SMOOTH_ALPHA_MIN + (dist / SMOOTH_FAST_NORM).coerceIn(0f, 1f) * (SMOOTH_ALPHA_MAX - SMOOTH_ALPHA_MIN)
        val nx = (prevX + alpha * (rawX - prevX)).coerceIn(0f, 1f)
        val ny = (prevY + alpha * (rawY - prevY)).coerceIn(0f, 1f)
        smoothTouchX[pid] = nx
        smoothTouchY[pid] = ny
        return nx to ny
    }

    private fun emitTouchAt(eventType: Byte, pointerId: Int, normX: Float, normY: Float, pressure: Float): Int {
        val res = onTouch(eventType, pointerId, normX, normY, pressure, DEFAULT_MAJOR, DEFAULT_MINOR, ROT_UNKNOWN)
        if (res == MoonBridge.LI_ERR_UNSUPPORTED && hostTouchSupported) {
            hostTouchSupported = false
            onTouchFallback?.invoke()
        }
        return res
    }

    private fun isDoublePinch(nowMs: Long, x: Float, y: Float): Boolean {
        if (!lastTapWasQuickLeft) return false
        if (!x.isFinite() || !y.isFinite() || !lastTapX.isFinite() || !lastTapY.isFinite()) return false
        val dt = nowMs - lastTapUpMs
        if (dt < 0L || dt > DOUBLE_PINCH_WINDOW_MS) return false
        val maxDist = maxOf(slopPx * DOUBLE_TAP_SLOP_MULTIPLIER, DOUBLE_TAP_MIN_DP * density.coerceAtLeast(1f))
        return hypot(x - lastTapX, y - lastTapY) <= maxDist
    }

    private fun clearLastTap() {
        lastTapWasQuickLeft = false
        lastTapUpMs = Long.MIN_VALUE
        lastTapX = Float.NaN
        lastTapY = Float.NaN
    }

    private fun releaseHeldButton() {
        if (heldButton != 0.toByte()) {
            onButton(releaseAction, heldButton)
            heldButton = 0
        }
    }

    companion object {
        const val DOUBLE_PINCH_WINDOW_MS = 350L
        const val DOUBLE_TAP_SLOP_MULTIPLIER = 1.5f
        const val DOUBLE_TAP_MIN_DP = 48f
        const val WHEEL_TICK_DP = 36f
        const val WHEEL_UNITS_PER_TICK = 120f
        const val DEFAULT_MAJOR = 0.015f
        const val DEFAULT_MINOR = 0.015f
        const val SMOOTH_ALPHA_MIN = 0.45f
        const val SMOOTH_ALPHA_MAX = 0.90f
        const val SMOOTH_FAST_NORM = 0.03f
        const val ROT_UNKNOWN: Short = (-1).toShort() // 0xFFFF
        private const val NO_DEVICE = Int.MIN_VALUE
    }
}
