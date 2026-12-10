package com.builder.htmlapp.share

import com.builder.htmlapp.share.core.CapturedNode
import com.builder.htmlapp.share.core.Excerpt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExcerptTest {

    private fun node(text: String) = CapturedNode(text = text, className = "", viewId = "", clickable = false, top = 0)

    @Test fun keepsPostTextAndDropsButtons() {
        val screen = listOf(
            node("Facebook"),
            node("Ahmed Hassan"),
            node("افتتاح المعرض الجديد بكرة الساعة ٧"),
            node("Like"),
            node("Comment"),
            node("Share"),
            node("https://www.facebook.com/share/p/AbC123/")
        )
        val excerpt = Excerpt.build(screen, 6)
        assertTrue(excerpt.contains("افتتاح المعرض الجديد بكرة الساعة ٧"))
        assertTrue(excerpt.contains("Ahmed Hassan"))
        assertFalse(excerpt.contains("Like"))
        assertFalse(excerpt.contains("Comment"))
        assertFalse(excerpt.contains("http"))
    }

    @Test fun dropsReactionCounters() {
        val screen = listOf(
            node("1.2K likes"),
            node("34 comments"),
            node("نص البوست الحقيقي"),
            node("https://www.facebook.com/share/p/AbC123/")
        )
        val excerpt = Excerpt.build(screen, 3)
        assertEquals("نص البوست الحقيقي", excerpt)
    }

    @Test fun stripsUrlFromTheSameNode() {
        val screen = listOf(node("الخبر من هنا https://www.facebook.com/share/p/AbC123/ شكرا"))
        val excerpt = Excerpt.build(screen, 0)
        assertFalse(excerpt.contains("http"))
        assertTrue(excerpt.contains("الخبر من هنا"))
    }

    @Test fun clipsAtWordBoundary() {
        val long = (1..60).joinToString(" ") { "كلمة$it" }
        val screen = listOf(node(long))
        val excerpt = Excerpt.build(screen, 0, maxChars = 40)
        assertTrue(excerpt.length <= 40)
        assertTrue(excerpt.endsWith("…"))
        assertFalse(excerpt.contains("  "))
    }

    @Test fun emptyWhenOnlyChrome() {
        val screen = listOf(node("Like"), node("Comment"), node("Share"), node("مشاركة"))
        assertEquals("", Excerpt.build(screen, 2))
    }

    @Test fun deduplicatesRepeatedText() {
        val screen = listOf(node("نفس الكلام"), node("نفس الكلام"), node("حاجة تانية"))
        assertEquals("نفس الكلام حاجة تانية", Excerpt.build(screen, 2))
    }

    @Test fun windowStopsFarAwayText() {
        val screen = (1..30).map { node("سطر$it") }
        val excerpt = Excerpt.build(screen, 29, before = 2, after = 3)
        assertTrue(excerpt.contains("سطر28"))
        assertFalse(excerpt.contains("سطر1 "))
    }
}
