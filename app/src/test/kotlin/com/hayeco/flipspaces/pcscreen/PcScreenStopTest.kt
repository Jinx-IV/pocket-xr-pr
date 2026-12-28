package com.hayeco.flipspaces.pcscreen

import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaFormat
import android.view.Surface
import com.limelight.binding.audio.AndroidAudioRenderer
import com.limelight.nvstream.jni.MoonBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowMediaCodec

/** A stream ending while its last picture or sound is still arriving (Play's crash reports, Dec 2026). */
@RunWith(RobolectricTestRunner::class)
class PcScreenStopTest {
    private val codecField = PcScreenDecoder::class.java.getDeclaredField("codec").apply { isAccessible = true }

    /** Robolectric's codec keeps its buffers after a stop, a phone's frees them: the stop itself is what to look for. */
    @Implements(MediaCodec::class)
    class StopSeen : ShadowMediaCodec() {
        @Implementation protected fun native_stop() { stopped = true }

        companion object { var stopped = false }
    }

    @Config(shadows = [StopSeen::class])
    @Test fun theCodecOutlivesStopSoABufferInUseStaysValid() {
        StopSeen.stopped = false
        val decoder = PcScreenDecoder(Surface(SurfaceTexture(0)))
        val codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        codec.configure(MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, 1920, 1080), null, null, 0)
        codecField.set(decoder, codec)
        decoder.start()
        // The receive thread has its input buffer when moonlight-common-c calls stop.
        val index = codec.dequeueInputBuffer(100_000)
        assertTrue(index >= 0)

        decoder.stop()
        assertFalse("the buffer is still the receive thread's after stop", StopSeen.stopped)
        assertEquals("a picture after stop is dropped", MoonBridge.DR_OK, picture(decoder))

        decoder.cleanup()
        assertTrue(StopSeen.stopped)
        assertNull(codecField.get(decoder))
        assertEquals(MoonBridge.DR_NEED_IDR, picture(decoder))
    }

    @Test fun soundWithNoTrackIsDropped() {
        val audio = AndroidAudioRenderer(RuntimeEnvironment.getApplication(), false)
        audio.playDecodedAudio(ShortArray(480))
        audio.cleanup()
    }

    private fun picture(d: PcScreenDecoder) =
        d.submitDecodeUnit(ByteArray(16), 16, MoonBridge.BUFFER_TYPE_PICDATA, 1, MoonBridge.FRAME_TYPE_PFRAME, 0.toChar(), 0, 0)
}
