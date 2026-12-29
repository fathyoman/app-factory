package com.builder.htmlapp.ocr

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Every path that plays speech has to wait for the queue to drain before it closes the track.
 *
 * The reason is in PlaybackDrain itself: AudioTrack.write() returns when the bytes are queued, not
 * when they are heard, so a stop() straight after the last write throws away up to a buffer of
 * audio. On the Egyptian voice path that was 1.3 seconds - the last word or more of every sentence,
 * which is exactly the "it cuts in the middle" complaint.
 */
class AudioDrainWiringTest {

    private fun repoFile(path: String): String {
        var d = File("").absoluteFile
        while (d.parentFile != null && !File(d, "gradle.properties").exists()) d = d.parentFile
        return File(d, path).readText()
    }

    @Test
    fun everyPlayerDrainsBeforeItStops() {
        for (name in listOf("native-tts/NativeArz.java", "native-tts/KemetoneTts.java")) {
            val src = repoFile(name)
            val stop = src.indexOf("at.stop()")
            assertTrue("$name has no stop()", stop > 0)
            val drain = src.lastIndexOf("PlaybackDrain.wait", stop)
            assertTrue(
                "$name closes the track without waiting for the queue to play, so its tail is cut",
                drain > 0
            )
        }
    }

    @Test
    fun theEgyptianVoiceWaitsForWhatItQueued() {
        val src = repoFile("native-tts/KemetoneTts.java")
        /* play() now takes the speech generation, so it is matched on the part that does not change. */
        val play = src.indexOf("private void play(float[] audio")
        assertTrue("the play method is gone", play > 0)
        val block = src.substring(play, minOf(src.length, play + 4000))
        assertTrue(
            "the wait is not given the frames that were actually written",
            block.contains("PlaybackDrain.wait(") && block.contains("framesWritten")
        )
        assertTrue(
            "the wait must stop when the owner asks the voice to stop",
            block.contains("isCurrent(token)")
        )
    }

    @Test
    fun asrBridgeAttachesAndReleasesHardwareEchoCancellation() {
        val src = repoFile("app/src/main/java/com/builder/htmlapp/engine/asr/AsrBridge.kt")
        assertTrue("AsrBridge does not import AcousticEchoCanceler",
            src.contains("import android.media.audiofx.AcousticEchoCanceler"))
        assertTrue("AsrBridge never creates the echo canceler",
            src.contains("AcousticEchoCanceler.create(r.audioSessionId)"))
        assertTrue("AsrBridge never enables the echo canceler",
            src.contains("effect.enabled = true"))
        assertTrue("AsrBridge never releases the echo canceler",
            src.contains("echoCanceler?.release()"))
    }

}
