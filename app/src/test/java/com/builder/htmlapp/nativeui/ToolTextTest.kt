package com.builder.htmlapp.nativeui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** أدوات النص: بتخفي وبتنبّه، ومابتفتحش أي حاجة على النت. */
class ToolTextTest {

    @Test
    fun redactMasksEmailAndPhone() {
        val out = ToolText.redact("كلمني على ahmed@example.com أو 01012345678")
        assertTrue(out.ok)
        assertFalse(out.text.contains("ahmed@example.com"))
        assertFalse(out.text.contains("01012345678"))
        assertTrue(out.text.contains("[بريد]"))
        assertTrue(out.text.contains("[تليفون]"))
    }

    @Test
    fun redactLeavesPlainTextAlone() {
        val out = ToolText.redact("المشروع خلص النهاردة")
        assertTrue(out.ok)
        assertTrue(out.text.contains("المشروع خلص"))
    }

    @Test
    fun redactMasksACardNumber() {
        val out = ToolText.redact("الكارت 4111 1111 1111 1111")
        assertFalse(out.text.contains("4111 1111 1111 1111"))
        assertTrue(out.text.contains("[رقم]"))
    }

    @Test
    fun secretScanFindsAKeyAndNamesTheLine() {
        val text = "أول سطر\nsk-abcdefghijklmnopqrstuvwx\nآخر سطر"
        val out = ToolText.secretScan(text)
        assertTrue(out.ok)
        assertTrue(out.text.contains("سطر 2"))
        assertFalse("المفتاح نفسه مايتطبعش", out.text.contains("sk-abcdefghijklmnopqrstuvwx"))
    }

    @Test
    fun secretScanSaysWhenThereIsNothing() {
        val out = ToolText.secretScan("كلام عادي")
        assertTrue(out.ok)
        assertTrue(out.text.contains("مفيش"))
    }

    @Test
    fun compareListsWhatChanged() {
        val out = ToolText.compare("سطر واحد\nسطر اتشال", "سطر واحد\nسطر اتضاف")
        assertTrue(out.ok)
        assertTrue(out.text.contains("اتشال 1 سطر"))
        assertTrue(out.text.contains("اتضاف 1 سطر"))
        assertTrue(out.text.contains("سطر اتشال"))
        assertTrue(out.text.contains("سطر اتضاف"))
    }

    @Test
    fun compareSaysWhenTheyAreTheSame() {
        val out = ToolText.compare("نفس الكلام", "نفس الكلام")
        assertTrue(out.ok)
        assertTrue(out.text.contains("زي بعض"))
    }

    @Test
    fun linkCheckFlagsPlainHttp() {
        val out = ToolText.linkCheck("http://example.com/login")
        assertTrue(out.text.contains("مش مشفّر"))
    }

    @Test
    fun linkCheckFlagsAnIpHost() {
        val out = ToolText.linkCheck("https://192.168.1.1/login")
        assertTrue(out.text.contains("IP"))
    }

    @Test
    fun linkCheckFlagsAShortener() {
        val out = ToolText.linkCheck("https://bit.ly/abc")
        assertTrue(out.text.contains("مختصر"))
    }

    @Test
    fun linkCheckFlagsALookalike() {
        val out = ToolText.linkCheck("https://whatsapp-login.com")
        assertTrue(out.text.contains("بيشبه"))
    }

    @Test
    fun aPlainHttpsLinkIsNotCalledDangerous() {
        val out = ToolText.linkCheck("https://www.wikipedia.org/wiki/Nova")
        assertFalse(out.text.contains("خلي بالك"))
        assertTrue(out.text.contains("شكله عادي"))
    }
}
