package com.builder.htmlapp.access

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Labs: «نجحت» لازم تكون من نتيجة حقيقية، مش من كلمات في النص.
 *
 * العيب اللي كان في الشات: `out.contains("مش") && out.contains("مقدر")`. نص زي «مفيش روت» أو
 * «الشيزوكو مش شغال» كان بيتقري نجاح، والرفض بيتقري نجاح برضه.
 */
class LabsOutcomeTest {

    @Test
    fun aCleanRunIsASuccess() {
        assertTrue(LabsOutcome.ok(failed = false, refused = false))
    }

    @Test
    fun aFailedShellCommandIsNotASuccessEvenIfTheWordsLookFine() {
        assertFalse(LabsOutcome.ok(failed = true, refused = false))
    }

    @Test
    fun aRefusedActionIsNotASuccess() {
        assertFalse(LabsOutcome.ok(failed = false, refused = true))
    }
}
