package com.builder.htmlapp.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الحوار: سؤال مفتوح، جواب واحد، ووقت انتهاء.
 */
class VoiceDialogTest {

    private var now = 1_000L
    private val dialog = VoiceDialog { now }

    @Test
    fun aCommandWithNoQuestionIsHandedOn() {
        val act = dialog.consider("اتصل بماما", heardByGate = true)
        assertTrue(act is VoiceDialog.Act.Handle)
        assertEquals("اتصل بماما", (act as VoiceDialog.Act.Handle).text)
    }

    @Test
    fun aGateDropNeverBecomesACommand() {
        assertEquals(VoiceDialog.Act.Ignore, dialog.consider("اتصل بماما", heardByGate = false))
    }

    @Test
    fun yesAnswersTheOpenQuestion() {
        dialog.asked("يا فتحي، أتصل بماما؟", "c1")
        val act = dialog.consider("أيوه", heardByGate = true)
        assertTrue(act is VoiceDialog.Act.Answer)
        val a = act as VoiceDialog.Act.Answer
        assertTrue(a.yes)
        assertEquals("c1", a.confirmId)
        /* السؤال اتقفل: الجملة اللي بعدها أمر جديد مش جواب تاني. */
        assertEquals(VoiceDialog.Phase.IDLE, dialog.phase())
    }

    @Test
    fun noCancels() {
        dialog.asked("يا فتحي، أتصل بماما؟", "c2")
        val a = dialog.consider("لأ بلاش", heardByGate = true) as VoiceDialog.Act.Answer
        assertEquals(false, a.yes)
    }

    @Test
    /*
     * ٢٦ ديسمبر (مراجعة): جواب مش مفهوم («ممكن بعد شوية») كان بيتشال في صمت. دلوقتي السؤال
     * بيتقفل والجملة بتتعامل أمر جديد، عشان «بعد شوية» أو «قصدي كذا» تتنفّذ بدل ما تضيع.
     */
    fun anUnclearAnswerReleasesTheQuestion() {
        dialog.asked("يا فتحي، أتصل بماما؟", "c3")
        val act = dialog.consider("ممكن بعد شوية", heardByGate = true)
        assertTrue("an unclear answer is not a yes or a no", act !is VoiceDialog.Act.Answer)
        assertEquals("and the question is closed, not left hanging", VoiceDialog.Phase.IDLE, dialog.phase())
        assertTrue("the words are handled as a fresh command", act is VoiceDialog.Act.Handle)
    }

    @Test
    fun anAnswerAfterTheDeadlineIsNotAnAnswer() {
        dialog.asked("يا فتحي، أتصل بماما؟", "c4", nowMs = now)
        now += VoiceDialog.TIMEOUT_MS + 1
        /* متأخر: ما بيتنفّذش كتأكيد، والجملة بتتعامل أمر جديد. */
        val act = dialog.consider("أيوه", heardByGate = true)
        assertTrue(act is VoiceDialog.Act.Handle)
        assertNull(dialog.currentAsk())
    }

    @Test
    fun clearEndsTheQuestion() {
        dialog.asked("سؤال", "c5")
        dialog.clear()
        assertEquals(VoiceDialog.Phase.IDLE, dialog.phase())
    }
}
