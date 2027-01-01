package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * speak: كل نتيجة من النظام ليها جملة، ومفيش «اتكلم» من غير onStart.
 */
class NativeSpeechSkillsTest {

    private class Fake(var said: NativeSpeechSkills.Said = NativeSpeechSkills.Said.Started(false)) :
        NativeSpeechSkills.Voice {
        val texts = ArrayList<String>()
        override fun say(text: String): NativeSpeechSkills.Said {
            texts.add(text)
            return said
        }
    }

    private fun run(v: Fake, args: Map<String, String>): Pair<Boolean, String> =
        NativeSpeechSkills.build(true, v).single().execute(args)

    @Test
    fun theToolIsOffWithoutAVoice() {
        assertEquals(0, NativeSpeechSkills.build(true, null).size)
        assertEquals(0, NativeSpeechSkills.build(false, Fake()).size)
        assertEquals(listOf("speak"), NativeSpeechSkills.build(true, Fake()).map { it.id })
    }

    @Test
    fun startedIsSaidAsStarted() {
        val v = Fake(NativeSpeechSkills.Said.Started(false))
        val (ok, text) = run(v, mapOf("text" to "أهلاً يا فتحي"))
        assertTrue(ok)
        assertEquals("النطق بدأ.", text)
        assertEquals(listOf("أهلاً يا فتحي"), v.texts)
    }

    @Test
    fun startedAndFinishedIsSaidSo() {
        val (ok, text) = run(Fake(NativeSpeechSkills.Said.Started(true)), mapOf("text" to "تمام"))
        assertTrue(ok)
        assertEquals("النطق بدأ وخلص.", text)
    }

    @Test
    fun noStartIsNotClaimedAsSpoken() {
        val (ok, text) = run(Fake(NativeSpeechSkills.Said.NotStarted), mapOf("text" to "حاجة"))
        assertTrue(!ok)
        assertTrue(text.contains("مش متأكد"))
        assertTrue(!text.contains("اتكلم"))
    }

    @Test
    fun anErrorCarriesTheSystemCode() {
        val (ok, text) = run(Fake(NativeSpeechSkills.Said.Failed(3)), mapOf("text" to "حاجة"))
        assertTrue(!ok)
        assertTrue(text.contains("كود 3"))
    }

    @Test
    fun noEngineIsSaidClearly() {
        val (ok, text) = run(Fake(NativeSpeechSkills.Said.NoVoice), mapOf("text" to "حاجة"))
        assertTrue(!ok)
        assertTrue(text.contains("مفيش محرك نطق"))
    }

    @Test
    fun emptyTextIsRefusedAndNothingIsSaid() {
        val v = Fake()
        val (ok, _) = run(v, mapOf("text" to "   "))
        assertTrue(!ok)
        assertTrue(v.texts.isEmpty())
        assertTrue(!run(v, emptyMap()).first)
    }
}
