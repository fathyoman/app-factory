package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** الرسالة الصوتية: ملف في التنزيلات، وقص النص، ومفيش «جاهز» من غير قراءة راجعة. */
class NativeVoiceNoteSkillsTest {

    private class Fake(var made: NativeVoiceNoteSkills.Made = NativeVoiceNoteSkills.Made.Saved("nova-voice-1.wav", "التنزيلات/Nova", 12345, false)) :
        NativeVoiceNoteSkills.Notes {
        val texts = ArrayList<String>()
        override fun make(text: String): NativeVoiceNoteSkills.Made {
            texts.add(text)
            return made
        }
    }

    private fun run(f: Fake, args: Map<String, String>) =
        NativeVoiceNoteSkills.build(true, f).single().execute(args)

    @Test
    fun theToolIsOffWithoutTheEngine() {
        assertEquals(0, NativeVoiceNoteSkills.build(true, null).size)
        assertEquals(0, NativeVoiceNoteSkills.build(false, Fake()).size)
        assertEquals(listOf("voice_note"), NativeVoiceNoteSkills.build(true, Fake()).map { it.id })
    }

    @Test
    fun aSavedNoteNamesTheFileAndSize() {
        val f = Fake()
        val (ok, text) = run(f, mapOf("text" to "أهلاً يا فتحي"))
        assertTrue(ok)
        assertTrue(text.contains("nova-voice-1.wav"))
        assertTrue(text.contains("12345"))
        assertTrue(text.contains("التنزيلات/Nova"))
        assertEquals(listOf("أهلاً يا فتحي"), f.texts)
    }

    @Test
    fun longTextIsCutAtTheLimitAndSaysSo() {
        val f = Fake()
        val long = "ا".repeat(NativeVoiceNoteSkills.MAX_CHARS + 50)
        val (ok, text) = run(f, mapOf("text" to long))
        assertTrue(ok)
        assertTrue(text.contains("اتقص"))
        assertEquals(NativeVoiceNoteSkills.MAX_CHARS, f.texts.single().length)
    }

    @Test
    fun anEmptyTextIsRefused() {
        val f = Fake()
        val (ok, _) = run(f, mapOf("text" to "   "))
        assertTrue(!ok)
        assertTrue(f.texts.isEmpty())
        assertTrue(!run(f, emptyMap()).first)
    }

    @Test
    fun noEngineIsSaidClearly() {
        val (ok, text) = run(Fake(NativeVoiceNoteSkills.Made.NoVoice), mapOf("text" to "حاجة"))
        assertTrue(!ok)
        assertTrue(text.contains("مفيش محرك نطق"))
    }

    @Test
    fun aFailureCarriesItsOwnReason() {
        val (ok, text) = run(
            Fake(NativeVoiceNoteSkills.Made.Failed("الملف اتكتب بس القراءة الراجعة مش مطابقة، فما اعتبرتوش جاهز.")),
            mapOf("text" to "حاجة")
        )
        assertTrue(!ok)
        assertTrue(text.contains("القراءة الراجعة"))
    }
}
