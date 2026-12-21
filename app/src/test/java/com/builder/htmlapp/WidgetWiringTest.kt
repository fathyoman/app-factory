package com.builder.htmlapp

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The home-screen widget is visible on the lock screen, so its second line is a state and nothing
 * else: ready, thinking (with a count of seconds), or done. A message, a question or an answer must
 * never reach it.
 *
 * These are the wiring checks that can be made without a phone: the layout carries the two ids the
 * provider writes to, the provider only accepts the fixed words, the live band never hands the
 * widget the line the page chose, and the picker has a real preview instead of a blank box.
 *
 * What this does not check: how the widget looks when it is actually on a screen.
 */
class WidgetWiringTest {

    private fun repoFile(path: String): String {
        var d = File("").absoluteFile
        while (d.parentFile != null && !File(d, "gradle.properties").exists()) d = d.parentFile
        return File(d, path).readText()
    }

    private val layout by lazy { repoFile("app/src/main/res/layout/nova_widget.xml") }
    private val info by lazy { repoFile("app/src/main/res/xml/nova_widget_info.xml") }
    private val provider by lazy { repoFile("app/src/main/java/com/builder/htmlapp/NovaWidget.java") }
    private val band by lazy { repoFile("app/src/main/java/com/builder/htmlapp/band/LiveBand.kt") }

    @Test
    fun theLayoutHasTheTwoIdsTheProviderWrites() {
        assertTrue("the widget has no button id", layout.contains("@+id/nova_widget_btn"))
        assertTrue("the widget has no state line", layout.contains("@+id/nova_widget_state"))
    }

    @Test
    fun theProviderWritesTheStateAndKeepsTheTap() {
        assertTrue("the provider never writes the state line", provider.contains("setTextViewText(line, state)"))
        assertTrue("the tap target is gone", provider.contains("setOnClickPendingIntent(btn, pi)"))
        assertTrue("the state line is not tappable", provider.contains("setOnClickPendingIntent(line, pi)"))
        assertTrue("the quick-talk extra is gone", provider.contains("putExtra(\"quicktalk\", true)"))
    }

    @Test
    fun onlyTheFixedStatesMayBeDrawn() {
        for (word in listOf("جاهزة", "بتفكر", "خلصت")) {
            assertTrue("the state \"$word\" is not in the provider", provider.contains(word))
        }
        assertTrue(
            "the seconds form of the thinking state is not allowed",
            provider.contains("بتفكر \\\\d{1,4} ث")
        )
        assertTrue("an unknown state must fall back instead of being drawn", provider.contains("allowed(state) ? state : STATE_READY"))
    }

    @Test
    fun theBandNeverHandsTheWidgetTheLineThePageChose() {
        val parts = band.split("NovaWidget.push(context,")
        assertTrue("the band never updates the widget, so the line can only ever say one thing", parts.size > 1)
        for (i in 1 until parts.size) {
            val argument = parts[i].lineSequence().first()
            assertTrue(
                "the band passes the page's line (which can quote a message) to the lock-screen widget: " + argument,
                !argument.contains("text")
            )
        }
    }

    @Test
    fun thePickerShowsARealPreviewAndNoTimer() {
        assertTrue("no preview in the widget picker", info.contains("android:previewLayout=\"@layout/nova_widget\""))
        assertTrue("no initial layout", info.contains("android:initialLayout=\"@layout/nova_widget\""))
        assertTrue("a timer would fight the app pushing the state", info.contains("android:updatePeriodMillis=\"0\""))
    }

    @Test
    fun theWidgetLogsInsteadOfSwallowing() {
        assertTrue("a failed widget update is swallowed again", provider.contains("Log.w(TAG"))
        assertTrue("the old silent catch is back", !provider.contains("catch (Exception ignored)"))
    }
}
