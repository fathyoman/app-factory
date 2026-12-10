package com.builder.htmlapp.engine.asr

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The microphone's three answers must run in order, one at a time, and only a real failed open moves
 * the chain on. Asking why the microphone is shut is a read: it happens while a recording may be
 * running, so it must not move anything.
 */
class MicFallbackTest {

    @Before fun fresh() { MicFallback.reset() }

    @Test
    fun the_first_failed_open_starts_the_second_answer_and_records_the_first_as_failed() {
        assertEquals(MicFallback.Step.RELEASE_BEFORE_GRANT, MicFallback.current())
        val r = MicFallback.onFailedOpen()
        assertEquals(MicFallback.Step.CLOSE_AND_RETRY, r.step)
        assertTrue(r.advanced)
        assertEquals(
            listOf("release-before-grant failed", "close-and-retry running"),
            MicFallback.log()
        )
    }

    @Test
    fun the_second_failed_open_asks_the_owner_to_close_other_apps() {
        MicFallback.onFailedOpen()
        val r = MicFallback.onFailedOpen()
        assertEquals(MicFallback.Step.ASK_TO_CLOSE_OTHERS, r.step)
        assertEquals(
            listOf(
                "release-before-grant failed", "close-and-retry running",
                "close-and-retry failed", "ask-to-close-others running"
            ),
            MicFallback.log()
        )
        val msg = MicFallback.message(r.step)
        assertTrue("the last answer asks the owner to close other apps: " + msg, msg.contains("اقفل"))
        assertFalse("and does not name a cause it cannot see", msg.contains("جهاز تاني"))
    }

    @Test
    fun the_chain_stops_at_the_last_answer_instead_of_looping() {
        repeat(6) { MicFallback.onFailedOpen() }
        assertEquals(MicFallback.Step.ASK_TO_CLOSE_OTHERS, MicFallback.current())
        assertEquals("each answer is started once", 1, MicFallback.log().count { it == "close-and-retry running" })
        assertEquals(1, MicFallback.log().count { it == "ask-to-close-others running" })
    }

    @Test
    fun reading_the_reason_never_moves_the_chain() {
        MicFallback.onFailedOpen()
        val before = MicFallback.log()
        val step = MicFallback.current()
        repeat(20) { MicFallback.message(MicFallback.current()) }
        assertEquals("a read changes nothing", step, MicFallback.current())
        assertEquals("and writes nothing", before, MicFallback.log())
    }

    @Test
    fun an_attempt_is_recorded_once_after_it_fails_with_its_reason() {
        val r = MicFallback.onFailedOpen("recorder did not start")
        assertEquals("one attempt, one step", MicFallback.Step.CLOSE_AND_RETRY, r.step)
        assertEquals(
            listOf("release-before-grant failed: recorder did not start", "close-and-retry running"),
            MicFallback.log()
        )
        assertEquals("the next attempt is what moves it on", MicFallback.Step.ASK_TO_CLOSE_OTHERS, MicFallback.onFailedOpen("stream refused").step)
    }

    @Test
    fun nothing_is_recorded_before_the_attempt_is_made() {
        val src = source("app/src/main/java/com/builder/htmlapp/MainActivity.java")!!
        val start = src.substringAfter("public boolean glMicStart()").substringBefore("public void micOpened()")
        val beforeTheTry = start.substringBefore("AudioRecord.getMinBufferSize")
        assertFalse("no chain call before the attempt: " + beforeTheTry.take(200), beforeTheTry.contains("onFailedOpen"))
        assertTrue("the failure is recorded through the one helper", start.contains("micAttemptFailed("))
        val helper = src.substringAfter("private void micAttemptFailed(").substringBefore("private String micHolders()")
        assertTrue("and the helper is where the chain moves", helper.contains("onFailedOpen(reason)"))
    }

    @Test
    fun the_page_resets_the_chain_when_its_own_capture_works() {
        val page = source("ai-agent/index.html")
        assertTrue("ai-agent/index.html was not found", page != null)
        val mic = page!!.substringAfter("async function glGetMic()").substringBefore("window.__glPcm")
        val ok = mic.substringAfter("GL.stream=await navigator.mediaDevices.getUserMedia").substringBefore("return;")
        assertTrue("a successful page capture must tell the app: " + ok.take(200), ok.contains("Android.micOpened"))
        val app = source("app/src/main/java/com/builder/htmlapp/MainActivity.java")!!
        val bridge = app.substringAfter("public void micOpened()").substringBefore("public void glMicStop()")
        assertTrue("and the app must reset on it", bridge.contains("openedOk()"))
    }

    @Test
    fun the_message_is_empty_again_after_a_capture_works() {
        MicFallback.onFailedOpen()
        MicFallback.onFailedOpen()
        assertTrue("a message while it is failing", MicFallback.message(MicFallback.current()).isNotEmpty())
        MicFallback.openedOk()
        assertEquals("nothing left to say once the microphone works", "", MicFallback.message(MicFallback.current()))
    }

    @Test
    fun an_open_that_worked_puts_the_chain_back_to_the_first_answer() {
        MicFallback.onFailedOpen()
        MicFallback.onFailedOpen()
        assertEquals(MicFallback.Step.ASK_TO_CLOSE_OTHERS, MicFallback.current())
        val r = MicFallback.openedOk()
        assertTrue("the reset is on the record", r.advanced)
        assertEquals(MicFallback.Step.RELEASE_BEFORE_GRANT, MicFallback.current())
        assertEquals("a new failure starts from the first answer again", MicFallback.Step.CLOSE_AND_RETRY, MicFallback.onFailedOpen().step)
    }

    @Test
    fun the_panel_reason_is_a_read_in_the_app_too() {
        val src = source("app/src/main/java/com/builder/htmlapp/MainActivity.java")
        assertTrue("MainActivity.java not found", src != null)
        val why = src!!.substringAfter("public String micWhy()").substringBefore("public void stopVoiceInput()")
        assertFalse("micWhy must not move the chain: " + why.take(200), why.contains("onFailedOpen"))
        assertFalse("and must not touch the microphone", why.contains("releaseMicForWebView"))
        val start = src.substringAfter("public boolean glMicStart()").substringBefore("public void micOpened()")
        assertTrue("the chain moves on a real failed open, through the one helper", start.contains("micAttemptFailed("))
        assertTrue("and resets when the microphone did open", start.contains("openedOk()"))
    }

    private fun source(rel: String): String? {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val f = File(dir, rel)
            if (f.isFile) return f.readText()
            dir = dir.parentFile
        }
        return null
    }
}
