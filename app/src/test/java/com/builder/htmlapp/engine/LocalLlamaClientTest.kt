package com.fathyoman.appfactory

import com.builder.htmlapp.engine.*
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class LocalLlamaClientTest {
    private class Fake(var ok: Boolean = true, var reply: String = "tap 3<|im_end|>junk") : LlamaEngine {
        var lastPrompt = ""; var lastMax = 0
        override fun isAvailable() = ok
        override fun generate(prompt: String, maxTokens: Int): String { lastPrompt = prompt; lastMax = maxTokens; return reply }
    }

    @Test fun buildsChatMlAndCutsAtEndToken() {
        val f = Fake(); val c = LocalLlamaClient(f)
        assertEquals("tap 3", c.decide("be brief", "what now"))
        /* ٣١ ديسمبر (498427ac): القايمة انتقلت لتير المستخدم، وتير النظام بقى نضيف. التست كان لسه
           بيقفلها في تير النظام، فكان بيحمي سلوك قديم بدل ما يحمي اللي التطبيق بيعمله فعلاً. */
        assertTrue(f.lastPrompt.contains("<|im_start|>system\nbe brief<|im_end|>"))
        assertTrue(f.lastPrompt.contains("<|im_start|>user\nwhat now\n/no_think<|im_end|>"))
        assertFalse(f.lastPrompt.contains("be brief\n/no_think"))
        assertTrue(f.lastPrompt.endsWith("<|im_start|>assistant\n"))
    }

    @Test fun qwen3ThinkingIsDisabledAndRemovedBeforeTheAgentParsesJson() {
        val f = Fake(reply = "<think>reasoning that must stay hidden</think>{\"action\":\"done\"}<|im_end|>")
        val answer = LocalLlamaClient(f).decide("انت نوفا", "خلص المهمة")
        assertTrue(f.lastPrompt.contains("/no_think"))
        assertEquals("{\"action\":\"done\"}", answer)
    }

    @Test fun missingEngineThrowsSoFallbackCanTakeOver() {
        val c = LocalLlamaClient(Fake(ok = false))
        try { c.decide("s", "u"); fail() } catch (e: IllegalStateException) { assertTrue(e.message!!.contains("not available")) }
    }

    @Test fun maxTokensIsBounded() {
        val f = Fake(); LocalLlamaClient(f, 100000).decide("s", "u"); assertEquals(1024, f.lastMax)
        LocalLlamaClient(f, 1).decide("s", "u"); assertEquals(16, f.lastMax)
    }

    private val h = "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824"
    private fun hello(): File { val f = File.createTempFile("nova-model", ".gguf"); f.writeBytes("hello".toByteArray(Charsets.UTF_8)); return f }

    @Test fun verifyAcceptsMatchingFile() { val f = hello(); assertTrue(LlamaModel.verify(f, 5L, h)); f.delete() }
    @Test fun verifyRejectsWrongSize() { val f = hello(); assertFalse(LlamaModel.verify(f, 6L, h)); f.delete() }
    @Test fun verifyRejectsWrongHash() { val f = hello(); assertFalse(LlamaModel.verify(f, 5L, "0".repeat(64))); f.delete() }
    @Test fun verifyRejectsMissingFile() { assertFalse(LlamaModel.verify(File("/no/such/file"), 5L, h)) }
    /* The pin is the brain's light tier now, not a 1.5B of its own: this checks the shape of the hash
       and that the size is the tier's, so a second definition cannot creep back in. */
    @Test fun pinnedHashLooksRight() {
        assertEquals(64, LlamaModel.SHA256.length)
        assertEquals(com.builder.htmlapp.localbrain.BrainPins.SMALL.bytes, LlamaModel.SIZE_BYTES)
        assertTrue(LlamaModel.SIZE_BYTES > 100_000_000L)
    }

    @Test fun worksWithFallbackWhenLocalFails() {
        val local = LocalLlamaClient(Fake(ok = false))
        val other = object : ModelClient { override fun decide(system: String, user: String) = "from-ollama" }
        val r = SelfHeal.run(listOf(
            SelfHeal.Attempt("llama") { SelfHeal.Outcome.Ok(local.decide("s", "u")) },
            SelfHeal.Attempt("ollama") { SelfHeal.Outcome.Ok(other.decide("s", "u")) }), 0)
        assertEquals("from-ollama", r.value)
    }
}
