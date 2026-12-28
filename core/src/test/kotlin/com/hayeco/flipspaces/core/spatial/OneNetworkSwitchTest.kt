package com.hayeco.flipspaces.core.spatial

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.9.8: a Pixel 9 Pro's XREAL One listed only HID and audio, no NCM or ECM (Reddit, 10 December 2026). */
class OneNetworkSwitchTest {
    private val hid = UsbInterfaceInfo(UsbInterfaceInfo.USB_CLASS_HID)
    private val ncm = UsbInterfaceInfo(UsbInterfaceInfo.USB_CLASS_CDC, UsbInterfaceInfo.CDC_SUBCLASS_NCM)
    private val ecm = UsbInterfaceInfo(UsbInterfaceInfo.USB_CLASS_CDC, UsbInterfaceInfo.CDC_SUBCLASS_ECM)
    private val audio = UsbInterfaceInfo(UsbInterfaceInfo.USB_CLASS_AUDIO, 1)

    private fun usb(product: Int, vararg i: UsbInterfaceInfo) = GlassesReport.Usb(0x3318, product, "XREAL", emptyList(), i.toList())

    @Test fun theTestersOneIsFoundAndAWorkingOneIsNot() {
        val pixel = usb(0x0438, hid, audio, audio, audio, hid)
        assertEquals(pixel, OneNetworkSwitch.glassesWithoutNetwork(listOf(pixel)))
        assertNull(OneNetworkSwitch.glassesWithoutNetwork(listOf(usb(0x0438, hid, ncm, ecm, audio))))
        assertNull(OneNetworkSwitch.glassesWithoutNetwork(listOf(usb(0x0438, hid, ecm))))
    }

    @Test fun neverTheAuraNorTheAirFamilyNorAnotherVendor() {
        assertNull(OneNetworkSwitch.glassesWithoutNetwork(listOf(usb(0x043A, hid, audio))))
        assertNull(OneNetworkSwitch.glassesWithoutNetwork(listOf(usb(0x0424, hid, audio))))
        assertNull(OneNetworkSwitch.glassesWithoutNetwork(listOf(GlassesReport.Usb(0x35CA, 0x0438, "x", emptyList(), listOf(hid)))))
        for (pid in listOf(0x0435, 0x0436, 0x0437, 0x043D, 0x043E)) {
            assertNotNull("%04X".format(pid), OneNetworkSwitch.glassesWithoutNetwork(listOf(usb(pid, hid, audio))))
        }
    }

    @Test fun theSetIsTheEyeSetWithoutTheCamera() {
        assertArrayEquals(byteArrayOf(0x45, 0x00, 0x01, 0x00), XrealHidControl.networkOnPayload())
        val c = XrealHidControl.usbConfig(XrealHidControl.networkOnPayload())!!
        assertEquals(1, c["ncm"]); assertEquals(1, c["ecm"]); assertEquals(1, c["hid_ctrl"]); assertEquals(1, c["enable"])
        assertEquals(0, c["uvc0"]); assertEquals(0, c["uac"]); assertEquals(0, c["mtp"])
        val f = XrealHidControl.networkOn(7, 0x3318, 0x0438)
        assertEquals(XrealHidControl.FRAME_BYTES, f.size)
        val r = XrealHidControl.parse(f, f.size)!!
        assertEquals(XrealHidControl.SET_USB_CONFIG, r.command)
        assertEquals(7, r.requestId)
    }

    @Test(expected = IllegalArgumentException::class)
    fun theAuraNeverGetsTheSet() {
        XrealHidControl.networkOn(1, 0x3318, 0x043A)
    }

    @Test fun sentOnlyWhenNcmOrEcmIsNotOn() {
        assertEquals(OneNetworkSwitch.Decision.SEND, OneNetworkSwitch.decide(null))
        assertEquals(OneNetworkSwitch.Decision.SEND, OneNetworkSwitch.decide(mapOf("ncm" to 2, "ecm" to 2)))
        assertEquals(OneNetworkSwitch.Decision.SEND, OneNetworkSwitch.decide(mapOf("ncm" to 1, "ecm" to 2)))
        assertEquals(OneNetworkSwitch.Decision.SEND, OneNetworkSwitch.decide(mapOf("ncm" to 0, "ecm" to 1)))
        assertEquals(OneNetworkSwitch.Decision.ALREADY_ON, OneNetworkSwitch.decide(mapOf("ncm" to 1, "ecm" to 1)))
    }

    /** The tester's 28 December log: a try that worked, unplugged 13 s later, plugged in again 19 s after the try. */
    @Test fun aPlugInSoonAfterATryThatWorkedIsAskedAgain() {
        val t = OneNetworkTries()
        assertTrue(t.mayTry(0))
        t.begin(0)
        t.attached() // the glasses' own return
        t.end(networkCame = true)
        t.attached()
        assertTrue(t.mayTry(19_000))
    }

    @Test fun anUnheardPlugInAfterATryThatWorkedIsAskedAgainToo() {
        val t = OneNetworkTries()
        t.begin(0)
        t.end(networkCame = true)
        assertTrue(t.mayTry(19_000))
    }

    @Test fun glassesThatComeBackWithoutANetworkAreNotAskedInALoop() {
        val t = OneNetworkTries()
        t.begin(0)
        t.attached() // the glasses' own return, not a plug-in
        t.end(networkCame = false)
        assertFalse(t.mayTry(11_000))
        assertFalse(t.mayTry(OneNetworkTries.COOLDOWN_MS - 1))
        assertTrue(t.mayTry(OneNetworkTries.COOLDOWN_MS))
        t.attached()
        assertTrue(t.mayTry(30_000))
    }

    @Test fun glassesThatKeepDroppingOffUsbAreLeftAloneForAWhile() {
        val t = OneNetworkTries()
        repeat(OneNetworkTries.BURST_TRIES) { n ->
            assertTrue(t.mayTry(n * 5_000L))
            t.begin(n * 5_000L)
            t.end(networkCame = true)
            t.attached()
        }
        assertFalse(t.mayTry(20_000))
        assertTrue(t.mayTry(OneNetworkTries.BURST_MS))
    }

    @Test fun theStatusNoLongerBlamesAndroid() {
        for (step in OneNetworkStep.entries) {
            val s = HeadTrackingStatus.OneWithoutNetwork(step)
            assertTrue(s.summary, s.summary.contains("USB network is off"))
            assertFalse(s.summary, s.summary.contains("may not have brought up"))
            assertFalse(s.tracking)
        }
        assertTrue(HeadTrackingStatus.OneWithoutNetwork(OneNetworkStep.NEEDS_ACCESS).summary.contains("Allow USB access"))
    }
}
