package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * عدد الثريدز اللي الموديل بياخدها على الموبايل.
 *
 * اللي بيتقاس: إن مجموعة الترددات الأعلى هي اللي بتحدد العدد — جهاز 2+6 زي Helio G81-U1tra
 * (POCO C85، فتحي) بياخد **٢** مش ٦، لأن الستة الصغيرين بيبطّأوا الكبيرين.
 * اللي مابيتقاسش: الفرق الحقيقي في السرعة على الجهاز — ده قياس على التليفون نفسه.
 */
class GgufThreadsTest {

    @Test
    fun `two big cores and six little ones gives two threads`() {
        // 2×A75 @2.0GHz + 6×A55 @1.8GHz — نفس شكل جهاز فتحي.
        val freqs = listOf(2_000_000L, 2_000_000L) + List(6) { 1_800_000L }
        assertEquals(2, GgufEngine.bigCores(freqs))
    }

    @Test
    fun `four plus four gives four`() {
        val freqs = List(4) { 2_400_000L } + List(4) { 1_800_000L }
        assertEquals(4, GgufEngine.bigCores(freqs))
    }

    @Test
    fun `one cluster falls back to the old rule instead of guessing`() {
        // كل النوى بنفس التردد: مفيش معلومة، فالقرار بيرجع للقاعدة القديمة (cores-2 محصورة ٢..٦).
        assertNull(GgufEngine.bigCores(List(8) { 2_000_000L }))
        assertNull(GgufEngine.bigCores(emptyList()))
        assertNull(GgufEngine.bigCores(listOf(2_000_000L)))
        assertTrue(GgufEngine.allCoresMinusTwo() in 2..6)
    }

    @Test
    fun `the top cluster is capped so a big LITTLE cluster cannot take the phone`() {
        // ٨ نوى كلهم في مجموعة واحدة أعلى من غيرهم بواحد: السقف ٦ مش ٨.
        val freqs = List(8) { 2_000_000L } + listOf(1_900_000L)
        assertEquals(6, GgufEngine.bigCores(freqs))
    }
}
