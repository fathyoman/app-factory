package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** أدوات الحساب: رقم صح أو رسالة واضحة، ومفيش eval على نص جاي من موديل. */
class ToolMathTest {

    @Test
    fun precedenceAndBrackets() {
        assertEquals("14", ToolMath.calc("2+3*4").text)
        assertEquals("20", ToolMath.calc("(2+3)*4").text)
        assertEquals("2.5", ToolMath.calc("10/4").text)
        assertEquals("1024", ToolMath.calc("2^10").text)
        assertEquals("1", ToolMath.calc("7%3").text)
        assertEquals("-4", ToolMath.calc("-2*2").text)
    }

    @Test
    fun aBrokenExpressionSaysSo() {
        assertFalse(ToolMath.calc("2+").ok)
        assertFalse(ToolMath.calc("abc").ok)
        assertFalse(ToolMath.calc("").ok)
        assertFalse(ToolMath.calc("(2+3").ok)
        assertFalse(ToolMath.calc("2+3)").ok)
    }

    @Test
    fun codeIsNotExecuted() {
        val out = ToolMath.calc("java.lang.Runtime.getRuntime()")
        assertFalse(out.ok)
    }

    @Test
    fun statsOnFourNumbers() {
        val out = ToolMath.stats("1, 2, 3, 4")
        assertTrue(out.ok)
        assertTrue(out.text.contains("العدد: 4"))
        assertTrue(out.text.contains("المتوسط: 2.5"))
        assertTrue(out.text.contains("الوسيط: 2.5"))
        assertTrue(out.text.contains("أقل: 1"))
        assertTrue(out.text.contains("أكبر: 4"))
    }

    @Test
    fun statsWithNoNumbersFails() {
        assertFalse(ToolMath.stats("مفيش أرقام هنا").ok)
    }

    @Test
    fun monteCarloMeanIsThePertMean() {
        val out = ToolMath.monteCarlo(1.0, 2.0, 3.0, samples = 2000)
        assertTrue(out.ok)
        assertTrue(out.text.contains("المتوسط المتوقع: 2"))
    }

    @Test
    fun monteCarloRefusesABadOrder() {
        assertFalse(ToolMath.monteCarlo(5.0, 1.0, 3.0).ok)
    }

    @Test
    fun arabicSeparatorsAreFine() {
        val out = ToolMath.stats("1، 2، 3")
        assertTrue(out.ok)
        assertTrue(out.text.contains("العدد: 3"))
    }
}
