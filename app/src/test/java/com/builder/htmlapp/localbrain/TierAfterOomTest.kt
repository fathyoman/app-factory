package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** ٣١ ديسمبر: تتابع فشل ذاكرة على أكتر من تير — السلوك نفسه، مش نص في الكود. */
class TierAfterOomTest {

    private val order = listOf("large", "medium", "small")

    @Test fun oneOomTierIsSkipped() {
        val got = TierAfterOom.pick(order, setOf("large"), "large") { true }
        assertEquals("medium", got)
    }

    @Test fun twoFailuresInARowNeverGoBackUp() {
        /* large وقع، بعدها medium وقع: النزول لـsmall، وممنوع الرجوع لـlarge أو medium. */
        var excluded = setOf<String>()
        var from = "large"
        excluded = excluded + from
        val first = TierAfterOom.pick(order, excluded, from) { true }
        assertEquals("medium", first)
        from = first!!
        excluded = excluded + from
        val second = TierAfterOom.pick(order, excluded, from) { true }
        assertEquals("small", second)
        assertNull("ممنوع يرجع لتير فشل قبل كده", TierAfterOom.pick(order, excluded, "large") { true }?.takeIf { it == "large" })
    }

    @Test fun noOptionLeftReturnsNull() {
        val got = TierAfterOom.pick(order, setOf("large", "medium", "small"), "large") { true }
        assertNull(got)
    }

    @Test fun incompleteTierIsNotAnOption() {
        val got = TierAfterOom.pick(order, setOf("large"), "large") { it == "medium" }
        assertEquals("medium", got)
        assertNull(TierAfterOom.pick(order, setOf("large", "medium"), "large") { false })
    }
}
