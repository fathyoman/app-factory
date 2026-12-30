package com.builder.htmlapp.audio

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The self-test has to measure without changing what it measures: the normal speaking path keeps its
 * own track, and the probe gets a fresh one, only from the diagnostics button.
 *
 * These are the wiring checks a desktop JVM can make. The numbers themselves need a phone with a
 * speaker; that is what the button is for.
 */
class AudioProbeWiringTest {

    private fun repoFile(path: String): String {
        var d = File("").absoluteFile
        while (d.parentFile != null && !File(d, "gradle.properties").exists()) d = d.parentFile
        return File(d, path).readText()
    }

    private val tts by lazy { repoFile("native-tts/KemetoneTts.java") }
    private val page by lazy { repoFile("ai-agent/index.html") }

    @Test
    fun theButtonIsOnTheDiagnosticsPanel() {
        assertTrue("the diagnostics panel has no audio check button", page.contains("onclick=\"audioProbeRun()\""))
        assertTrue("the button does not call the app's probe", page.contains("NovaVoice.audioSelfTest()"))
        assertTrue("the result line has nowhere to go", page.contains("window.__onAudioProbe"))
        assertTrue("the result is not written to the diagnostics log", page.contains("DG.add('audio'"))
    }

    @Test
    fun theProbeHasItsOwnTrackAndDoesNotTouchTheNormalPath() {
        val probe = tts.indexOf("private long measure(float[] audio, int rate)")
        assertTrue("the probe's own play loop is gone", probe > 0)
        /* النافذة كانت ٢٦٠٠ حرف ثابتة. #129 نقل قراءة الرأس جوه PlaybackDrain، فالميثود بقت ٤٥٥٧ حرف
           والقراءة وقعت برّه النافذة — الفحص بقى بيسقط على كود سليم. النافذة بقت آخر الميثود نفسه:
           نفس الفحص بالحرف، مش أوسع من اللازم. */
        val nextMethodAfterProbe = tts.indexOf("\n    private ", probe + 10)
        val block = tts.substring(probe, if (nextMethodAfterProbe > probe) nextMethodAfterProbe else tts.length)
        assertTrue("the probe does not build its own track", block.contains("new AudioTrack.Builder()"))
        assertTrue("the probe does not read the played position", block.contains("getPlaybackHeadPosition"))

        /* مسار التشغيل العادي: من أول play(float[]) لحد أول ميثود بعدها، ممنوع يكون فيه أي نداء للقياس. */
        val normal = tts.indexOf("private void play(float[] audio")
        assertTrue("the normal play method is gone", normal > 0)
        val nextMethod = tts.indexOf("\n    private ", normal + 10)
        val normalBody = tts.substring(normal, if (nextMethod > normal) nextMethod else tts.length)
        assertTrue("the normal path now calls the probe", !normalBody.contains("measure("))
        assertTrue("the normal path now calls the probe", !normalBody.contains("audioSelfTest"))
    }

    @Test
    fun theSentenceIsLongEnoughForACutToShowUp() {
        val at = tts.indexOf("AUDIO_TEST_SENTENCE =")
        assertTrue("the test sentence is gone", at > 0)
        val literal = tts.substring(at, tts.indexOf(";", at))
        /* الكلمات العربي بس: اسم المتغير وعلامة = والاقتباسات مش كلام. */
        val words = literal.split(Regex("\\s+")).filter { token -> token.any { it in '\u0600'..'\u06FF' } }
        assertTrue("the test sentence is only ${words.size} words; a cut at the end would not show", words.size >= 20)
        assertTrue("the test sentence is too long to stay quick", words.size <= 26)
    }

    @Test
    fun aMissingModelSaysSoInsteadOfReportingNumbers() {
        assertTrue("the probe would run with no model", tts.contains("الصوت مش جاهز، نزّل الموديل الأول"))
        assertTrue("the probe result is not in the log", tts.contains("NOVA_AUDIO"))
    }
}
