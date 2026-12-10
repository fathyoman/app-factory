package com.builder.htmlapp.share

import com.builder.htmlapp.share.core.AudioDiag
import com.builder.htmlapp.share.core.DiagReport
import com.builder.htmlapp.share.core.ModelFileDiag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagReportTest {

    private fun files(present: Int) = (0 until 5).map { i ->
        ModelFileDiag("f$i.onnx", 100L, if (i < present) 100L else 0L)
    }

    @Test
    fun countsOnlyCompleteFiles() {
        assertEquals(5, DiagReport.presentCount(files(5)))
        assertEquals(4, DiagReport.presentCount(files(4)))
        assertEquals(0, DiagReport.presentCount(files(0)))
    }

    @Test
    fun aPartialFileIsNotCountedAsPresent() {
        val list = listOf(ModelFileDiag("encoder.int8.onnx", 100L, 40L))
        assertEquals(0, DiagReport.presentCount(list))
        assertTrue(DiagReport.render(1, "زر الميك", "/d", list, null, emptyList(), "").contains("ناقص"))
    }

    @Test
    fun reportSaysFourOfFiveWhenOneIsMissing() {
        val text = DiagReport.render(1146, "زر الميك", "/data/files/asr", files(4), null, emptyList(), "")
        assertTrue(text.contains("الملفات: 4 من 5"))
        assertTrue(text.contains("versionCode: 1146"))
        assertTrue(text.contains("/data/files/asr"))
    }

    @Test
    fun peakVerdicts() {
        assertEquals("مفيش صوت اتسجل", AudioDiag(16000, 1, 0, 0.0).verdict)
        assertTrue(AudioDiag(16000, 1, 16000, 0.0002).verdict.contains("ميت"))
        assertTrue(AudioDiag(16000, 1, 16000, 1.0).verdict.contains("متطبعة"))
        assertTrue(AudioDiag(16000, 1, 16000, 0.005).verdict.contains("واطي"))
        assertEquals("طبيعي", AudioDiag(16000, 1, 16000, 0.42).verdict)
    }

    @Test
    fun durationUsesRateAndChannels() {
        assertEquals(1.0, AudioDiag(16000, 1, 16000, 0.5).seconds, 1e-9)
        assertEquals(0.5, AudioDiag(16000, 2, 16000, 0.5).seconds, 1e-9)
        assertEquals(0.0, AudioDiag(0, 1, 100, 0.5).seconds, 1e-9)
    }

    @Test
    fun audioStatsComeFromTheSamples() {
        val a = AudioDiag.of(shortArrayOf(0, 16384, -32767, 100), 16000, 1)
        assertEquals(32767.0 / 32767.0, a.peak, 1e-9)
        assertEquals(4, a.samples)
        val quiet = AudioDiag.of(ShortArray(16000), 16000, 1)
        assertEquals(0.0, quiet.peak, 1e-9)
        assertTrue(quiet.verdict.contains("ميت"))
    }

    @Test
    fun emptyTranscriptStillPrintsTheSection() {
        val text = DiagReport.render(1200, "المشاركة", "/d", files(5), AudioDiag(16000, 1, 32000, 0.3), emptyList(), "")
        assertTrue(text.contains("tokens: 0"))
        assertTrue(text.contains("(فاضي)"))
    }
}
