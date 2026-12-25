package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * «قال خلص» لوحده مش إنجاز. الاختبارات دي بتقفل الحالتين اللي بيمرّ فيهم PASS كاذب:
 *  - الكلمة موجودة على الشاشة من الأول (قبل أي فعل) → مش دليل.
 *  - الشاشة الممنوعة بتتبعت للموديل كنص → لازم وقف حتمي.
 */
class AgentLoopGoalProofTest {

    /** Ui مكتوبة: الشاشات بتتغيّر بالأفعال اللي بنعملها. */
    private open class ScriptedUi(
        private val screens: MutableList<String>,
        private val pkg: String = "com.whatsapp"
    ) : AgentLoop.UiController {
        var taps = 0
        override fun screenText(): String = screens.last()
        override fun tap(index: Int): Boolean { taps++; return true }
        override fun tap(index: Int, version: Long): Boolean { taps++; return true }
        override fun type(text: String): Boolean = true
        override fun scroll(): Boolean = true
        override fun back(): Boolean = true
        override fun home(): Boolean = true
        override fun openApp(name: String): Boolean = true
        override fun foregroundPackage(): String = pkg
    }

    /** موديل مكتوب له رده: كل نداء بياخد الرد اللي بعده. */
    private class ScriptedClient(private val replies: List<String>) : ModelClient {
        var calls = 0
        override fun decide(system: String, user: String): String {
            val r = replies.getOrElse(calls) { "{\"action\":\"done\",\"why\":\"تم\"}" }
            calls++
            return r
        }
    }

    @Test
    fun `a task passes only when the goal shows up after an action`() {
        /* الشاشة الأولى مش فيها «القاهرة»، وبعد الدوس بقت فيها. */
        val ui = ScriptedUi(mutableListOf("[0] بحث"))
        val client = ScriptedClient(
            listOf(
                "{\"action\":\"tap\",\"index\":0,\"why\":\"افتح البحث\"}",
                "{\"action\":\"done\",\"why\":\"القاهرة ظهرت في النتائج\"}"
            )
        )
        val tapUi = object : AgentLoop.UiController by ui {
            override fun screenText(): String = if (ui.taps == 0) "[0] بحث" else "[0] القاهرة — نتائج"
        }
        val out = AgentLoop(client, tapUi, 6, 0L).run("افتح يوتيوب وابحث عن القاهرة") { }
        assertTrue("لازم يقول خلص: $out", out.startsWith("خلصت"))
        assertFalse("مش متحقق مش المفروض يظهر: $out", out.contains("التحقق البرمجي"))
    }

    @Test
    fun `a word that was already on the screen before any action is not proof`() {
        /* «القاهرة» ظاهرة من أول قراءة، والشاشة مابتتغيرش: دوسة من غير نتيجة مش إنجاز. */
        val ui = object : ScriptedUi(mutableListOf("[0] القاهرة")) {
            override fun screenText(): String = "[0] القاهرة"
        }
        val client = ScriptedClient(
            listOf(
                "{\"action\":\"tap\",\"index\":0,\"why\":\"دوس\"}",
                "{\"action\":\"done\",\"why\":\"تم\"}"
            )
        )
        val out = AgentLoop(client, ui, 6, 0L).run("افتح يوتيوب وابحث عن القاهرة") { }
        assertTrue("لازم يبان إن التحقق مقلق: $out", out.contains("التحقق البرمجي"))
    }

    @Test
    fun `a blocked screen stops the loop with the app name and never reaches the model`() {
        val ui = ScriptedUi(mutableListOf("التطبيق ده مش مسموح لنوفا. فعّله من شاشة تحكم نوفا."))
        val client = ScriptedClient(listOf("{\"action\":\"done\",\"why\":\"تم\"}"))
        val out = AgentLoop(client, ui, 6, 0L).run("افتح انستجرام وابحث") { }
        assertTrue("لازم وقف: $out", out.startsWith("وقفت"))
        assertTrue("لازم اسم التطبيق: $out", out.contains("com.whatsapp"))
        assertEquals("الموديل مااتندهش خالص", 0, client.calls)
        assertEquals(0, ui.taps)
    }

    @Test
    fun `the goal word is the meaningful word, not the command`() {
        assertEquals("القاهرة", TaskCheck.goalWord("افتح يوتيوب وابحث عن القاهرة"))
        assertEquals("", TaskCheck.goalWord("افتح التطبيق"))
        assertTrue(TaskCheck.hasGoal("[0] نتائج القاهره", "القاهرة"))
        assertFalse(TaskCheck.hasGoal("[0] نتائج", "القاهرة"))
    }
}
