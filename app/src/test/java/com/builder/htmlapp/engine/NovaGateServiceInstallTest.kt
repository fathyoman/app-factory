package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Modifier

/**
 * البوابة في الخدمة: مفيش تنفيذ قبل التركيب، والتركيب التاني مابيستبدلش حالة شغالة.
 *
 * السبب (تحذير سلمى، ٢٤ ديسمبر): `NovaGate.install` كان بيتنادى من النشاط بس، فالأوامر اللي
 * بتيجي من تليجرام والتطبيق مقفول كانت بتترفض كلها «البوابة مش متركّبة». التست ده بيثبت الحالتين:
 * الرفض قبل التركيب (اللي لازم يفضل زي ما هو)، والتركيب من الخدمة اللي بيخلي الفعل يعدي.
 */
class NovaGateServiceInstallTest {

    /**
     * الحالة في `NovaGate` عملية واحدة، فالتستات لازم تبدأ من نفس النقطة.
     * بنصفّر الحقلين بالانعكاس بدل ما نضيف دالة تصفير للكود الشغال.
     */
    @Before
    fun resetGate() {
        for (name in listOf("actions", "gate")) {
            val f = NovaGate::class.java.getDeclaredField(name)
            f.isAccessible = true
            if (Modifier.isStatic(f.modifiers)) f.set(null, null) else f.set(NovaGate, null)
        }
    }

    private fun load(text: String) = GateLoad { text }

    @Test
    fun beforeAnyInstallEveryGatedCallIsRefused() {
        /* مفيش تركيب في التست ده: أي نداء لازم يترفض، والنص بيقول السبب. */
        assertFalse("الحالة ابتدت متركّبة — تست تاني لوّث الحالة", NovaGate.installed())
        var ran = false
        val out = NovaGate.gatedText("open_app", NovaGate.args("package", "com.example")) {
            ran = true
            "اتنفذ"
        }
        assertFalse("الفعل اتنفذ والبوابة مش متركّبة", ran)
        assertTrue(out, out.contains("البوابة مش متركّبة"))
    }

    @Test
    fun installingFromTheServiceMakesGatedCallsPossible() {
        NovaGate.installIfAbsent(load(""), GateSave { }, null)
        assertTrue(NovaGate.installed())
        assertTrue(NovaGate.gate() != null)
    }

    @Test
    fun aSecondInstallDoesNotReplaceTheRunningGate() {
        val before = NovaGate.gate()
        NovaGate.installIfAbsent(load("قاعدة مختلفة"), GateSave { }, null)
        assertTrue("التركيب التاني استبدل البوابة الشغالة", before === NovaGate.gate())
    }

    @Test
    fun anUnknownToolIsRefusedEvenWhenInstalled() {
        NovaGate.installIfAbsent(load(""), GateSave { }, null)
        var ran = false
        val out = NovaGate.gatedText("tool_that_does_not_exist", NovaGate.args("x", "1")) {
            ran = true
            "اتنفذ"
        }
        assertFalse(ran)
        assertTrue(out, out.contains("مش معروفة"))
    }

    @Test
    fun theGateReportsItselfOnceAndOnlyOnce() {
        /* التركيب المتكرر (خدمة + نشاط + إعادة تشغيل الخدمة) مايعملش أكتر من تركيب واحد. */
        NovaGate.installIfAbsent(load(""), GateSave { }, null)
        val g = NovaGate.gate()
        repeat(3) { NovaGate.installIfAbsent(load(""), GateSave { }, null) }
        assertEquals(g, NovaGate.gate())
    }
}
