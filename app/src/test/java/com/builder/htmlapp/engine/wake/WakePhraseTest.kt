package com.builder.htmlapp.engine.wake

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The wake phrase has to survive how a recogniser writes it, and must not fire on a sentence that
 * merely mentions the name.
 *
 * «يا نَوْفَا» و«يا نوفا» و«يانوفا» هي نفس الكلمة؛ «قولت لنوفا إن...» مش نداء.
 */
class WakePhraseTest {

    @Test
    fun the_ways_a_recogniser_writes_the_name_are_the_same_phrase() {
        listOf("يا نوفا", "يا نَوْفَا", "يا نَوفى", "يانوفا", "يا نوفي", "نوفا").forEach {
            assertTrue("did not match: " + it, WakePhrase.matches(it))
        }
    }

    @Test
    fun a_phrase_in_the_middle_of_a_sentence_does_not_wake_it() {
        assertFalse(WakePhrase.matches("قولت لنوفا إن المشروع خلص"))
        assertFalse(WakePhrase.matches("امبارح كلمت نوفا"))
        assertFalse(WakePhrase.matches(""))
        assertFalse(WakePhrase.matches("   "))
    }

    @Test
    fun the_command_after_the_phrase_comes_back_alone() {
        assertEquals("افتح النت", WakePhrase.strip("يا نوفا افتح النت"))
        assertEquals("افتح النت", WakePhrase.strip("يا نَوْفَا، افتح النت!"))
        assertEquals("", WakePhrase.strip("يا نوفا"))
        assertNull(WakePhrase.strip("افتح النت"))
    }

    @Test
    fun normalisation_folds_the_variants_and_drops_punctuation() {
        /* ى folds to ي, so this is the «يا نوفي» variant, which the phrase list carries. */
        assertEquals("يا نوفي", WakePhrase.normalize("يَا نَوْفَى!"))
        assertEquals("احمد", WakePhrase.normalize("أحمد"))
        assertEquals("مدرسه", WakePhrase.normalize("مدرسة"))
        assertEquals("nova", WakePhrase.normalize("NOVA"))
    }

    @Test
    fun the_phrase_list_is_the_one_the_screen_shows() {
        assertTrue(WakePhrase.PHRASES.isNotEmpty())
        assertEquals("يا نوفا", WakePhrase.PHRASES.first())
    }
}
