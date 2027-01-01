package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** كلام شاشة الحالة: «جاهز» مش بتتقال غير لما تكون جاهزة فعلًا. */
class StatusTextTest {

    @Test
    fun readyBeatsEverythingElse() {
        assertEquals("جاهز", StatusText.asr("DOWNLOADING", 80, ready = true, reason = ""))
    }

    @Test
    fun downloadingCarriesItsPercent() {
        assertEquals("بينزل 37٪", StatusText.asr("DOWNLOADING", 37, ready = false, reason = ""))
        assertEquals("بينزل 100٪", StatusText.asr("INSTALLING", 130, ready = false, reason = ""))
    }

    @Test
    fun failureWithoutAReasonStillSaysFailed() {
        assertEquals("فشل", StatusText.asr("FAILED", 0, ready = false, reason = ""))
    }

    @Test
    fun failureCarriesItsReason() {
        assertEquals("فشل: مفيش مساحة", StatusText.asr("FAILED", 0, ready = false, reason = "مفيش مساحة"))
    }

    @Test
    fun absentIsNotInstalled() {
        assertEquals("مش منزّل", StatusText.asr("ABSENT", 0, ready = false, reason = ""))
    }

    @Test
    fun unknownStateIsNamedNotGuessed() {
        assertEquals("غريب", StatusText.asr("غريب", 0, ready = false, reason = ""))
        assertEquals("غريب — سبب", StatusText.asr("غريب", 0, ready = false, reason = "سبب"))
    }

    @Test
    fun engineNamesAreTheOnesTheOwnerSees() {
        assertEquals("llama.cpp", StatusText.engine("GGUF"))
        assertEquals("LiteRT-LM", StatusText.engine("LITERTLM"))
        assertEquals("مش معروف", StatusText.engine(""))
    }

    @Test
    fun theModelLineSpeaksForTheRunningTierOnly() {
        assertEquals("مفيش موديل شغال", StatusText.model("", false))
        assertEquals("1.7b · جاهز", StatusText.model("1.7b", true))
        assertEquals("1.7b · مش جاهز", StatusText.model("1.7b", false))
    }

    @Test
    fun theRegistryLineCarriesItsNumbers() {
        assertEquals("12 عنصر · 0 بلا وظيفة", StatusText.registry(12, 0))
        assertEquals("مش مقروء", StatusText.registry(0, 0))
        assertTrue(StatusText.registry(10, 2).contains("2"))
    }

    @Test
    fun installedPacksAreSaidOnTheRegistryLine() {
        assertEquals("12 عنصر · 0 بلا وظيفة · 1 حزمة", StatusText.registry(12, 0, 1))
        assertEquals("12 عنصر · 0 بلا وظيفة", StatusText.registry(12, 0, 0))
        assertEquals("مش مقروء", StatusText.registry(0, 0, 2))
        assertEquals("12 عنصر · 0 بلا وظيفة · 1 حزمة · 3 مهارة من حزم", StatusText.registry(12, 0, 1, 3))
        assertEquals("12 عنصر · 0 بلا وظيفة · 3 مهارة من حزم", StatusText.registry(12, 0, 0, 3))
    }

    @Test
    fun yesNoIsArabic() {
        assertEquals("أيوه", StatusText.yesNo(true))
        assertEquals("لأ", StatusText.yesNo(false))
    }
}
