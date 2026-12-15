package com.hayeco.flipspaces.core.spatial

/**
 * 1.6.94: the XREAL Air family's factory calibration, the JSON the glasses keep for their IMU, read over the IMU's own
 * HID interface before its stream starts.
 *
 * Why: an Air 2 user found Pocket XR's 3DoF "quite a lot shaky" next to XREAL's own app. Every open driver for these
 * glasses reads this file and applies its gyro bias, gyro scale and the gyro's rotation (`accel_q_gyro`) before fusion;
 * Pocket XR read only the stream. The One family and the Aura send theirs over the network link instead
 * ([FactoryCalibration]), which Pocket XR already uses.
 *
 * The read, as the open drivers describe it (nrealAirLinuxDriver, ar-drivers-rs, both MIT; behaviour only, no code
 * taken): stop the stream (0x19, 0), ask the length (0x14: a u32 in the answer's data), then ask segments (0x15, no
 * data) and append each answer's data until the length is reached, then start the stream again. An answer has the
 * command's framing: 0xAA, CRC32, a u16 length (data + 3), the id, the data. Stream reports start 0x01 0x02 and are
 * skipped.
 *
 * This first step only reads, keeps and logs the file. Which of the sensor's axes each JSON value belongs to is not
 * settled (the two drivers disagree), so nothing is applied until an Air owner's log shows the file's gyro bias next to
 * the bias Pocket XR measures lying still.
 */
object AirCalibration {
    const val CMD_LENGTH = 0x14
    const val CMD_SEGMENT = 0x15

    /** A file larger than this is taken as a bad answer (the Air's is tens of KB; the Aura's about 225 KB). */
    const val MAX_BYTES = 1 shl 20

    /** The answer in [packet]: its id and data, or null when it is not a command answer. */
    fun answer(packet: ByteArray, size: Int = packet.size): Pair<Int, ByteArray>? {
        if (size < 8 || (packet[0].toInt() and 0xFF) != AirImuProtocol.COMMAND_HEAD) return null
        val length = (packet[5].toInt() and 0xFF) or ((packet[6].toInt() and 0xFF) shl 8)
        if (length < 3) return null
        val n = minOf(length - 3, size - 8)
        return (packet[7].toInt() and 0xFF) to packet.copyOfRange(8, 8 + n)
    }

    /** The length in a 0x14 answer's [data], or null when it is not a plausible one. */
    fun length(data: ByteArray): Int? {
        if (data.size < 4) return null
        val v = (data[0].toLong() and 0xFF) or ((data[1].toLong() and 0xFF) shl 8) or
            ((data[2].toLong() and 0xFF) shl 16) or ((data[3].toLong() and 0xFF) shl 24)
        return v.takeIf { it in 1..MAX_BYTES }?.toInt()
    }

    /** The glasses' side of the read: write a 64 byte command, read one packet into a buffer (bytes read, <= 0 none). */
    interface Port {
        fun send(packet: ByteArray): Boolean
        fun read(buf: ByteArray): Int
    }

    /** How a read went: the file's text, or why there is none. */
    data class Result(val json: String?, val why: String)

    /**
     * Reads the file through [port]. [readsPerAnswer] bounds the packets waited through for one answer (stream reports
     * still in flight, timeouts). Never throws: a failure comes back as a [Result] with no text, and the caller starts
     * the stream as before.
     */
    fun read(port: Port, readsPerAnswer: Int = 64): Result {
        val buf = ByteArray(AirImuProtocol.PACKET_BYTES)
        fun ask(id: Int): ByteArray? {
            if (!port.send(AirImuProtocol.command(id))) return null
            repeat(readsPerAnswer) {
                val n = port.read(buf)
                if (n > 0) answer(buf, n)?.let { (got, data) -> if (got == id) return data }
            }
            return null
        }
        return try {
            port.send(AirImuProtocol.streamCommand(on = false))
            val total = ask(CMD_LENGTH)?.let(::length) ?: return Result(null, "no length answer to 0x14")
            val out = java.io.ByteArrayOutputStream(total)
            while (out.size() < total) {
                val data = ask(CMD_SEGMENT) ?: return Result(null, "no answer to 0x15 after ${out.size()} of $total bytes")
                if (data.isEmpty()) return Result(null, "an empty segment after ${out.size()} of $total bytes")
                out.write(data, 0, minOf(data.size, total - out.size()))
            }
            val text = String(out.toByteArray(), Charsets.UTF_8).trimEnd('\u0000')
            Result(text, "read $total bytes")
        } catch (e: Exception) {
            Result(null, "${e.javaClass.simpleName}: ${e.message}")
        }
    }

    /**
     * One line for the log with the IMU values the open drivers apply, as the file gives them (its own axes and units:
     * gyro bias in rad/s, accel bias in m/s2, quaternions x, y, z, w), or why there are none.
     */
    fun summary(json: String): String {
        val root = runCatching { JsonLite.parse(json) }.getOrNull() as? Map<*, *> ?: return "not JSON (${json.length} chars)"
        val imu = (root["IMU"] as? Map<*, *>)?.get("device_1") as? Map<*, *> ?: return "no IMU.device_1 (${json.length} chars)"
        fun nums(key: String): String = (imu[key] as? List<*>)?.mapNotNull { (it as? Number)?.toDouble() }
            ?.joinToString(", ", "[", "]") { "%.6f".format(java.util.Locale.ROOT, it) } ?: "none"
        return listOf("gyro_bias", "scale_gyro", "accel_q_gyro", "accel_bias", "scale_accel", "gyro_q_mag")
            .joinToString("; ") { "$it ${nums(it)}" } + " (${json.length} chars)"
    }
}
