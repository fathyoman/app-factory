package com.builder.htmlapp.engine

import com.builder.htmlapp.localbrain.HeavyModelSlot
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class JniLlamaEngineTest {
    private class ThrowingNative : JniLlamaEngine.NativeBridge {
        override fun available() = true
        override fun init(path: String, nCtx: Int, threads: Int): Long {
            throw IllegalStateException("native allocation failed")
        }
        override fun generate(handle: Long, prompt: String, maxTokens: Int): ByteArray? = null
        override fun stats(handle: Long): IntArray? = null
        override fun free(handle: Long) {}
    }

    @Test
    fun nativeInitExceptionReleasesTheHeavyModelSlot() {
        val file = File.createTempFile("nova-model", ".gguf")
        val owner = "jni-init-failure-test"
        val verifier = "jni-init-failure-verifier"
        val engine = JniLlamaEngine(file, 2048, 2, ThrowingNative()) { true }
        engine.bindSlot(owner)
        try {
            try {
                engine.preload()
                throw AssertionError("preload should fail when native init throws")
            } catch (expected: IllegalStateException) {
                assertTrue(expected.message.orEmpty().contains("native allocation failed"))
            }
            /* Check before close(): close() is also a cleanup path and must not hide a leaked init reservation. */
            assertTrue("slot should be free immediately after native init throws", HeavyModelSlot.process.tryReserve(verifier, "test"))
            HeavyModelSlot.process.release(verifier)
        } finally {
            engine.close()
            file.delete()
        }
    }
}
