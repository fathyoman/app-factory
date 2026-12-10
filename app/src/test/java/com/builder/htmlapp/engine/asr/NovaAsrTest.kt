package com.builder.htmlapp.engine.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The interface test the button does not appear in: a caller that only knows NovaAsr gets
 * transcription, progress and the send decision, with no floating-button setup anywhere.
 */
class NovaAsrTest {

    private class FakeInstaller(var current: AsrInstall) : AsrModelInstaller {
        var progressSeen = -1
        override fun state(): AsrInstall = current
        override fun install(onProgress: (Int) -> Unit, onDone: (AsrInstall) -> Unit) {
            onProgress(40)
            progressSeen = 40
            current = current.copy(state = AsrState.READY)
            onDone(current)
        }
    }

    private class FakeRecognizer(
        private val ready: Boolean,
        private val text: String,
        private val confidence: Double
    ) : AsrRecognizer {
        var calls = 0
        override fun isReady() = ready
        override fun modelId() = "fake-asr"
        override fun transcribe(samples: ShortArray, sampleRate: Int): Transcript {
            calls++
            return Transcript(text, confidence, modelId(), 12L)
        }
    }

    private fun readyInstall() = AsrInstaller.inspect(
        true, AsrFiles.files,
        AsrFiles.files.associate { it.name to (it.bytes to 0L) },
        AsrFiles.files.map { it.name }.toSet(),
        false
    )

    /** Records what the engine actually handed the model, pass by pass. */
    private class WindowRecorder(
        private val texts: List<String> = listOf("كلمة"),
        private val confidences: List<Double> = listOf(0.9),
        private val nullOnCall: Int = -1
    ) : AsrRecognizer {
        val sizes = ArrayList<Int>()
        val rates = ArrayList<Int>()
        override fun isReady() = true
        override fun modelId() = "fake-asr"
        override fun transcribe(samples: ShortArray, sampleRate: Int): Transcript? {
            val i = sizes.size
            sizes.add(samples.size)
            rates.add(sampleRate)
            if (i == nullOnCall) return null
            return Transcript(texts[i % texts.size], confidences[i % confidences.size], "fake-asr", 5L)
        }
    }

    @Test fun sixtySecondsIsNeverASinglePass() {
        val rec = WindowRecorder()
        NovaAsr.init(FakeInstaller(readyInstall()), rec)
        NovaAsr.transcribe(ShortArray(60 * 16_000))
        assertTrue("one pass over 60 s: " + rec.sizes, rec.sizes.size > 1)
        val max = AsrChunker.maxSamples(16_000)
        for (size in rec.sizes) assertTrue("pass of " + size + " samples", size <= max)
        assertEquals(4, rec.sizes.size)
    }

    @Test fun fortyEightKhzAudioReachesTheModelAsSixteenKhz() {
        val rec = WindowRecorder()
        NovaAsr.init(FakeInstaller(readyInstall()), rec)
        NovaAsr.transcribe(ShortArray(60 * 48_000), 48_000)
        assertTrue(rec.rates.all { it == AsrFiles.MODEL_SAMPLE_RATE })
        val max = AsrChunker.maxSamples(AsrFiles.MODEL_SAMPLE_RATE)
        for (size in rec.sizes) assertTrue("pass of " + size + " samples", size <= max)
        assertEquals(4, rec.sizes.size)
    }

    @Test fun passesForCountsAMinuteOfMicAudioTheSameAsAMinuteOfModelAudio() {
        assertEquals(4, NovaAsr.passesFor(60 * 48_000, 48_000))
        assertEquals(4, NovaAsr.passesFor(60 * 16_000, 16_000))
    }

    @Test fun aShortRecordingIsStillOnePass() {
        val rec = WindowRecorder()
        NovaAsr.init(FakeInstaller(readyInstall()), rec)
        NovaAsr.transcribe(ShortArray(3 * 16_000))
        assertEquals(1, rec.sizes.size)
        assertEquals(3 * 16_000, rec.sizes[0])
    }

    @Test fun theWindowsAreStitchedInOrder() {
        val rec = WindowRecorder(
            texts = listOf(
                "رحت السوق امبارح",
                "امبارح وجبت خضار",
                "خضار كتير",
                "كتير ورجعت البيت",
                "البيت بدري"
            ),
            confidences = listOf(0.9, 0.9, 0.9)
        )
        NovaAsr.init(FakeInstaller(readyInstall()), rec)
        // 96 s is five passes of 20 s, so every fixture text has to appear once.
        val t = NovaAsr.transcribe(ShortArray(96 * 16_000))
        assertEquals("رحت السوق امبارح وجبت خضار كتير ورجعت البيت بدري", t?.text)
        assertEquals(5, t?.parts?.size)
    }

