package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * تبديل المحرك: المحرك الشغال بيتقفل قبل ما الاختيار الجديد يتحفظ.
 *
 * العيب: `setEngineKind` كان بيحفظ الـpref وبس، فالمحرك القديم بيفضل ماسك الـslot، والردود
 * المحلية بتقف لحد إعادة التشغيل. وكمان `ready()` كان بيقرا ملف GGUF مهما كان المحرك المختار.
 */
class EngineSwitchTest {

    @Test
    fun `the running engine is stopped before the new choice is saved`() {
        val order = ArrayList<String>()
        val ok = EngineSwitch.apply(
            EngineKind.LITERTLM,
            stop = { order.add("stop") },
            save = { order.add("save"); true }
        )
        assertTrue(ok)
        assertEquals(listOf("stop", "save"), order)
    }

    @Test
    fun `the engine is stopped even when the save fails`() {
        var stopped = false
        val ok = EngineSwitch.apply(
            EngineKind.GGUF,
            stop = { stopped = true },
            save = { false }
        )
        assertFalse(ok)
        assertTrue("المحرك القديم مايفضلش شغال", stopped)
    }

    @Test
    fun `a stop that throws does not swallow the save`() {
        var saved: EngineKind? = null
        val ok = EngineSwitch.apply(
            EngineKind.GGUF,
            stop = { throw IllegalStateException("unload failed") },
            save = { saved = it; true }
        )
        assertTrue(ok)
        assertEquals(EngineKind.GGUF, saved)
    }

    @Test
    fun `ready reads the chosen engine's own file`() {
        var ggufAsked = false
        var litertAsked = false
        val gguf = { ggufAsked = true; true }
        val litert = { litertAsked = true; false }
        assertTrue(EngineReady.forKind(EngineKind.GGUF, gguf, litert))
        assertTrue("المحرك المختار GGUF: الملف اللي بيتقرا هو GGUF", ggufAsked)
        assertFalse("وملف LiteRT مايتقراش", litertAsked)

        ggufAsked = false; litertAsked = false
        assertFalse(EngineReady.forKind(EngineKind.LITERTLM, gguf, litert))
        assertTrue(litertAsked)
        assertFalse("GGUF مايتقراش لما المحرك LiteRT", ggufAsked)
    }

    @Test
    fun `the bridge switch goes through the ordered helper`() {
        val src = source("app/src/main/java/com/builder/htmlapp/localbrain/NovaBrain.kt")
        assertTrue("NovaBrain.kt مش موجود", src != null)
        val at = src!!.indexOf("fun setEngineKind")
        assertTrue(at > 0)
        val body = src.substring(at, minOf(src.length, at + 1400))
        assertTrue("التبديل لازم يتجدول على عامل خلفي", body.contains("engineSwitchTask.start"))
        assertTrue("لازم يستخدم عامل منفصل عن واجهة الشات", body.contains("engineSwitchWorker"))
        assertTrue("لازم يقفل GGUF في الخلفية", body.contains("GgufBrain.unload()"))
        assertTrue("ولازم يقفل LiteRT في الخلفية", body.contains("LocalBrain.unload()"))
        assertTrue("لازم يبلغ الصفحة بعد الانتهاء", body.contains("onComplete"))
    }

    private fun source(rel: String): String? {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val f = File(dir, rel)
            if (f.isFile) return f.readText()
            dir = dir.parentFile
        }
        return null
    }
}
