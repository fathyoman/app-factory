package com.builder.htmlapp.localbrain

import org.junit.Assert.*
import org.junit.Test
import com.builder.htmlapp.localbrain.SmallerModel.Candidate

/**
 * اقتراح «موديل أصغر» لازم يكون بالحساب: الأكبر اللي بيدخل، ولو مفيش حاجة بيدخل نقول الحقيقة —
 * مش نرشّح موديل ونوعد بتشغيل مش مضمون (مراجعة سلمى، ٢٧ ديسمبر).
 */
class SmallerModelTest {

    private val MB = 1_048_576L
    private val power = Candidate("power", "Qwen 4B", 2_500L * MB, 6_000L * MB)
    private val medium = Candidate("medium", "Qwen 1.7B", 1_200L * MB, 3_000L * MB)
    private val small = Candidate("small", "Qwen 0.6B", 400L * MB, 1_500L * MB)
    private val unmeasured = Candidate("x", "غير مقاس", 900L * MB, null)
    private val all = listOf(power, medium, small)

    @Test fun aBigPhoneGetsTheBiggestModelThatFits() {
        val p = SmallerModel.pick(8_000L * MB, all)
        assertEquals("power", p.candidate?.tier)
        assertTrue(p.fits)
    }

    @Test fun aMediumPhoneGetsTheBiggestOneThatStillFitsNotTheSmallest() {
        val p = SmallerModel.pick(3_200L * MB, all)
        assertEquals("medium", p.candidate?.tier)
        assertTrue(p.fits)
        assertTrue(SmallerModel.line(p).contains("Qwen 1.7B"))
        assertTrue(SmallerModel.line(p).contains("1200"))
    }

    @Test fun aSmallPhoneIsToldTheSmallestMayStillNotFit() {
        val p = SmallerModel.pick(900L * MB, all)
        assertEquals("small", p.candidate?.tier)
        assertFalse(p.fits)
        assertTrue(SmallerModel.line(p).contains("ممكن حتى ده ما يدخلش"))
    }

    @Test fun anUnmeasuredModelIsNeverProposedAsOneThatWillRun() {
        val p = SmallerModel.pick(8_000L * MB, listOf(unmeasured, small))
        assertEquals("small", p.candidate?.tier)
    }

    @Test fun withNoMeasuredNumberNothingIsProposed() {
        val p = SmallerModel.pick(8_000L * MB, listOf(unmeasured))
        assertNull(p.candidate)
        assertFalse(p.measured)
        assertTrue(SmallerModel.line(p).contains("تقديرية"))
    }
}
