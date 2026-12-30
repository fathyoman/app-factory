package com.builder.htmlapp.localbrain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The busy answer carries a "wedged" flag, and the page turns it into «اقفل نوفا وافتحها من جديد».
 * Loading the model into RAM produces no tokens, so a slow load used to read as a wedged call and the
 * owner was told the app was stuck while it was only loading. These are the cases that separate them.
 */
class WedgedNowTest {

    private val firstToken = NovaBrain.FIRST_TOKEN_MS
    private val wedge = NovaBrain.WEDGE_MS

    @Test
    fun aLoadIsNeverWedgedHoweverLongItTakes() {
        assertFalse(wedgedNow(ageMs = firstToken + 5_000, tokens = 0, loading = true))
        assertFalse(wedgedNow(ageMs = wedge + 60_000, tokens = 0, loading = true))
    }

    @Test
    fun aGenerationWithNoFirstTokenAfterTheFirstTokenWindowIsWedged() {
        assertTrue(wedgedNow(ageMs = firstToken + 1, tokens = 0, loading = false))
    }

    @Test
    fun aGenerationThatIsStillProducingTokensIsNotWedgedUntilTheWedgeWindow() {
        assertFalse(wedgedNow(ageMs = firstToken + 30_000, tokens = 40, loading = false))
        assertTrue(wedgedNow(ageMs = wedge + 1, tokens = 40, loading = false))
    }

    @Test
    fun aYoungJobIsNotWedged() {
        assertFalse(wedgedNow(ageMs = 2_000, tokens = 0, loading = false))
    }
}
