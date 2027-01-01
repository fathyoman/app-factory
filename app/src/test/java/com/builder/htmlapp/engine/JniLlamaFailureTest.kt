package com.builder.htmlapp.engine

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class JniLlamaFailureTest {
    private class Native : JniLlamaEngine.NativeBridge {
        var available = true
        var handle = 7L
        var reply: ByteArray? = "ok".toByteArray()
        var inits = 0
        var generates = 0
        var frees = 0
        override fun available() = available
        override fun init(path: String, nCtx: Int, threads: Int, threadsBatch: Int): Long { inits++; return handle }
        override fun generate(handle: Long, prompt: String, maxTokens: Int): ByteArray? { generates++; return reply }
        /** What nativeStats would answer. Null means the fake has no counters, like a failed call. */
        var stats: IntArray? = null
        var missingTemplateEntry = false
        override fun applyChatTemplate(handle: Long, system: String, user: String): ByteArray? {
            if (missingTemplateEntry) throw UnsatisfiedLinkError("nativeApplyChatTemplate missing")
            return "<model-template>".toByteArray()
        }
        override fun stats(handle: Long) = stats
        override fun free(handle: Long) { frees++ }
    }
    private fun file() = File.createTempFile("nova-fixture", ".gguf").apply { writeText("hello") }
    private fun fails(expected: String, block: () -> Unit) {
        try { block(); fail("expected failure") }
        catch (e: IllegalStateException) { assertTrue(e.message.orEmpty().contains(expected)) }
    }

    @Test fun missingFileNeverCallsNativeInit() {
        val f = file(); f.delete()
        val n = Native()
        val engine = JniLlamaEngine(f, 128, 1, n, { true })
        assertFalse(engine.isAvailable())
        fails("not available") { engine.generate("fixture", 16) }
        assertEquals(0, n.inits); assertEquals(0, n.generates)
    }

    @Test fun unavailableLibraryNeverCallsNativeInit() {
        val f = file()
        try {
            val n = Native().apply { available = false }
            fails("not available") { JniLlamaEngine(f, 128, 1, n, { true }).generate("fixture", 16) }
            assertEquals(0, n.inits)
        } finally { f.delete() }
    }

    @Test fun wrongHashNeverReachesNativeInit() {
        val f = file()
        try {
            val n = Native()
            val engine = JniLlamaEngine(f, 128, 1, n, { LlamaModel.verify(it, 5, "0".repeat(64)) })
            fails("verification failed") { engine.generate("fixture", 16) }
            assertEquals(0, n.inits); assertEquals(0, n.generates)
        } finally { f.delete() }
    }

    @Test fun zeroNativeHandleNeverGeneratesOrFrees() {
        val f = file()
        try {
            val n = Native().apply { handle = 0 }
            val engine = JniLlamaEngine(f, 128, 1, n, { true })
            fails("load failed") { engine.generate("fixture", 16) }
            engine.close()
            assertEquals(1, n.inits); assertEquals(0, n.generates); assertEquals(0, n.frees)
        } finally { f.delete() }
    }

    @Test fun anOlderBundledLibraryWithoutTheTemplateEntryFallsBackWithoutCrashing() {
        val f = file()
        try {
            val n = Native().apply { missingTemplateEntry = true }
            val engine = JniLlamaEngine(f, 128, 1, n, { true })
            assertNull(engine.formatChat("system", "user"))
            assertEquals(1, n.inits)
            engine.close()
            assertEquals(1, n.frees)
        } finally { f.delete() }
    }

    @Test fun nullGenerationFailsClearlyAndCloseIsIdempotent() {
        val f = file()
        try {
            val n = Native().apply { reply = null }
            val engine = JniLlamaEngine(f, 128, 1, n, { true })
            fails("generation failed") { engine.generate("fixture", 16) }
            engine.close(); engine.close()
            assertEquals(1, n.frees)
        } finally { f.delete() }
    }

    @Test fun successfulHandleIsReusedUntilClose() {
        val f = file()
        try {
            val n = Native(); var checks = 0
            val engine = JniLlamaEngine(f, 128, 1, n, { checks++; true })
            assertEquals("ok", engine.generate("fixture", 16))
            assertEquals("ok", engine.generate("fixture", 16))
            assertEquals(1, n.inits); assertEquals(1, checks)
            engine.close()
            assertEquals("ok", engine.generate("fixture", 16))
            assertEquals(2, n.inits); assertEquals(2, checks)
            engine.close()
        } finally { f.delete() }
    }
}
