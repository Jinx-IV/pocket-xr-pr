package com.hayeco.flipspaces.core.spatial

import com.hayeco.flipspaces.core.UiText
import com.hayeco.flipspaces.core.uvc.XrealEyeCamera

/**
 * 1.9.8 (a Pixel 9 Pro on Android 17 with an XREAL One, USB 3318:0438): the windows turned with the head. Every plug-in
 * listed only HID and audio on USB, no CDC NCM or ECM, so there was no network for Android to bring up, and the status
 * blamed Android. In the 1.7.5.3-nettest2 test build GetUsbConfigAll (0xD2) read "ncm 2, ecm 2" (off) on that pair.
 * SetUsbConfigAll with ncm, ecm and hid_ctrl on and "enable" ([XrealHidControl.networkOn]) brought the glasses back with
 * both networks in 0.8 to 0.9 s, and head tracking streamed about a second later. It worked both times it was sent.
 *
 * The glasses don't keep it: after an unplug they read "ncm 2, ecm 2" again, so it is sent on every plug-in
 * ([OneNetworkTries]). Why this pair starts with them off is not known. Only for the One series, never the Aura.
 */
object OneNetworkSwitch {
    /** How long to wait for the glasses to come back on USB with a network after the set. */
    const val BACK_TIMEOUT_MS = 10_000L

    /** One series glasses on USB that list no CDC NCM or ECM interface, or null. Never the Aura. */
    fun glassesWithoutNetwork(usb: List<GlassesReport.Usb>): GlassesReport.Usb? =
        usb.firstOrNull { XrealEyeCamera.isOneSeries(it.vendorId, it.productId) && !HeadImuTransport.hasCdcNetwork(it.infos) }

    enum class Decision { SEND, ALREADY_ON }

    /**
     * Whether to send the set, from GetUsbConfigAll's answer ([XrealHidControl.usbConfig], null when there was none).
     * Both on already: nothing is sent, the answer alone goes in the log.
     */
    fun decide(config: Map<String, Int>?): Decision =
        if (config != null && config["ncm"] == 1 && config["ecm"] == 1) Decision.ALREADY_ON else Decision.SEND
}

/**
 * When the glasses may be asked to turn their network on. The set makes them leave USB and come back, so glasses that
 * come back without a network must not be asked in a loop.
 *
 * 1.7.5.3-nettest2 allowed one try every 10 minutes whatever happened. Its tester unplugged the glasses 13 s after a try
 * that worked, and the next four plug-ins, over 6 minutes, were all refused. So a plug-in now allows a new try, and so
 * does a last try that worked: glasses that list no network after it have been unplugged since.
 */
class OneNetworkTries {
    private val starts = ArrayDeque<Long>()
    private var trying = false
    private var worked = false
    private var pluggedInSince = false

    /** The glasses came on USB. During a try that is the set's own doing, not a plug-in. */
    @Synchronized
    fun attached() {
        if (!trying) pluggedInSince = true
    }

    @Synchronized
    fun mayTry(nowMs: Long): Boolean {
        val last = starts.lastOrNull() ?: return true
        if (starts.count { nowMs - it < BURST_MS } >= BURST_TRIES) return false
        return worked || pluggedInSince || nowMs - last >= COOLDOWN_MS
    }

    @Synchronized
    fun begin(nowMs: Long) {
        starts.addLast(nowMs)
        while (starts.size > BURST_TRIES) starts.removeFirst()
        trying = true
        worked = false
        pluggedInSince = false
    }

    /** The try ended; [networkCame] when the glasses came back with a network. */
    @Synchronized
    fun end(networkCame: Boolean) {
        trying = false
        worked = networkCame
    }

    companion object {
        /** After a try that failed, with the glasses left plugged in. */
        const val COOLDOWN_MS = 10 * 60_000L

        /** At most [BURST_TRIES] tries in this time, for glasses that keep dropping off USB by themselves. */
        const val BURST_MS = 2 * 60_000L
        const val BURST_TRIES = 4
    }
}

/** Where [HeadTrackingStatus.OneWithoutNetwork] got to. */
enum class OneNetworkStep { NEEDS_ACCESS, ALREADY_ON, NOT_BACK, FAILED }

/** What the user reads for [this] step, after [HeadTrackingStatus.OneWithoutNetwork]'s first line. */
val OneNetworkStep.text: String get() = when (this) {
    OneNetworkStep.NEEDS_ACCESS -> UiText.get("spatial_head_one_net_access", "Allow USB access when Android asks, so Pocket XR can turn it on. If Android doesn't ask, unplug the glasses and plug them in again.")
    OneNetworkStep.ALREADY_ON -> UiText.get("spatial_head_one_net_already_on", "The glasses say it is on, but the phone can't see it. Unplug them and plug them in again.")
    OneNetworkStep.NOT_BACK -> UiText.get("spatial_head_one_net_not_back", "Pocket XR asked the glasses to turn it on, but it hasn't come up. Unplug them and plug them in again.")
    OneNetworkStep.FAILED -> UiText.get("spatial_head_one_net_failed", "Pocket XR couldn't ask the glasses to turn it on. Unplug them and plug them in again.")
}
