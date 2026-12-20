package com.builder.htmlapp.engine.wake

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The two things that can go wrong between the recorder and the model: the byte order, and calling
 * the model when there is nothing to recognise.
 *
 * The recogniser itself is the app's Arabic model and is exercised where it lives; here the model is
 * not ready, which is the state the test machine is in, and that must answer "" instead of throwing
 * into the wake loop.
 */
class WakeTranscriberTest {

    @Test
    fun little_endian_bytes_become_the_samples_that_went_in() {
        val pcm = byteArrayOf(
            0x00, 0x00,
            0xFF.toByte(), 0x7F,
            0x00, 0x80.toByte(),
            0x10, 0x00
        )
        assertArrayEquals(shortArrayOf(0, 32767, -32768, 16), WakeTranscriber.toShorts(pcm))
    }

    @Test
    fun a_trailing_odd_byte_is_dropped_not_read_as_a_sample() {
        val pcm = byteArrayOf(0x10, 0x00, 0x22)
        assertEquals(1, WakeTranscriber.toShorts(pcm).size)
    }

    @Test
    fun nothing_to_recognise_is_an_empty_string_not_an_exception() {
        assertEquals("", WakeTranscriber.transcribe(ByteArray(0)))
        /* NovaAsr is one object for the whole app, so another test may have left a recogniser in it.
           This test is about "no recogniser", so it says so instead of assuming the order the tests
           ran in -- that assumption is what failed on CI while it passed here. */
        com.builder.htmlapp.engine.asr.NovaAsr.init(null, null)
        assertEquals(false, com.builder.htmlapp.engine.asr.NovaAsr.ready())
        assertEquals("", WakeTranscriber.transcribe(byteArrayOf(1, 2, 3, 4)))
    }
}
