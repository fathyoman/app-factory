package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * قرار المسار بالسلوك مش بالنص: من غير موديل جاهز السؤال مابيدخلش الحلقة، وفشل المحرك
 * بيسلّم الدور للترتيب التاني من غير فقاعة فشل زيادة.
 */
class ChatRouteTest {

    @Test
    fun withNoReadyModelTheQuestionNeverEntersTheLoop() {
        assertEquals(ChatRoute.Kind.REPLY, ChatRoute.choose(tool = false, command = false, toolLoop = true, agentReady = false))
    }

    @Test
    fun withAReadyModelTheLoopTakesIt() {
        assertEquals(ChatRoute.Kind.AGENT, ChatRoute.choose(false, false, true, true))
    }

    @Test
    fun theSwitchStillMatters() {
        assertEquals(ChatRoute.Kind.REPLY, ChatRoute.choose(false, false, toolLoop = false, agentReady = true))
    }

    @Test
    fun aToolOrACommandBeatsTheLoop() {
        assertEquals(ChatRoute.Kind.TOOL, ChatRoute.choose(tool = true, command = false, toolLoop = true, agentReady = true))
        assertEquals(ChatRoute.Kind.COMMAND, ChatRoute.choose(tool = false, command = true, toolLoop = true, agentReady = true))
        assertEquals(ChatRoute.Kind.TOOL, ChatRoute.choose(tool = true, command = true, toolLoop = false, agentReady = false))
    }

    @Test
    fun aPhoneWithNoModelFileIsNotReady() {
        assertFalse("مفيش أي موديل", ChatRoute.modelReady(false, emptyList()))
        assertFalse("سطر موجود بس مش جاهز", ChatRoute.modelReady(false, listOf(ChatRoute.ModelRow(ready = false, managed = true))))
    }

    @Test
    fun readinessFollowsTheChosenEngine() {
        val ggufReady = listOf(ChatRoute.ModelRow(ready = true, managed = true))
        val litertReady = listOf(ChatRoute.ModelRow(ready = true, managed = false))
        assertTrue(ChatRoute.modelReady(litertEngine = false, rows = ggufReady))
        assertFalse("ملف LiteRT مش بيشغّل llama.cpp", ChatRoute.modelReady(litertEngine = false, rows = litertReady))
        assertTrue(ChatRoute.modelReady(litertEngine = true, rows = litertReady))
        assertFalse("وملف التيّر مش بيشغّل LiteRT", ChatRoute.modelReady(litertEngine = true, rows = ggufReady))
    }

    @Test
    fun anEngineFailureHandsTheTurnToTheCascadeWithOneBubble() {
        var explained = 0
        val plan = AgentOutcome.plan("ENGINE", "no model") { _, _ -> explained++; "شرح" }
        assertTrue("بيكمّل على الترتيب التاني", plan.fallThrough)
        assertFalse("مش نهاية بفشل", plan.failed)
        assertFalse("ومفيش فقاعة فشل زيادة", plan.addsFailedBubble)
        assertEquals("سطر واحد بس", ChatExtras.engineFellBack(), plan.text)
        assertEquals("ومابيتبلّغش عن سبب مش هيتقال", 0, explained)
    }

    @Test
    fun aTimeoutEndsTheTurnWithItsOwnMessage() {
        val plan = AgentOutcome.plan("TIMEOUT", "بطيء") { k, r -> "المهلة: " + k + "/" + r }
        assertFalse("مفيش تبديل", plan.fallThrough)
        assertTrue(plan.failed)
        assertTrue("وفقاعة الفشل بتتضاف", plan.addsFailedBubble)
        assertEquals("المهلة: TIMEOUT/بطيء", plan.text)
    }
}
