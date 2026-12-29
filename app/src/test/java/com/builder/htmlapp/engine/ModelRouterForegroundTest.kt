package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelRouterForegroundTest {

    private class Fake(val reply: String) : ModelClient {
        override fun decide(system: String, user: String) = reply
    }

    @Test
    fun `تطبيق بنك في المقدمة بيجبر النموذج المحلي`() {
        assertEquals(ModelRouter.Target.OLLAMA, ModelRouter.choose("summarize this page", true, "com.cib.bankapp"))
        assertEquals(ModelRouter.Target.OLLAMA, ModelRouter.choose("لخص الصفحة دي", true, "com.paypal.android.p2pmobile"))
        assertEquals(ModelRouter.Target.OLLAMA, ModelRouter.choose("summarize this page", true, "com.x.authenticator"))
    }

    @Test
    fun `تطبيق عادي أو مجهول بيسيب القرار للمهمة`() {
        assertEquals(ModelRouter.Target.GEMINI, ModelRouter.choose("summarize this page", true, "com.android.chrome"))
        assertEquals(ModelRouter.Target.GEMINI, ModelRouter.choose("summarize this page", true))
        assertEquals(ModelRouter.Target.GEMINI, ModelRouter.choose("summarize this page", true, null))
    }

    private class FakeVision : ImageModelClient {
        var imageCalls = 0
        override fun decide(system: String, user: String) = "remote text"
        override fun decideWithImage(system: String, user: String, imageBase64: String): String {
            imageCalls++
            return "remote image"
        }
        override fun providerLabel() = "test-vision"
    }

    @Test
    fun `الصورة بتتبعث بس لما التطبيق الأمامي مقروء ومش حساس`() {
        var pkg: String? = "com.android.chrome"
        val remote = FakeVision()
        val guarded = ModelRouter.GuardedVisionClient(remote, Fake("local"), { pkg })
        assertTrue(guarded.canUseImage())
        assertEquals("remote image", guarded.decideWithImage("s", "u", "base64"))
        assertEquals(1, remote.imageCalls)

        pkg = "com.cib.bankapp"
        assertFalse(guarded.canUseImage())
        assertEquals("local", guarded.decide("s", "u"))
        assertEquals("local", guarded.decideWithImage("s", "u", "must-not-send"))
        assertEquals(1, remote.imageCalls)

        pkg = null
        assertFalse(guarded.canUseImage())
        assertEquals("local", guarded.decide("s", "u"))
    }

    @Test
    fun `من غير قارئ للتطبيق الأمامي الصورة مقفولة لكن مسار النص يفضل زي ما كان`() {
        val remote = FakeVision()
        val guarded = ModelRouter.GuardedVisionClient(remote, Fake("local"), null)
        assertFalse(guarded.canUseImage())
        assertEquals("remote text", guarded.decide("s", "u"))
        assertEquals("remote text", guarded.decideWithImage("s", "u", "must-not-send"))
        assertEquals(0, remote.imageCalls)
    }

    @Test
    fun `clientFor بيختار عميل رؤية للمهام البعيدة وبيقفل الصورة على التطبيقات الحساسة`() {
        var pkg: String? = "com.android.chrome"
        val client = ModelRouter.clientFor(
            "summarize this page",
            ModelSettings.DEFAULT,
            "saved-gemini-key",
            ModelRouter.GEMINI_MODEL,
            foreground = { pkg }
        )
        assertTrue(client is ImageModelClient)
        val vision = client as ImageModelClient
        assertTrue(vision.canUseImage())
        pkg = "com.cib.bankapp"
        assertFalse(vision.canUseImage())
    }

    @Test
    fun `من غير مفتاح دايمًا محلي`() {
        assertEquals(ModelRouter.Target.OLLAMA, ModelRouter.choose("summarize this page", false, "com.android.chrome"))
    }

    @Test
    fun `أسماء الباكدجات الحساسة`() {
        assertTrue(PrivacyGuard.isSensitivePackage("com.paypal.android.p2pmobile"))
        assertTrue(PrivacyGuard.isSensitivePackage("org.bitwarden.app"))
        assertTrue(PrivacyGuard.isSensitivePackage("com.google.android.apps.walletnfcrel"))
        assertFalse(PrivacyGuard.isSensitivePackage("com.whatsapp"))
        assertFalse(PrivacyGuard.isSensitivePackage("com.google.android.youtube"))
        assertFalse(PrivacyGuard.isSensitivePackage(""))
    }

    @Test
    fun `العميل بيفحص التطبيق في كل خطوة وبيفشل مقفول`() {
        var pkg: String? = "com.android.chrome"
        val c = ModelRouter.GuardedClient(Fake("remote"), Fake("local")) { pkg }
        assertEquals("remote", c.decide("s", "u"))
        pkg = "com.my.bank"
        assertEquals("local", c.decide("s", "u"))
        pkg = null
        assertEquals("local", c.decide("s", "u"))
        val boom = ModelRouter.GuardedClient(Fake("remote"), Fake("local")) { throw IllegalStateException("x") }
        assertEquals("local", boom.decide("s", "u"))
    }
}
