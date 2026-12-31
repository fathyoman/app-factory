package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** ٣١ ديسمبر: تتابع فشل ذاكرة على أكتر من تير — السلوك نفسه، مش نص في الكود. */
class TierAfterOomTest {

    private val order = listOf("large", "medium", "small")

    @Test fun oneOomTierIsSkipped() {
        val got = TierAfterOom.pick(order, setOf("large"), "large") { true }
        assertEquals("medium", got)
    }

    @Test fun everyFailedTierStaysExcludedNotJustTheLastOne() {
        /* large وقع، بعدها medium وقع. المطلوب إثبات إن **الاتنين** مستبعدين، مش إن النتيجة
           مش large: نبدأ من أي واحد فيهم ومايرجعش، واللي بعده small. */
        var excluded = setOf<String>()
        var from = "large"
        excluded = excluded + from
        val first = TierAfterOom.pick(order, excluded, from) { true }
        assertEquals("medium", first)
        from = first!!
        excluded = excluded + from
        val second = TierAfterOom.pick(order, excluded, from) { true }
        assertEquals("small", second)

        assertEquals(setOf("large", "medium"), excluded)
        for (failed in excluded) {
            assertFalse("التير $failed لازم يفضل مستبعد", failed == TierAfterOom.pick(order, excluded, failed) { true })
        }
        assertFalse("ممنوع الرجوع لـlarge", "large" == TierAfterOom.pick(order, excluded, "large") { true })
        assertNull(
            "كل التيرات وقعت: مفيش خيار",
            TierAfterOom.pick(order, excluded + "small", "large") { true }
        )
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

    @Test fun catalogModelOutsideTheInstalledListStartsFromTheFirstAvailable() {
        /* موديل كتالوج مش من التلاتة المثبتين: ماينفعش رفض بيوحي إن كل التيرات فشلت — بنبدأ من
           أول تير متاح ومكتمل ومش مستبعد. */
        val got = TierAfterOom.pick(order, emptySet(), "cat:qwen3-4b") { true }
        assertEquals("large", got)
        assertEquals(
            "لو الأكبر مش مكتمل، أول واحد مكتمل",
            "medium",
            TierAfterOom.pick(order, emptySet(), "cat:qwen3-4b") { it != "large" }
        )
        assertNull(
            "لو كلهم مستبعدين فعلًا، null — والرفض يقول السبب الحقيقي",
            TierAfterOom.pick(order, setOf("large", "medium", "small"), "cat:qwen3-4b") { true }
        )
    }

    @Test fun excludedTiersAreSkippedEvenWhenTheStartingTierIsNotListed() {
        val got = TierAfterOom.pick(order, setOf("large"), "cat:model") { true }
        assertEquals("medium", got)
        assertTrue(got != "large")
    }

    @Test fun theSmallestTierFailingNeverPromotesToALargerOne() {
        /* بيان، ٣١ ديسمبر: from=small و excluded={small}. مفيش تير أصغر، والطلوع لتير أكبر ممنوع —
           فالنتيجة null، والنداء بيرجّع سبب حقيقي بدل ما يحمّل تير أكبر من اللي وقع. */
        assertNull(TierAfterOom.pick(order, setOf("small"), "small") { true })
        assertNull(TierAfterOom.pick(order, setOf("small", "medium"), "small") { true })
        /* النزول لسه شغال: الرفض مش تعطيل للنزول. */
        assertEquals("medium", TierAfterOom.pick(order, setOf("large"), "large") { true })
        assertEquals("small", TierAfterOom.pick(order, setOf("large", "medium"), "medium") { true })
    }
}
