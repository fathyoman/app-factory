package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelRouterPrivacyTest {

    private fun pick(task: String) = ModelRouter.choose(task, true)

    @Test
    fun `مهام البنك والفلوس والباسورد تفضل محلية حتى لو معقدة`() {
        assertEquals(ModelRouter.Target.OLLAMA, pick("لخص رسالة البنك"))
        assertEquals(ModelRouter.Target.OLLAMA, pick("summarize my bank statement"))
        assertEquals(ModelRouter.Target.OLLAMA, pick("translate the password screen"))
        assertEquals(ModelRouter.Target.OLLAMA, pick("لخص رصيدي"))
        assertEquals(ModelRouter.Target.OLLAMA, pick("explain this credit card page"))
    }

    @Test
    fun `مهمة طويلة فيها كلمة حساسة تفضل محلية`() {
        assertEquals(ModelRouter.Target.OLLAMA, pick("x ".repeat(200) + "visa"))
    }

    @Test
    fun `المهام العادية المعقدة لسه بتروح لجيميني`() {
        assertEquals(ModelRouter.Target.GEMINI, pick("plan my trip to Alexandria"))
        assertEquals(ModelRouter.Target.GEMINI, pick("summarise this article"))
        assertEquals(ModelRouter.Target.GEMINI, pick("لخص الرسايل دي"))
        assertEquals(ModelRouter.Target.GEMINI, pick("x ".repeat(200)))
    }

    @Test
    fun `كلمة plan جوه كلمة تانية مش معقدة`() {
        // This assertion isolates substring matching; "open ..." is intentionally a phone command
        // and now routes to Gemini, so it does not belong in this privacy-token test.
        assertEquals(ModelRouter.Target.OLLAMA, pick("show the planet photo"))
    }

    @Test
    fun `الحارس بيقرر صح`() {
        assertTrue(PrivacyGuard.mustStayLocal("اكتب كود التحقق"))
        assertTrue(PrivacyGuard.mustStayLocal("افتح رسالة البنك"))
        assertFalse(PrivacyGuard.mustStayLocal("افتح يوتيوب"))
        assertFalse(PrivacyGuard.mustStayLocal(""))
    }
}
