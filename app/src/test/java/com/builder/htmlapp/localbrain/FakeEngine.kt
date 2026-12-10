package com.builder.htmlapp.localbrain

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class FakeEngine(
    private val failLoad: Throwable? = null,
    private val reply: String = "hello from fake gemma",
    private val failGenerate: Throwable? = null,
    /** What lastStats reports: evaluated, kept, trimmed, inContext, nCtx. Null means "no counters". */
    private val stats: IntArray? = null
) : LlmEngine {
    var loads = 0
    var closes = 0
    var generates = 0
    override fun load(modelPath: String, cacheDir: String?, maxTokens: Int?) { loads++; failLoad?.let { throw it } }
    override fun generate(system: String?, prompt: String, timeoutMs: Long, onChunk: (String) -> Unit): String {
        generates++
        failGenerate?.let { throw it }
        reply.split(" ").forEachIndexed { i, w -> onChunk(if (i == 0) w else " $w") }
        return reply
    }
    override fun close() { closes++ }
    override fun lastStats(): IntArray? = stats
}

object TestModel {
    /** A sparse file with a valid LiteRT-LM header, sized above the minimum. */
    fun valid(dir: File, name: String = "gemma.litertlm", size: Long = 60L * 1024 * 1024): File {
        val f = File(dir, name)
        java.io.RandomAccessFile(f, "rw").use { r ->
            val b = ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN)
            b.put("LITERTLM".toByteArray()); b.putInt(1); b.putInt(0); b.putInt(0); b.putInt(0); b.putLong(1024L)
            r.write(b.array()); r.setLength(size)
        }
        return f
    }
}
