package com.builder.htmlapp.engine.tts

import org.junit.Assert.assertEquals
import org.junit.Test

/** The counted numeral takes its short shape, and a number that counts nothing keeps its own. */
class ArzNumbersTest {

    @Test
    fun a_counted_number_takes_the_short_shape() {
        assertEquals("تلات كتب", ArzNumbers.shortForms("3 كتب"))
        assertEquals("خمس تلاف", ArzNumbers.shortForms("5 تلاف"))
        assertEquals("عندي تلات كتب", ArzNumbers.shortForms("عندي 3 كتب"))
        assertEquals("تلات كتب", ArzNumbers.shortForms("تلاتة كتب"))
        assertEquals("عشر أيام", ArzNumbers.shortForms("عشرة أيام"))
        assertEquals("تمن ساعات", ArzNumbers.shortForms("تمانية ساعات"))
    }

    @Test
    fun a_number_that_counts_nothing_is_left_alone() {
        assertEquals("عايز خمسة", ArzNumbers.shortForms("عايز خمسة"))
        assertEquals("خمسة", ArzNumbers.shortForms("خمسة"))
        /* a pause ends the phrase, so the numeral before it counts nothing */
        assertEquals("خمسة، وبعدين", ArzNumbers.shortForms("خمسة، وبعدين"))
        /* 11 and up have no short shape */
        assertEquals("20 ديسمبر", ArzNumbers.shortForms("20 ديسمبر"))
        /* a clock reading is not a counted noun: الساعة 7 is sˈabʕa, not sˈabʕ */
        assertEquals("الساعة 7 وربع", ArzNumbers.shortForms("الساعة 7 وربع"))
    }
}
