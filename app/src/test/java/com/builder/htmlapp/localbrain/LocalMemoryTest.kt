package com.builder.htmlapp.localbrain

import org.junit.Assert.*
import org.junit.Test

class LocalMemoryTest {
    private fun mem() = LocalMemory(InMemoryStore())

    @Test fun keepsLast12InContext() {
        val m = mem()
        for (i in 1..30) m.add("c", if (i % 2 == 1) "user" else "assistant", "msg $i")
        val ctx = m.context("c")
        assertEquals(12, ctx.size)
        assertEquals("msg 19", ctx.first().content)
        assertEquals("msg 30", ctx.last().content)
    }

    @Test fun restoresContextForContinuingConversation() {
        val store = InMemoryStore()
        LocalMemory(store).add("c", "user", "remember 42")
        assertEquals("remember 42", LocalMemory(store).context("c").single().content)
    }

    @Test fun preventsDuplicates() {
        val m = mem()
        assertTrue(m.add("c", "user", "same"))
        assertFalse(m.add("c", "user", "same"))
        assertTrue(m.add("c", "user", "x", msgId = "id1"))
        assertFalse(m.add("c", "user", "different text", msgId = "id1"))
        assertEquals(2, m.count("c"))
    }

    @Test fun clearsMemory() {
        val m = mem(); m.add("a", "user", "1"); m.add("b", "user", "2")
        m.clear("a"); assertEquals(0, m.count("a")); assertEquals(1, m.count("b"))
        m.clearAll(); assertEquals(0, m.count("b"))
    }

    @Test fun neverStoresSecrets() {
        val m = mem()
        m.add("c", "user", "my key is AIzaSyA1234567890abcdefghijklmnopqrstu please")
        m.add("c", "user", "password: hunter2")
        m.add("c", "user", "Authorization: Bearer abcdefghijklmnop12345678")
        val all = m.context("c").joinToString("|") { it.content }
        assertFalse(all.contains("AIza")); assertFalse(all.contains("hunter2")); assertFalse(all.contains("abcdefghijklmnop12345678"))
        assertTrue(all.contains(SecretScrubber.MASK))
    }

    @Test fun enforcesRetention() {
        var now = 1_000_000_000_000L
        val m = LocalMemory(InMemoryStore()) { now }
        for (i in 1..600) m.add("c", "user", "m$i")
        assertEquals(LocalMemory.MAX_PER_CONVERSATION, m.count("c"))
        m.add("old", "user", "ancient")
        now += LocalMemory.MAX_AGE_MS + 1
        m.add("c", "user", "fresh")
        assertEquals(0, m.count("old"))
    }

    @Test fun promptContainsHistory() {
        val chat = LocalChat(LocalBrainManager({ FakeEngine() }, { java.io.File("x") }, { null }, { 0 }, slot = HeavyModelSlot()), mem(), "c")
        val p = chat.buildPrompt(listOf(StoredMessage("user", "hi", 0), StoredMessage("assistant", "yo", 0)), "next")
        assertTrue(p.contains("User: hi")); assertTrue(p.contains("Assistant: yo")); assertTrue(p.endsWith("next"))
    }
}
