package com.hayeco.flipspaces.spatial

import android.content.Context
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.TensorBuffer
import com.hayeco.flipspaces.core.spatial.Ai3d
import java.io.Closeable

/**
 * AI 3D's depth model (Depth-Anything-V2-Small, Apache 2.0) through LiteRT, on the phone's graphics chip or its processor.
 * On the graphics chip it asks for low priority, so the Space's own frames go first where the driver honours it.
 *
 * One thread at a time. Anything the phone cannot run is thrown from [open] or [run].
 */
internal class Ai3dModel private constructor(private val model: CompiledModel, val engine: String, val loadMs: Long) : Closeable {
    private val input: List<TensorBuffer> = model.createInputBuffers()
    private val output: List<TensorBuffer> = model.createOutputBuffers()
    private val floats = FloatArray(Ai3d.MODEL_W * Ai3d.MODEL_H * 3)

    /** The depth of [rgb] (the model's size, top row first), larger is nearer. */
    fun run(rgb: IntArray): FloatArray {
        var o = 0
        for (c in rgb) {
            floats[o++] = (((c shr 16) and 0xFF) / 255f - 0.485f) / 0.229f
            floats[o++] = (((c shr 8) and 0xFF) / 255f - 0.456f) / 0.224f
            floats[o++] = ((c and 0xFF) / 255f - 0.406f) / 0.225f
        }
        input[0].writeFloat(floats)
        model.run(input, output)
        return output[0].readFloat()
    }

    override fun close() {
        input.forEach { runCatching { it.close() } }
        output.forEach { runCatching { it.close() } }
        runCatching { model.close() }
    }

    companion object {
        /** Whether this build carries the model: only builds made with it do (docs/AI-3D.md). Read once. */
        fun present(context: Context): Boolean = present ?: runCatching {
            context.assets.open(Ai3d.MODEL_FILE).close()
        }.isSuccess.also { present = it }

        @Volatile private var present: Boolean? = null

        fun open(context: Context, graphics: Boolean): Ai3dModel {
            val t0 = System.nanoTime()
            val options = CompiledModel.Options(if (graphics) Accelerator.GPU else Accelerator.CPU)
            if (graphics) {
                options.gpuOptions = CompiledModel.GpuOptions(priority = CompiledModel.GpuOptions.Priority.LOW)
            } else {
                options.cpuOptions = CompiledModel.CpuOptions(numThreads = 4)
            }
            val model = CompiledModel.create(context.assets, Ai3d.MODEL_FILE, options)
            return Ai3dModel(model, if (graphics) "graphics chip" else "processor", (System.nanoTime() - t0) / 1_000_000L)
        }
    }
}
