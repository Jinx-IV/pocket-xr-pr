package com.hayeco.flipspaces.spatial

import android.content.Context
import android.opengl.GLES30
import android.os.Build
import android.os.PerformanceHintManager
import android.os.Process
import android.os.SystemClock
import com.hayeco.flipspaces.core.spatial.Ai3d
import com.hayeco.flipspaces.core.spatial.DepthMotion
import com.hayeco.flipspaces.core.spatial.DepthRefine
import com.hayeco.flipspaces.core.spatial.DepthSteady
import com.hayeco.flipspaces.core.spatial.ThermalGuard
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue

/**
 * AI 3D's pipeline for one window ([Ai3d]): its picture is drawn small and read back without waiting for the GPU, a thread
 * of its own runs the depth model ([Ai3dModel]), holds its guesses steady ([DepthSteady]) and tidies the map ([DepthRefine]), and [update] puts the map and the motion
 * field ([DepthMotion]) in textures for the window's shader ([GlKit.footprintWarp]).
 *
 * After MUYYUM's fork of Pocket XR (Discussion 456, GPLv3). Everything but the thread is the GL thread's.
 */
internal class WindowDepth(private val context: Context) {
    /** What the shader needs to shift one window's picture. */
    class Shown(val map: Int, val previous: Int, val mix: Float, val motion: Int, val screenDepth: Float, val crop: FloatArray, val rise: Float)

    private class Request(val panelId: Int, val scene: Int, val rgba: ByteArray, val crop: FloatArray, val mark: Pair<FloatArray, FloatArray>)
    private class Result(val panelId: Int, val scene: Int, val map: ByteArray, val screenDepth: Float, val crop: FloatArray, val mark: Pair<FloatArray, FloatArray>)

    // ---- between the two threads ----
    private val queue = ArrayBlockingQueue<Request>(1)
    @Volatile private var latest: Result? = null
    @Volatile private var busy = false
    @Volatile private var thread: Worker? = null