    @Test fun oneWeakWindowKeepsTheAudio() {
        val rec = WindowRecorder(confidences = listOf(0.92, 0.31, 0.90))
        NovaAsr.init(FakeInstaller(readyInstall()), rec)
        val t = NovaAsr.transcribe(ShortArray(60 * 16_000))
        assertEquals(0.31, t!!.confidence, 0.0001)
        assertTrue(NovaAsr.planForSending(t) is AsrPlan.TextAndAudio)
    }

    @Test fun aWindowThatFailsMeansNoTranscriptNotHalfOfOne() {
        val rec = WindowRecorder(nullOnCall = 2)
        NovaAsr.init(FakeInstaller(readyInstall()), rec)
        assertNull(NovaAsr.transcribe(ShortArray(60 * 16_000)))
    }

    @Test fun emptyAudioIsNoTranscript() {
        val rec = WindowRecorder()
        NovaAsr.init(FakeInstaller(readyInstall()), rec)
        assertNull(NovaAsr.transcribe(ShortArray(0)))
        assertTrue(rec.sizes.isEmpty())
    }

    @Test fun passesForCountsWhatTheCallerWillCost() {
        assertEquals(1, NovaAsr.passesFor(5 * 16_000))
        assertEquals(4, NovaAsr.passesFor(60 * 16_000))
        assertEquals(0, NovaAsr.passesFor(0))
    }

    @Test fun beforeInitEverythingAnswersNotConfigured() {
        NovaAsr.init(null, null)
        assertEquals(AsrState.NOT_CONFIGURED, NovaAsr.state().state)
        assertFalse(NovaAsr.ready())
        assertNull(NovaAsr.transcribe(ShortArray(1600)))
        assertTrue(NovaAsr.planForSending(null) is AsrPlan.AudioOnly)
    }

    @Test fun aCallerGetsTextAndConfidenceWithNoButtonSetup() {
        NovaAsr.init(FakeInstaller(readyInstall()), FakeRecognizer(true, "كلام من الميكروفون", 0.88))
        val t = NovaAsr.transcribe(ShortArray(1600), 16_000)
        assertEquals("كلام من الميكروفون", t?.text)
        assertEquals(0.88, t!!.confidence, 0.0001)
        assertEquals("fake-asr", NovaAsr.modelId())
    }

    @Test fun ensureModelReportsProgressToAnyCaller() {
        val installer = FakeInstaller(AsrInstaller.inspect(true, AsrFiles.files, emptyMap(), emptySet(), false))
        NovaAsr.init(installer, FakeRecognizer(false, "", 0.0))
        var done: AsrInstall? = null
        NovaAsr.ensureModel({ }, { done = it })
        assertEquals(40, installer.progressSeen)
        assertEquals(AsrState.READY, done?.state)
    }

    @Test fun notReadyMeansNoTranscriptNotAFakeOne() {
        NovaAsr.init(FakeInstaller(readyInstall()), FakeRecognizer(false, "لازم يترمي", 0.99))
        assertNull(NovaAsr.transcribe(ShortArray(1600)))
        assertTrue(NovaAsr.planForSending(NovaAsr.transcribe(ShortArray(1600))) is AsrPlan.AudioOnly)
    }

    @Test fun novaVoiceInputUsesTheSameEngine() {
        NovaAsr.init(FakeInstaller(readyInstall()), FakeRecognizer(true, "افتح يوتيوب", 0.91))
        val r = NovaVoiceInput.dictate(ShortArray(1600))
        assertEquals("افتح يوتيوب", r.text)
        assertFalse(r.keepAudio)
        assertEquals("", r.note)
    }

    @Test fun novaVoiceInputKeepsAudioWhenTheModelIsMissing() {
        NovaAsr.init(null, null)
        val r = NovaVoiceInput.dictate(ShortArray(1600))
        assertEquals("", r.text)
        assertTrue(r.keepAudio)
        assertTrue(r.note.isNotEmpty())
    }

    @Test fun novaVoiceInputKeepsAudioOnLowConfidence() {
        NovaAsr.init(FakeInstaller(readyInstall()), FakeRecognizer(true, "كلام مش واضح", 0.30))
        val r = NovaVoiceInput.dictate(ShortArray(1600))
        assertEquals("كلام مش واضح", r.text)
        assertTrue(r.keepAudio)
    }

    @Test fun aThrowingRecognizerIsTreatedAsNoTranscript() {
        NovaAsr.init(FakeInstaller(readyInstall()), object : AsrRecognizer {
            override fun isReady() = true
            override fun modelId() = "boom"
            override fun transcribe(samples: ShortArray, sampleRate: Int): Transcript =
                throw IllegalStateException("onnx session gone")
        })
        assertNull(NovaAsr.transcribe(ShortArray(1600)))
    }
}
