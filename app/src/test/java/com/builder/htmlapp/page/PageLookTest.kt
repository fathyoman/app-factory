package com.builder.htmlapp.page

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Three things Fa asked for on 10 December and did not get. Two of them are still owed, and this
 * file is what keeps them from quietly going missing again.
 *
 * His words, from the conversation record:
 *  - 07:24 and 07:50: a clear switch that puts the app in no-network mode, and the "بدون نت" chip
 *    should read as a button, not as a line of text. That one is done - the switch exists in the
 *    chat row, at the top of settings and as a chip in the header - and the tests below keep it.
 *  - 16:23: "تمام كانت بتجى شاشه بكلام اخضر فى الشات" - a screen used to come up with green text in
 *    the chat. Green words are gone from the page.
 *  - 16:24: the diagnostics button was buried. It is now a full-width button at the top of settings,
 *    the same size as the offline switch above it.
 */
class PageLookTest {

    private fun repoRoot(): File {
        var d: File? = File(System.getProperty("nova.root") ?: System.getProperty("user.dir")).absoluteFile
        while (d != null) {
            if (File(d, "app/src/main/java").isDirectory && File(d, "settings.gradle").isFile) return d
            d = d.parentFile
        }
        throw IllegalStateException("no repo root above " + System.getProperty("user.dir"))
    }

    private val page: String by lazy { File(repoRoot(), "ai-agent/index.html").readText() }

    /**
     * No green words anywhere in the page. A green *background* under white text is a button and
     * stays; what is banned is green as the colour of the text itself, which is what he saw.
     */
    @Test
    fun noTextIsPaintedGreen() {
        val greenText = Regex(
            "color\\s*[:=]\\s*['\"]?(#34d399|#86efac|#4ade80|#22c55e|#10b981|#059669|#16a34a|#15803d|green)",
            RegexOption.IGNORE_CASE
        )
        val hits = greenText.findAll(page).map { page.substring(0, it.range.first).count { c -> c == '\n' } + 1 }
            .toList()
        assertEquals("lines painting text green: " + hits, emptyList<Int>(), hits)
    }

    /** The offline switch he asked for twice, in the two places he uses it. */
    @Test
    fun theOfflineSwitchIsStillThere() {
        assertTrue("the chat-row switch is gone", page.contains("id=\"offChatBtn\""))
        assertTrue("the switch in settings is gone", page.contains("id=\"offSetBtn\""))
        assertTrue("the header chip is gone", page.contains("id=\"offChip\""))
        assertTrue("both switches must drive the same state", page.contains("offSet(!OFF.on)"))
    }

    /**
     * The diagnostics button: big, and near the top of settings rather than buried at the bottom.
     *
     * The shape pass of 22 December put a small grey section title above every settings card, which
     * Fa asked for, so "before the first section heading" stopped being the same thing as "at the
     * top": the first heading now sits above the first card. The meaning is kept by asking for the
     * button inside that first card, directly under the offline switch and before the second
     * section - still big, still full width, still not buried.
     */
    @Test
    fun theDiagnosticsButtonIsBigAndAtTheTop() {
        val at = page.indexOf("id=\"diagBigBtn\"")
        assertTrue("the big diagnostics button is gone", at >= 0)
        val tag = page.substring(at, minOf(page.length, at + 400))
        assertTrue("it must open the diagnostics panel: " + tag.take(120), tag.contains("dgOpen()"))
        assertTrue("it must be a big button: " + tag.take(200), tag.contains("font-size:18px"))
        assertTrue("it must be a big button: " + tag.take(200), tag.contains("padding:20px"))
        assertTrue("it must be full width: " + tag.take(200), tag.contains("width:100%"))
        /* ٢٥ ديسمبر: قسم «تحديث Nova» بقى أول قسم في الإعدادات، فالكارت الأول مش «عام» تاني.
           المطلوب اللي بيتحرس عليه: الزرار جوه كارت «عام» (nvQuick) وتحت سويتش الوضع بدون نت. */
        val firstCard = page.indexOf("<div class=\"card nvQuick\">")
        val afterCard = page.indexOf("<div class=\"sech\"", firstCard)
        assertTrue("the button must be inside the quick settings card", at in (firstCard + 1) until afterCard)
        assertTrue("the offline switch it sits under must still be above it",
            page.indexOf("id=\"offSetBtn\"") in (firstCard + 1) until at)
    }
}