    // ---- the GL thread ----
    private val chain = Chain()
    private val mapRead = Readback(Ai3d.MODEL_W, Ai3d.MODEL_H)
    private val motionRead = Readback(DepthMotion.W, DepthMotion.H)
    private val motionBytes = ByteArray(DepthMotion.W * DepthMotion.H * 4)
    private val motion = DepthMotion()
    private val field = FloatArray(DepthMotion.BLOCKS * 4)
    private val fieldBuffer = ByteBuffer.allocateDirect(field.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val maps = IntArray(2)
    private var motionTex = 0
    private var panel = -1
    private var pendingCrop = floatArrayOf(0f, 0f, 1f, 1f)

    /** The moves up to the picture a map was asked for, null until that frame's own motion sample is in. */
    private var pendingMark: Pair<FloatArray, FloatArray>? = null
    private var pendingScene = 0

    /** Counts the scenes, each window's first one too: a map is only shown on the scene it was made from. */
    private var scene = 0
    private var risingFromMs = 0L
    private var askedAtMs = 0L
    private var changedAtMs = 0L
    private var uploaded: Result? = null
    private var slot = -1
    private var previous = -1
    private var shownAtMs = 0L
    private var fadeMs = 0L
    private var intervalMs = 0L
    private var shown: Shown? = null

    // ---- the log line, every 5 s ----
    private var loggedMs = 0L
    private var motionUs = 0L
    private var held = ""
    private var pictures = 0
    private var frames = 0
    private var size = ""
    private var flatWhy = ""
    private var flatSinceMs = 0L
    private var flatLogged = false

    /**
     * Once a frame, after the windows' pictures are copied: takes in what is ready and asks for what is due. [texture] is
     * window [panelId]'s picture, [fresh] whether it is a new one this frame.
     */
    fun update(panelId: Int, texture: Int, texW: Int, texH: Int, fresh: Boolean, graphics: Boolean, thermal: Int, missShare: Double, nowMs: Long) {
        flatWhy = ""
        frames++
        if (fresh) pictures++
        size = "${texW}x$texH"
        val worker = thread?.takeIf { it.graphics == graphics } ?: run {
            thread?.stopped = true
            thread?.interrupt()
            queue.clear()
            busy = false
            Worker(graphics).also { thread = it; it.start() }
        }
        if (worker.failed || thermal >= ThermalGuard.SEVERE) {
            // The picture goes flat again, and starts over from a new map once the phone has cooled.
            panel = -1
            shown = null
            note(worker, thermal, missShare, null, nowMs)
            return
        }
        if (panelId != panel) {
            panel = panelId
            pendingMark = null
            motion.reset()
            motionRead.drop()
            mapRead.drop()
            newScene()
            changedAtMs = nowMs
        }
        // The motion first: the map's picture was drawn in the same frame as a motion sample, and its moves are counted to there.
        var moved = false
        motionRead.take(motionBytes)?.let {
            val t0 = System.nanoTime()
            moved = motion.sample(motionBytes)
            motionUs = (System.nanoTime() - t0) / 1_000L
            if (motion.change >= DepthMotion.NO_CHANGE) changedAtMs = nowMs
            if (motion.cut) newScene()
        }
        if (!motionRead.pending && mapRead.pending) {
            val mark = pendingMark ?: motion.mark().also {
                pendingMark = it
                pendingScene = scene
            }
            val rgba = ByteArray(Ai3d.MODEL_W * Ai3d.MODEL_H * 4)
            if (mapRead.take(rgba) != null) {
                queue.poll()
                queue.offer(Request(panelId, pendingScene, rgba, pendingCrop, mark))
            }
        }
        latest?.takeIf { it.panelId == panelId && it.scene == scene && it !== uploaded }?.let {
            putMap(it, nowMs)
            moved = true
        }
        if (moved) putMotion()
        val period = Ai3d.periodMs(thermal, missShare, nowMs - changedAtMs)
        note(worker, thermal, missShare, period, nowMs)
        // A new scene's picture is fetched while the model is still on the old one's, so it is next.
        val wantMap = period != null && (!busy || uploaded == null) && !mapRead.pending && queue.isEmpty() && nowMs - askedAtMs >= period
        val wantMotion = fresh && !motionRead.pending
        if ((wantMap && !motionRead.pending) || wantMotion) {
            val crop = Ai3d.fitInside(texW, texH)
            chain.draw(texture, crop)
            motionRead.start(chain.texture, chain.MOTION_LEVEL)
            if (wantMap) {
                pendingCrop = crop
                pendingMark = null
                mapRead.start(chain.texture, chain.MAP_LEVEL)
                askedAtMs = nowMs
            }
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        }
        val r = uploaded
        shown = if (slot < 0 || r == null) null else Shown(
            maps[slot], if (previous >= 0) maps[previous] else maps[slot],
            if (previous >= 0) Ai3d.mix(nowMs - shownAtMs, fadeMs, intervalMs) else 1f,
            motionTex, r.screenDepth, r.crop, Ai3d.rise(nowMs - risingFromMs),
        )
    }

    /** Another picture altogether: flat until it has a map of its own, which is asked for at once. */
    private fun newScene() {
        scene++
        queue.poll()
        slot = -1
        previous = -1
        shown = null
        uploaded = null
        intervalMs = 0L
        askedAtMs = 0L
    }

    /** AI 3D is on but has no window to work on for now, [why]: logged once it has lasted 2 s, so moving about does not fill the log. */
    fun idle(why: String, nowMs: Long) {
        // No old map left on a picture that goes on without one.
        panel = -1
        shown = null
        if (why != flatWhy) {
            flatWhy = why
            flatSinceMs = nowMs
            flatLogged = false
        }
        if (flatLogged || nowMs - flatSinceMs < 2_000L) return
        flatLogged = true
        // The next 5 s line counts from when there is a window again.
        loggedMs = 0L
        Ai3dLog.i(context, "on, but no window has depth: $why")
    }

    /** The map to draw window [panelId] with, null while there is none for it. */
    fun shown(panelId: Int): Shown? = if (panelId == panel) shown else null

    /** AI 3D is off, or has no window to work on: the model leaves memory, the textures stay for next time. */
    fun stop() {
        val t = thread ?: return
        t.stopped = true
        t.interrupt()
        thread = null
        queue.clear()
        busy = false
        latest = null
        panel = -1
        shown = null
        Ai3dLog.i(context, "off: the model is let go")
    }

    /** A new GL context: the old one's names are gone. */
    fun forget() {
        chain.forget()
        mapRead.forget()
        motionRead.forget()
        maps.fill(0)
        motionTex = 0
        panel = -1
        slot = -1
        previous = -1
        uploaded = null
        shown = null
    }

    private fun putMap(r: Result, nowMs: Long) {
        if (uploaded == null) risingFromMs = nowMs
        val to = if (slot == 0) 1 else 0
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        if (maps[to] == 0) {
            maps[to] = newTexture()
            GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_R8, Ai3d.MODEL_W, Ai3d.MODEL_H)
        } else {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, maps[to])
        }
        GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, Ai3d.MODEL_W, Ai3d.MODEL_H, GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, ByteBuffer.wrap(r.map))
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 4)
        previous = slot
        slot = to
        if (uploaded != null) intervalMs = (nowMs - shownAtMs).let { if (intervalMs <= 0L) it else (intervalMs * 3 + it) / 4 }
        shownAtMs = nowMs
        fadeMs = Ai3d.FADE_MS
        uploaded = r
        motion.show(r.mark)
    }

    private fun putMotion() {
        motion.fields(field)
        fieldBuffer.clear()
        fieldBuffer.put(field).flip()
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        if (motionTex == 0) {
            motionTex = newTexture()
            GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RGBA16F, DepthMotion.COLS, DepthMotion.ROWS)
        } else {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, motionTex)
        }
        GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, DepthMotion.COLS, DepthMotion.ROWS, GLES30.GL_RGBA, GLES30.GL_FLOAT, fieldBuffer)
    }

    private fun note(worker: Worker, thermal: Int, missShare: Double, period: Long?, nowMs: Long) {
        val why = if (period != null) "" else if (thermal >= ThermalGuard.SEVERE) "heat" else "a still picture"
        if (why != held) {
            held = why
            Ai3dLog.i(context, if (why.isEmpty()) "making maps again" else "no new maps: $why")
        }
        if (nowMs - loggedMs < 5_000L) return
        val seconds = (nowMs - loggedMs) / 1000.0
        val first = loggedMs == 0L
        loggedMs = nowMs
        val line = worker.takeLine(seconds)
        // Whether a video that looks slow is slow itself: the window's new pictures a second beside the Space's frames.
        val rate = "window %s, %.1f new pictures a second, the Space %.1f frames a second".format(Locale.ROOT, size, pictures / seconds, frames / seconds)
        pictures = 0
        frames = 0
        if (!first) Ai3dLog.i(context, "%s; %s; motion %d us, shift %.1f px; asked every %s ms; the Space misses %.1f %% of its frames, thermal %s".format(Locale.ROOT, line, rate, motionUs, motion.meanShift, period ?: "-", missShare * 100, ThermalGuard.label(thermal)))
    }

    private fun newTexture(): Int {
        val id = IntArray(1)
        GLES30.glGenTextures(1, id, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id[0])
        for ((k, v) in PARAMETERS) GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, k, v)
        return id[0]
    }

    /**
     * The window's picture at twice the model's input, then halved by mipmaps: the model reads one level and the motion the
     * next. Read straight from a 1920 pixel wide picture, most of its pixels would be skipped and fine edges would flicker.
     */
    private inner class Chain {
        val MAP_LEVEL = 1
        val MOTION_LEVEL = 2
        var texture = 0
            private set
        private var fbo = 0

        fun draw(source: Int, crop: FloatArray) {
            if (texture == 0) {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                texture = newTexture()
                GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, MOTION_LEVEL + 1, GLES30.GL_RGBA8, W, H)
                fbo = newFramebuffer(texture, 0)
            }
            val old = IntArray(4)
            GLES30.glGetIntegerv(GLES30.GL_VIEWPORT, old, 0)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
            GLES30.glViewport(0, 0, W, H)
            GLES30.glDisable(GLES30.GL_BLEND)
            val prog = GlKit.footprint
            GLES30.glUseProgram(prog.id)
            GlKit.applyRow(prog, null)
            GLES30.glUniformMatrix4fv(prog.mvp, 1, false, GlKit.FULL_TARGET, 0)
            GLES30.glUniformMatrix4fv(prog.tex, 1, false, Ai3d.cropMatrix(crop), 0)
            GLES30.glUniform4f(prog.tint, 1f, 1f, 1f, 1f)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, source)
            GLES30.glUniform1i(prog.sampler, 0)
            GlKit.drawQuad()
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
            GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
            GLES30.glViewport(old[0], old[1], old[2], old[3])
        }

        fun forget() {
            texture = 0
            fbo = 0
        }
    }

    private fun newFramebuffer(texture: Int, level: Int): Int {
        val id = IntArray(1)
        GLES30.glGenFramebuffers(1, id, 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, id[0])
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, texture, level)
        return id[0]
    }

    /** One picture on its way from the GPU: taken only once its fence says it is there, so the Space never waits for it. */
    private inner class Readback(private val w: Int, private val h: Int) {
        private var fbo = 0
        private var buffer = 0
        private var fence = 0L
        val pending: Boolean get() = fence != 0L

        fun start(texture: Int, level: Int) {
            if (fbo == 0) {
                fbo = newFramebuffer(texture, level)
                val id = IntArray(1)
                GLES30.glGenBuffers(1, id, 0)
                buffer = id[0]
                GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, buffer)
                GLES30.glBufferData(GLES30.GL_PIXEL_PACK_BUFFER, w * h * 4, null, GLES30.GL_STREAM_READ)
            }
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
            GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, buffer)
            GLES30.glReadPixels(0, 0, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, 0)
            GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0)
            fence = GLES30.glFenceSync(GLES30.GL_SYNC_GPU_COMMANDS_COMPLETE, 0)
        }

        /** The picture into [into], or null while it is not there yet. */
        fun take(into: ByteArray): ByteArray? {
            if (fence == 0L) return null
            val state = GLES30.glClientWaitSync(fence, 0, 0L)
            if (state == GLES30.GL_TIMEOUT_EXPIRED) return null
            drop()
            if (state == GLES30.GL_WAIT_FAILED) return null
            GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, buffer)
            val bytes = GLES30.glMapBufferRange(GLES30.GL_PIXEL_PACK_BUFFER, 0, w * h * 4, GLES30.GL_MAP_READ_BIT) as? ByteBuffer
            bytes?.get(into, 0, w * h * 4)
            if (bytes != null) GLES30.glUnmapBuffer(GLES30.GL_PIXEL_PACK_BUFFER)
            GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0)
            return if (bytes != null) into else null
        }

        fun drop() {
            if (fence != 0L) GLES30.glDeleteSync(fence)
            fence = 0L
        }

        fun forget() {
            fbo = 0
            buffer = 0
            fence = 0L
        }
    }

    /** The model's thread, one for as long as AI 3D is on. */
    private inner class Worker(val graphics: Boolean) : Thread("space-ai-3d") {
        @Volatile var stopped = false

        /** Neither chip runs the model on this phone. */
        @Volatile var failed = false
            private set
        private var made = 0
        private var flat = 0
        private var modelMs = 0L
        private var refineMs = 0L
        private var worstMs = 0L
        private var engine = "the model is loading"

        @Synchronized fun takeLine(seconds: Double): String {
            val n = made + flat
            val s = if (n == 0) "$engine; no map" else "%s; %.1f maps a second, model %d ms (worst %d), refine %d ms, %d with no depth in them, %d cuts, each map %.1f %% unlike the last, the surface's depth moved %.1f %%".format(Locale.ROOT, engine, n / seconds, modelMs / n, worstMs, refineMs / n, flat, cuts, change * 100 / n, slid * 100)
            made = 0
            flat = 0
            modelMs = 0L
            refineMs = 0L
            worstMs = 0L
            cuts = 0
            change = 0f
            slid = 0f
            return s
        }

        private var cuts = 0
        private var change = 0f
        private var slid = 0f

        /** How much the depth moved from one map to the next, for the log line: what a watcher sees as the picture adjusting. */
        @Synchronized private fun moves(cut: Boolean, difference: Float, slide: Float) {
            if (cut) cuts++
            change += difference
            slid += kotlin.math.abs(slide)
        }

        @Synchronized private fun count(ok: Boolean, model: Long, refine: Long) {
            if (ok) made++ else flat++
            modelMs += model
            refineMs += refine
            worstMs = maxOf(worstMs, model)
        }

        private fun open(onGraphics: Boolean): Ai3dModel {
            // Before it starts: if a driver takes the app down, this is the last line.
            Ai3dLog.i(context, "loading the model on the ${if (onGraphics) "graphics chip" else "processor"}")
            val m = Ai3dModel.open(context, onGraphics)
            synchronized(this) { engine = m.engine }
            Ai3dLog.i(context, "the model runs on the ${m.engine}, loaded in ${m.loadMs} ms")
            return m
        }

        /**
         * While the graphics chip has the model the processor's cores slow down, and tidying the map took 39 ms instead of 10
         * (Flip 7, 23 Dec 2026). This tells the phone how long it should take. Null where the phone has no such hints.
         */
        private fun hints(): PerformanceHintManager.Session? {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
            val session = runCatching {
                context.getSystemService(PerformanceHintManager::class.java)?.createHintSession(intArrayOf(Process.myTid()), REFINE_NS)
            }.getOrNull()
            Ai3dLog.i(context, if (session != null) "speed hints on for the map's tidying" else "no speed hints on this phone")
            return session
        }

        override fun run() {
            var model: Ai3dModel? = null
            var hints: PerformanceHintManager.Session? = null
            try {
                model = try {
                    open(graphics)
                } catch (t: Throwable) {
                    if (!graphics) throw t
                    Ai3dLog.w(context, "the graphics chip did not take the model (${t.javaClass.simpleName}: ${t.message}); the processor runs it")
                    open(false)
                }
                var onGraphics = graphics && model.engine == "graphics chip"
                if (onGraphics) hints = hints()
                val steady = DepthSteady(Ai3d.MODEL_W, Ai3d.MODEL_H)
                val refine = DepthRefine(Ai3d.MODEL_W, Ai3d.MODEL_H)
                val rgb = IntArray(Ai3d.MODEL_W * Ai3d.MODEL_H)
                var last: ByteArray? = null
                var lastScene = -1
                var depth = 0.5f
                while (!stopped) {
                    val r = queue.take()
                    busy = true
                    try {
                        upright(r.rgba, rgb)
                        val t0 = SystemClock.uptimeMillis()
                        val raw = try {
                            model!!.run(rgb)
                        } catch (t: Throwable) {
                            if (!onGraphics) throw t
                            Ai3dLog.w(context, "the graphics chip stopped running the model (${t.message}); the processor runs it")
                            model?.close()
                            model = null
                            onGraphics = false
                            model = open(false)
                            continue
                        }
                        val t1 = SystemClock.uptimeMillis()
                        val tidyFrom = System.nanoTime()
                        if (r.scene != lastScene) {
                            steady.reset()
                            last = null
                            lastScene = r.scene
                        }
                        val held = steady.next(raw, rgb)
                        if (steady.cut) refine.reset()
                        val map = refine.map(held, rgb, r.crop)
                        if (onGraphics && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            runCatching { hints?.reportActualWorkDuration(System.nanoTime() - tidyFrom) }
                        }
                        count(map != null, t1 - t0, SystemClock.uptimeMillis() - t1)
                        if (map == null) continue
                        val before = last
                        val cut = steady.cut || before == null
                        val now = Ai3d.screenDepth(map, Ai3d.MODEL_W, Ai3d.MODEL_H, r.crop)
                        val slide = if (cut) 0f else (now - depth) * Ai3d.SCREEN_LEAN
                        depth = if (cut) now else depth + slide
                        moves(cut, if (cut || before == null) 0f else Ai3d.difference(map, before), slide)
                        last = map
                        if (!stopped) latest = Result(r.panelId, r.scene, flipped(map), depth, r.crop, r.mark)
                    } finally {
                        if (!stopped) busy = false
                    }
                }
            } catch (_: InterruptedException) {
                // Switched off, or to the other engine.
            } catch (t: Throwable) {
                failed = true
                synchronized(this) { engine = "stopped: ${t.message}" }
                Ai3dLog.w(context, "AI 3D cannot run on this phone: ${t.javaClass.simpleName}: ${t.message}")
            } finally {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) runCatching { hints?.close() }
                model?.close()
            }
        }
    }

    companion object {
        private const val REFINE_NS = 10_000_000L
        private const val W = Ai3d.MODEL_W * 2
        private const val H = Ai3d.MODEL_H * 2

        private val PARAMETERS = listOf(
            GLES30.GL_TEXTURE_MIN_FILTER to GLES30.GL_LINEAR,
            GLES30.GL_TEXTURE_MAG_FILTER to GLES30.GL_LINEAR,
            GLES30.GL_TEXTURE_WRAP_S to GLES30.GL_CLAMP_TO_EDGE,
            GLES30.GL_TEXTURE_WRAP_T to GLES30.GL_CLAMP_TO_EDGE,
        )

        /** GL's rows (bottom first) as the model wants them, top first. */
        internal fun upright(rgba: ByteArray, rgb: IntArray, w: Int = Ai3d.MODEL_W, h: Int = Ai3d.MODEL_H) {
            for (y in 0 until h) for (x in 0 until w) {
                val o = ((h - 1 - y) * w + x) * 4
                rgb[y * w + x] = ((rgba[o].toInt() and 0xFF) shl 16) or ((rgba[o + 1].toInt() and 0xFF) shl 8) or (rgba[o + 2].toInt() and 0xFF)
            }
        }

        internal fun flipped(map: ByteArray, w: Int = Ai3d.MODEL_W, h: Int = Ai3d.MODEL_H): ByteArray {
            val out = ByteArray(map.size)
            for (y in 0 until h) System.arraycopy(map, y * w, out, (h - 1 - y) * w, w)
            return out
        }
    }
}
