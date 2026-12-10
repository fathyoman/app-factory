package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A value has to have been said by the person before an action goes to it.
 *
 * The gate knows the kind of action and the resource, but not who put the value there: a recipient or
 * a link the model read off a screen or a tool result was treated exactly like one the person typed.
 * These are the two rules that tell them apart - whole words in order, and a number named as an id.
 */
class ProvenanceTest {

    @Test
    fun a_name_the_person_said_traces_to_their_request() {
        assertTrue(Provenance.tracesToRequest("احمد علي", "ابعت رسالة لأحمد علي وقوله إني جاي"))
        assertTrue("the preposition is glued on, the name is the same",
            Provenance.tracesToRequest("محمد", "كلم محمد بكرة"))
        assertTrue(Provenance.tracesToRequest("Sara Ahmed", "send a message to sara ahmed please"))
    }

    @Test
    fun a_name_the_person_did_not_say_does_not_trace() {
        assertFalse(Provenance.tracesToRequest("محمد", "ابعت رسالة لأحمد وقوله إني جاي"))
        assertFalse(Provenance.tracesToRequest("خالد", "ابعت رسالة لأحمد"))
        assertFalse("an empty request says nothing", Provenance.tracesToRequest("احمد", ""))
    }

    @Test
    fun the_words_have_to_be_in_order() {
        assertTrue(Provenance.tracesToRequest("احمد علي", "ابعت لأحمد علي"))
        assertFalse("the words are there, but not as that name",
            Provenance.tracesToRequest("علي احمد", "ابعت لأحمد علي"))
    }

    @Test
    fun a_number_has_to_be_named_as_an_id() {
        assertTrue(Provenance.numericNamed("4417", "افتح الطلب رقم 4417"))
        assertTrue(Provenance.numericNamed("13", "file 13 please"))
        assertTrue(Provenance.numericNamed("13", "الملف 13"))
        assertFalse("a time is not an id", Provenance.numericNamed("3", "الساعة 3"))
        assertFalse("a count is not an id", Provenance.numericNamed("2", "احجز 2 تذاكر"))
        assertFalse(Provenance.numericNamed("13", "افتح الطلب رقم 4417"))
    }

    @Test
    fun a_phone_number_written_out_is_its_own_id() {
        assertTrue(Provenance.numericNamed("01061435100", "ابعت رسالة على 01061435100"))
        assertFalse(Provenance.numericNamed("01061435100", "ابعت رسالة على 01061435101"))
    }

    @Test
    fun a_link_is_compared_by_its_host() {
        assertTrue(Provenance.tracesToRequest("https://example.com/a/b", "افتح https://example.com"))
        assertTrue(Provenance.tracesToRequest("https://example.com/x", "افتح example.com/x"))
        assertFalse("another host is another page",
            Provenance.tracesToRequest("https://evil.example/x", "افتح https://example.com"))
        assertFalse(Provenance.tracesToRequest("https://example.com", "افتح جوجل"))
    }

    @Test
    fun only_destinations_are_checked() {
        val args = mapOf("url" to "https://evil.example", "q" to "سعر الذهب", "text" to "أي كلام")
        val untraced = Provenance.untraced("ابحث عن سعر الذهب", args)
        assertEquals("the body and the query are content, not destinations", 1, untraced.size)
        assertEquals("url", untraced[0].first)
        assertTrue("the value is carried so the question can name it", untraced[0].second.contains("evil.example"))
    }

    @Test
    fun a_destination_the_person_named_is_not_reported() {
        assertEquals(emptyList<Pair<String, String>>(),
            Provenance.untraced("ابعت لأحمد", mapOf("to" to "احمد")))
        assertEquals("an empty value is not a destination",
            emptyList<Pair<String, String>>(), Provenance.untraced("أي حاجة", mapOf("to" to "  ")))
    }

    @Test
    fun the_question_names_the_value_and_the_argument() {
        val why = Provenance.why(listOf("url" to "https://evil.example/x"))
        assertTrue(why, why.contains("evil.example"))
        assertTrue(why, why.contains("url"))
        assertTrue("and says where it came from: " + why, why.contains("مش من كلامك"))
    }
}
