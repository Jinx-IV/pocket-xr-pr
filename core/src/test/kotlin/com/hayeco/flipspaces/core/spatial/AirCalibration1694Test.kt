package com.hayeco.flipspaces.core.spatial

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AirCalibration1694Test {
    /** Glasses that answer 0x14 and 0x15 the way the open drivers describe, with stream reports in between. */
    private class FakeGlasses(file: String, private val segment: Int = 56, private val noise: Int = 2) : AirCalibration.Port {
        private val bytes = file.toByteArray()
        private var pos = 0
        private val queue = ArrayDeque<ByteArray>()
        val sent = mutableListOf<Int>()
        var streaming = true

        override fun send(packet: ByteArray): Boolean {
            val id = packet[7].toInt() and 0xFF
            sent += id
            when (id) {
                AirImuProtocol.CMD_IMU_STREAM -> streaming = packet[8].toInt() == 1
                AirCalibration.CMD_LENGTH -> reply(id, byteArrayOf(bytes.size.toByte(), (bytes.size ushr 8).toByte(), (bytes.size ushr 16).toByte(), 0))
                AirCalibration.CMD_SEGMENT -> {
                    val n = minOf(segment, bytes.size - pos)
                    reply(id, bytes.copyOfRange(pos, pos + n)); pos += n
                }
            }
            return true
        }

        private fun reply(id: Int, data: ByteArray) {
            repeat(noise) { queue += AirImuEncoder.report(0L, Vec3.ZERO, Vec3(0f, 0f, 1f)) }
            queue += AirImuProtocol.command(id, data)
        }

        override fun read(buf: ByteArray): Int {
            val p = queue.removeFirstOrNull() ?: return 0
            p.copyInto(buf); return p.size
        }
    }

    private val file = """{"IMU":{"device_1":{"gyro_bias":[0.001,-0.002,0.0005],"scale_gyro":[1.001,0.999,1.0],""" +
        """"accel_q_gyro":[0.0,0.0,0.0,1.0],"accel_bias":[0.01,0.02,0.03]}},"display":{"resolution":[1920,1080]}}"""

    @Test fun `reads the whole file across segments, skipping stream reports`() {
        val g = FakeGlasses(file)
        val r = AirCalibration.read(g)
        assertEquals(file, r.json)
        assertEquals(AirImuProtocol.CMD_IMU_STREAM, g.sent.first())
        assertTrue(!g.streaming)
    }

    @Test fun `no answer gives a reason, not an exception`() {
        val silent = object : AirCalibration.Port {
            override fun send(packet: ByteArray) = true
            override fun read(buf: ByteArray) = 0
        }
        val r = AirCalibration.read(silent, readsPerAnswer = 3)
        assertNull(r.json)
        assertEquals("no length answer to 0x14", r.why)
    }

    @Test fun `summary lists the values the open drivers apply`() {
        val s = AirCalibration.summary(file)
        assertTrue(s, s.contains("gyro_bias [0.001000, -0.002000, 0.000500]"))
        assertTrue(s, s.contains("scale_gyro [1.001000, 0.999000, 1.000000]"))
        assertTrue(s, s.contains("gyro_q_mag none"))
    }

    @Test fun `an implausible length is refused`() {
        assertNull(AirCalibration.length(byteArrayOf(0, 0, 0, 0)))
        assertNull(AirCalibration.length(byteArrayOf(0, 0, 0, 0x10)))
        assertEquals(300, AirCalibration.length(byteArrayOf(0x2C, 1, 0, 0)))
    }
}
