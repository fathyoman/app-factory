package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelRouterTest {
    @Test fun noKeyAlwaysLocal() {
        assertEquals(ModelRouter.Target.OLLAMA, ModelRouter.choose("x".repeat(1000), false))
    }

    @Test fun simpleCommandsStayLocal() {
        assertEquals(ModelRouter.Target.OLLAMA, ModelRouter.choose("افتح واتساب", true))
        assertEquals(ModelRouter.Target.OLLAMA, ModelRouter.choose("play some music", true))
    }

    @Test fun longOrComplexGoToGemini() {
        assertEquals(ModelRouter.Target.GEMINI, ModelRouter.choose("x ".repeat(200), true))
        assertEquals(ModelRouter.Target.GEMINI, ModelRouter.choose("لخص الرسايل دي", true))
    }

    @Test fun compoundPhoneTasksUseTheVisionCapableRemoteRouteWhenAllowed() {
        assertEquals(ModelRouter.Target.GEMINI, ModelRouter.choose("افتح واتساب وبعدها افتح المحادثة", true, "com.android.chrome"))
        assertEquals(ModelRouter.Target.GEMINI, ModelRouter.choose("open settings and then change the setting", true, "com.android.chrome"))
        assertEquals(ModelRouter.Target.OLLAMA, ModelRouter.choose("افتح واتساب", true, "com.android.chrome"))
        assertEquals(ModelRouter.Target.OLLAMA, ModelRouter.choose("افتح واتساب وبعدها افتح المحادثة", true, "com.cib.bankapp"))
    }

    private class Fake(val reply: String) : ModelClient {
        override fun decide(system: String, user: String) = reply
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

    @Test fun geminiFailureFallsBackToLocal() {
        val c = ModelRouter.FallbackClient(Fake("فشل الاتصال بمزوّد النموذج: x"), Fake("local ok"))
        assertEquals("local ok", c.decide("s", "u"))
        val d = ModelRouter.FallbackClient(Fake("remote ok"), Fake("local ok"))
        assertEquals("remote ok", d.decide("s", "u"))
        assertTrue(ModelRouter.GEMINI_URL.startsWith("https://"))
    }
}
