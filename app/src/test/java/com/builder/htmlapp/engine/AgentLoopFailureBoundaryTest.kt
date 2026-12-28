package com.builder.htmlapp.engine

import org.junit.Assert.assertTrue
import org.junit.Test

class AgentLoopFailureBoundaryTest {
    private fun ui() = object : AgentLoop.UiController {
        override fun screenText() = "Settings"
        override fun tap(index: Int) = false
        override fun type(text: String) = false
        override fun scroll() = false
        override fun back() = false
        override fun home() = false
        override fun openApp(name: String) = false
        override fun awaitSettle(timeoutMs: Long) = true
    }

    @Test fun actionArrayIsRejectedWithAnExplicitMessage() {
        val client = object : ModelClient {
            override fun decide(system: String, user: String) =
                """[{"action":"back"},{"action":"home"}]"""
        }
        val out = AgentLoop(client, ui(), maxSteps = 1).run("ارجع للشاشة الرئيسية") { _ -> }
        assertTrue("المصفوفة لازم تترفض برسالة واضحة: $out", out.contains("أكتر من فعل في رد واحد"))
    }

    @Test fun anErrorFromTheModelClientReturnsTextInsteadOfKillingTheRunnerThread() {
        val client = object : ModelClient {
            override fun decide(system: String, user: String): String {
                throw AssertionError("synthetic model Error")
            }
        }
        val out = AgentLoop(client, ui(), maxSteps = 1).run("افتح الإعدادات") { _ -> }
        assertTrue("النتيجة لازم تكون رسالة للمستخدم: $out", out.contains("خطأ غير متوقع"))
    }
}
