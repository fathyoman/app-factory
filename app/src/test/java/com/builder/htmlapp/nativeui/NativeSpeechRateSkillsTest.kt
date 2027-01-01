package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** سرعة الكلام: درجات واضحة، وقراءة راجعة من المحرك قبل «اتظبطت». */
class NativeSpeechRateSkillsTest {

    private class Fake(var readBack: Float? = null, var cur: Float = 1.0f) : NativeSpeechRateSkills.Rate {
        val set = ArrayList<Float>()
        override fun set(rate: Float): Float? {
            set.add(rate)
            return readBack ?: rate
        }
        override fun current() = cur
    }

    private fun run(f: Fake, level: String?) =
        NativeSpeechRateSkills.build(true, f).single().execute(if (level == null) emptyMap() else mapOf("level" to level))

    @Test
    fun theToolIsOffWithoutAnEngine() {
        assertEquals(0, NativeSpeechRateSkills.build(true, null).size)
        assertEquals(0, NativeSpeechRateSkills.build(false, Fake()).size)
        assertEquals(listOf("set_speech_rate"), NativeSpeechRateSkills.build(true, Fake()).map { it.id })
    }

    @Test
    fun namedLevelsMapToSteps() {
        assertEquals(NativeSpeechRateSkills.SLOW, NativeSpeechRateSkills.resolve("أبطأ"))
        assertEquals(NativeSpeechRateSkills.SLOW, NativeSpeechRateSkills.resolve("بطّلي"))
        /* «شوية» من العادي = خطوة واحدة، مش الطرف. */
        assertEquals(1.15f, NativeSpeechRateSkills.resolve("شوية", 1.0f))
        assertEquals(1.15f, NativeSpeechRateSkills.resolve("شوية", 1.3f))
        assertEquals(NativeSpeechRateSkills.NORMAL, NativeSpeechRateSkills.resolve("عادي"))
        assertEquals(NativeSpeechRateSkills.FAST, NativeSpeechRateSkills.resolve("أسرع", 1.15f))
        assertEquals(1.15f, NativeSpeechRateSkills.resolve("1.12"))
    }

    @Test
    fun aNumberIsSnappedToTheNearestStep() {
        assertEquals(0.85f, NativeSpeechRateSkills.resolve("0.9"))
        assertEquals(1.0f, NativeSpeechRateSkills.resolve("0.95"))
        assertEquals(1.3f, NativeSpeechRateSkills.resolve("1.9"))
    }

    @Test
    fun theReplyQuotesTheRateTheEngineReadBack() {
        val f = Fake(readBack = 1.3f)
        val (ok, text) = run(f, "أسرع")
        assertTrue(ok)
        assertTrue(text.contains("1.3"))
        assertTrue(text.contains("المحرك قبل"))
        assertEquals(listOf(1.3f), f.set)

        /* «شوية» من العادي = خطوة واحدة بس. */
        val g = Fake(readBack = 1.15f)
        val (ok2, text2) = run(g, "شوية")
        assertTrue(ok2)
        assertTrue(text2.contains("1.15"))
        assertEquals(listOf(1.15f), g.set)
    }

    @Test
    fun aFailureToSetIsNotReportedAsDone() {
        val f = object : NativeSpeechRateSkills.Rate {
            override fun set(rate: Float): Float? = null
            override fun current(): Float? = null
        }
        val (ok, text) = NativeSpeechRateSkills.build(true, f).single().execute(mapOf("level" to "أسرع"))
        assertTrue(!ok)
        assertTrue(text.contains("ما اعتبرتهاش"))
    }

    @Test
    fun anUnknownLevelIsRefusedWithTheOptions() {
        val f = Fake()
        val (ok, text) = run(f, "بصوت واطي")
        assertTrue(!ok)
        assertTrue(text.contains("عادي"))
        assertTrue(f.set.isEmpty())
    }

    @Test
    fun anEmptyLevelIsRefused() {
        assertTrue(!run(Fake(), null).first)
        assertTrue(!run(Fake(), "  ").first)
    }

    @Test
    fun theFiveStepsAreOrderedAndCoverBothEnds() {
        assertEquals(5, NativeSpeechRateSkills.STEPS.size)
        assertEquals(NativeSpeechRateSkills.STEPS.sorted(), NativeSpeechRateSkills.STEPS)
        assertEquals(NativeSpeechRateSkills.SLOW, NativeSpeechRateSkills.STEPS.first())
        assertEquals(NativeSpeechRateSkills.FAST, NativeSpeechRateSkills.STEPS.last())
    }
}
