package com.hayeco.flipspaces.spatial

import android.content.Context
import android.hardware.usb.UsbManager
import android.os.SystemClock
import com.hayeco.flipspaces.Log
import com.hayeco.flipspaces.core.spatial.HeadImuTransport
import com.hayeco.flipspaces.core.spatial.HeadTrackingStatus
import com.hayeco.flipspaces.core.spatial.OneNetworkStep
import com.hayeco.flipspaces.core.spatial.OneNetworkSwitch
import com.hayeco.flipspaces.core.spatial.OneNetworkTries
import com.hayeco.flipspaces.core.uvc.XrealEyeCamera
import com.hayeco.flipspaces.hands.UsbPrompt
import com.hayeco.flipspaces.hands.uvc.XrealEyeControl

/**
 * 1.9.8 ([OneNetworkSwitch]): One series glasses that list no USB network. Asks for USB access, then asks the glasses to
 * turn their network on, once a plug-in ([OneNetworkTries]), and waits for them to come back with it. Blocking: the head
 * tracker's own thread.
 */
object OneNetworkLink {
    private const val TAG = "PocketXR-OneNet"
    private const val POLL_MS = 250L

    private val tries = OneNetworkTries()

    @Volatile private var lastStep = OneNetworkStep.NOT_BACK

    /** XREAL glasses came on USB (USB_DEVICE_ATTACHED, [UsbPrompt]). */
    fun attached(vendorId: Int, productId: Int) {
        if (XrealEyeCamera.isOneSeries(vendorId, productId)) tries.attached()
    }

    /**
     * The status for One series glasses with no USB network, or null when there are none (or they came back with one).
     * [stop] ends the wait after a set early.
     */
    fun check(context: Context, stop: () -> Boolean): HeadTrackingStatus.OneWithoutNetwork? {
        val glasses = OneNetworkSwitch.glassesWithoutNetwork(GlassesUsbList.read(context)) ?: return null
        val usb = context.getSystemService(UsbManager::class.java)
        val device = runCatching { usb.deviceList.values.toList() }.getOrDefault(emptyList())
            .firstOrNull { it.vendorId == glasses.vendorId && it.productId == glasses.productId } ?: return null
        if (!usb.hasPermission(device)) {
            UsbPrompt.askIfDue(context, device, "the glasses' USB network")
            return HeadTrackingStatus.OneWithoutNetwork(OneNetworkStep.NEEDS_ACCESS)
        }
        val now = SystemClock.elapsedRealtime()
        if (!tries.mayTry(now)) return HeadTrackingStatus.OneWithoutNetwork(lastStep)
        Log.i(TAG, "XREAL One series glasses (USB %04X:%04X, %s) list no NCM or ECM: asking them to turn their USB network on"
            .format(glasses.vendorId, glasses.productId, glasses.infos.joinToString(", ") { it.label() }))
        var step: OneNetworkStep? = OneNetworkStep.FAILED
        tries.begin(now)
        try {
            step = turnOn(context, usb, device, stop)
        } finally {
            tries.end(networkCame = step == null)
        }
        return step?.let {
            lastStep = it
            HeadTrackingStatus.OneWithoutNetwork(it)
        }
    }

    /** Sends the set and waits for the network. Null when it came, else where it stopped. */
    private fun turnOn(context: Context, usb: UsbManager, device: android.hardware.usb.UsbDevice, stop: () -> Boolean): OneNetworkStep? {
        val result = runCatching { XrealEyeControl.networkOn(usb, device) }.getOrElse { e ->
            Log.w(TAG, "USB network set failed: ${e.javaClass.simpleName}: ${e.message}")
            return OneNetworkStep.FAILED
        }
        if (!result.opened) {
            Log.w(TAG, "USB network set failed: the glasses' HID control interface could not be opened")
            return OneNetworkStep.FAILED
        }
        if (!result.sent) {
            return if (OneNetworkSwitch.decide(result.config) == OneNetworkSwitch.Decision.ALREADY_ON) OneNetworkStep.ALREADY_ON else OneNetworkStep.FAILED
        }
        val start = SystemClock.elapsedRealtime()
        var last = ""
        while (!stop() && SystemClock.elapsedRealtime() - start < OneNetworkSwitch.BACK_TIMEOUT_MS) {
            val listed = runCatching { usb.deviceList.values.filter { it.vendorId == XrealEyeCamera.XREAL_VENDOR } }.getOrDefault(emptyList())
            val line = if (listed.isEmpty()) "gone from USB" else listed.joinToString { "%04X:%04X %d interfaces".format(it.vendorId, it.productId, it.interfaceCount) }
            if (line != last) {
                Log.i(TAG, "%.1f s after the USB network set: %s".format((SystemClock.elapsedRealtime() - start) / 1000.0, line))
                last = line
            }
            val back = GlassesUsbList.read(context).firstOrNull {
                XrealEyeCamera.isOneSeries(it.vendorId, it.productId) && HeadImuTransport.hasCdcNetwork(it.infos)
            }
            if (back != null) {
                Log.i(TAG, "the glasses came back with a USB network: ${back.infos.joinToString(", ") { it.label() }}")
                return null
            }
            // An interrupt is the tracker stopping: the flag stays set for [stop] and the caller.
            try {
                Thread.sleep(POLL_MS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                break
            }
        }
        Log.i(TAG, "the glasses did not come back with a USB network within ${OneNetworkSwitch.BACK_TIMEOUT_MS / 1000} s " +
            "(0xD2 ${result.configText}; set ${result.answer})")
        return OneNetworkStep.NOT_BACK
    }
}
