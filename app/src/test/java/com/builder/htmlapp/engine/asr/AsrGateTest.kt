package com.builder.htmlapp.engine.asr

import com.builder.htmlapp.engine.asr.AsrGate
import com.builder.htmlapp.engine.asr.AsrPlan
import com.builder.htmlapp.engine.asr.Transcript
import com.builder.htmlapp.engine.asr.VoiceRetention
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AsrGateTest {

    @Test fun goodTranscriptGoesAloneAndAudioStaysHome() {
        val plan = AsrGate.plan(Transcript("النهاردة فيه معرض في المكتبة", 0.91, "nawah-asr-60m-int8"))
        assertTrue(plan is AsrPlan.TextOnly)
        assertEquals("النهاردة فيه معرض في المكتبة", (plan as AsrPlan.TextOnly).text)
    }

    @Test fun lowConfidenceSendsTextAndAudio() {
        val plan = AsrGate.plan(Transcript("كلام مش واضح", 0.42))
        assertTrue(plan is AsrPlan.TextAndAudio)
        val p = plan as AsrPlan.TextAndAudio
        assertEquals("كلام مش واضح", p.text)
        assertTrue(p.reason.contains("0.42"))
    }

    @Test fun thresholdIsExact() {
        assertTrue(AsrGate.plan(Transcript("كلام واضح", AsrGate.MIN_CONFIDENCE)) is AsrPlan.TextOnly)
        assertTrue(AsrGate.plan(Transcript("كلام واضح", AsrGate.MIN_CONFIDENCE - 0.01)) is AsrPlan.TextAndAudio)
    }

    @Test fun noTranscriptSendsAudio() {
        assertTrue(AsrGate.plan(null) is AsrPlan.AudioOnly)
    }

    @Test fun emptyOrNoiseTranscriptSendsAudio() {
        assertTrue(AsrGate.plan(Transcript("", 0.99)) is AsrPlan.AudioOnly)
        assertTrue(AsrGate.plan(Transcript("   ", 0.99)) is AsrPlan.AudioOnly)
        assertTrue(AsrGate.plan(Transcript("ا", 0.99)) is AsrPlan.AudioOnly)
    }

    @Test fun shortRealWordIsKept() {
        assertTrue(AsrGate.plan(Transcript("أيوه", 0.80)) is AsrPlan.TextOnly)
    }

    @Test fun missingModelStillSendsAudio() {
        val plan = AsrGate.unavailable("model missing")
        assertTrue(plan is AsrPlan.AudioOnly)
        assertEquals("model missing", (plan as AsrPlan.AudioOnly).reason)
    }

    @Test fun retentionKeepsNewest() {
        val files = (1..30).map { Pair("voice-%013d-0001.ogg".format(it.toLong()), 10L * 1024 * 1024) }
        val doomed = VoiceRetention.toDelete(files, maxBytes = 100L * 1024 * 1024, keepNewest = 20)
        assertEquals(10, doomed.size)
        assertTrue(doomed.none { it.contains("030") })
        assertTrue(doomed.any { it.contains("001") })
    }

    @Test fun retentionDeletesNothingWhenSmall() {
        val files = (1..5).map { Pair("voice-%013d-0001.ogg".format(it.toLong()), 1024L) }
        assertTrue(VoiceRetention.toDelete(files, maxBytes = 100L * 1024 * 1024, keepNewest = 20).isEmpty())
    }
}
