package com.builder.htmlapp.engine

import com.builder.htmlapp.localbrain.EngineKind

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelRouterTest {
    @Test fun noKeyAlwaysLocal() {
        assertEquals(ModelRouter.Target.OLLAMA, ModelRouter.choose("x".repeat(1000), false))
    }

    @Test fun shortPhoneControlCommandsUseGeminiWhenConfigured() {
        listOf("افتح واتساب", "play some music", "اضغط بحث", "اكتب أحمد", "مرر لأسفل", "tap search", "swipe up")
            .forEach { assertEquals("must route to Gemini: $it", ModelRouter.Target.GEMINI, ModelRouter.choose(it, true)) }
    }

    @Test fun shortPhoneControlCommandsStayLocalWithoutGeminiKey() {
        assertEquals(ModelRouter.Target.OLLAMA, ModelRouter.choose("افتح واتساب", false))
    }

    @Test fun sensitiveForegroundKeepsShortPhoneCommandLocal() {
        assertEquals(ModelRouter.Target.OLLAMA, ModelRouter.choose("افتح تطبيق البنك", true, "com.example.bank"))
    }

    @Test fun longOrComplexGoToGemini() {
        assertEquals(ModelRouter.Target.GEMINI, ModelRouter.choose("x ".repeat(200), true))
        assertEquals(ModelRouter.Target.GEMINI, ModelRouter.choose("لخص الرسايل دي", true))
    }

    private class Fake(val reply: String) : ModelClient {
        var calls = 0
        override fun decide(system: String, user: String): String { calls++; return reply }
    }

    @Test fun offlineModeUsesOnlyTheOnDeviceModel() {
        val device = Fake("device-only")
        val client = ModelRouter.clientFor(
            "لخص المهمة دي",
            ModelSettings.DEFAULT,
            "saved-gemini-key",
            ModelRouter.GEMINI_MODEL,
            llama = device,
            offline = true
        )
        assertEquals("device-only", client.decide("s", "u"))
    }

    @Test fun offlineModeFailsExplicitlyInsteadOfTryingOllamaOrGemini() {
        val client = ModelRouter.clientFor(
            "لخص المهمة دي",
            ModelSettings.DEFAULT,
            "saved-gemini-key",
            ModelRouter.GEMINI_MODEL,
            offline = true
        )
        try {
            client.decide("s", "u")
            throw AssertionError("offline mode must not select a network fallback")
        } catch (e: IllegalStateException) {
            assertTrue(e.message.orEmpty().contains("بدون إنترنت"))
        }
    }

    private class FakeImage(
        private val reply: String,
        private val imageAllowed: Boolean = true,
        private val imageSucceeded: Boolean = true
    ) : ImageModelClient {
        var imageCalls = 0
        var textCalls = 0
        override fun decide(system: String, user: String): String { textCalls++; return reply }
        override fun decideWithImage(system: String, user: String, imageBase64: String): String { imageCalls++; return reply }
        override fun canUseImage(): Boolean = imageAllowed
        override fun lastImageRequestSucceeded(): Boolean = imageSucceeded
    }

    @Test fun compoundPhoneTasksUseTheVisionCapableModel() {
        assertEquals(ModelRouter.Target.GEMINI, ModelRouter.choose("افتح واتساب وبعدها اختار المحادثة", true))
        assertEquals(ModelRouter.Target.GEMINI, ModelRouter.choose("open settings and then tap the search field", true))
    }

    @Test fun failedRemoteVisionFallsBackAndIsNotReportedAsSuccess() {
        val remote = FakeImage("فشل الاتصال بمزوّد النموذج: timeout", imageSucceeded = false)
        val local = Fake("local answer")
        val client = ModelRouter.VisionFallbackClient(remote, local)
        assertEquals("local answer", client.decideWithImage("s", "u", "image"))
        assertFalse(client.lastImageRequestSucceeded())
        assertEquals(1, remote.imageCalls)
    }

    @Test fun unreadableForegroundDoesNotSendScreenImage() {
        val remote = FakeImage("remote answer")
        val local = Fake("local answer")
        val client = ModelRouter.GuardedVisionClient(remote, local) { null }
        assertFalse(client.canUseImage())
        assertEquals("local answer", client.decideWithImage("s", "u", "image"))
        assertEquals(0, remote.imageCalls)
        assertEquals(1, local.calls)
    }

    @Test fun geminiFailureFallsBackToLocal() {
        val c = ModelRouter.FallbackClient(Fake("فشل الاتصال بمزوّد النموذج: x"), Fake("local ok"))
        assertEquals("local ok", c.decide("s", "u"))
        val d = ModelRouter.FallbackClient(Fake("remote ok"), Fake("local ok"))
        assertEquals("remote ok", d.decide("s", "u"))
        assertTrue(ModelRouter.GEMINI_URL.startsWith("https://"))
    }

    @Test fun localAgentDispatchUsesTheSelectedGgufEngine() {
        val selected = selectedLocalManager(EngineKind.GGUF, { "gguf" }, { "litertlm" })
        assertEquals("gguf", selected)
    }

    @Test fun localAgentDispatchUsesTheSelectedLiteRtEngine() {
        val selected = selectedLocalManager(EngineKind.LITERTLM, { "gguf" }, { "litertlm" })
        assertEquals("litertlm", selected)
    }
}
