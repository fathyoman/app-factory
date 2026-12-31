package com.builder.htmlapp.engine.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The voice registry has to be checkable without the model on disk: ids unique, hashes real, the
 * default voice present, and the numbers the download checks against stated once.
 *
 * A file that is "pinned" with a size and no hash, or a hash that is not 64 hex characters, is the
 * failure this catches — a wrong hash refuses a good download, and a made-up one accepts a bad file.
 */
class TtsPinsTest {

    private val models = TtsPins.MODELS

    @Test
    fun every_model_has_a_unique_id_and_a_licence() {
        assertTrue("the registry is empty", models.isNotEmpty())
        assertEquals("ids must be unique", models.size, models.map { it.id }.toSet().size)
        models.forEach { m ->
            assertTrue("${m.id} has no licence written down", m.license.isNotBlank())
            assertTrue("${m.id} has no repo", m.repo.contains("/"))
            assertTrue("${m.id} must pin a commit, not a branch: ${m.revision}", Regex("[0-9a-f]{40}").matches(m.revision))
        }
    }

    @Test
    fun the_default_voice_is_the_female_one_and_it_exists() {
        val m = TtsPins.default()
        /* 2026-12-30: the owner's default is the Levantine voice. The Egyptian model is still in the
           registry, and its own numbers are checked below instead of through the default. */
        assertEquals("the default model is the Levantine one", TtsPins.LEVANTINE.id, m.id)
        assertEquals("the default voice must exist in the voice list", 1, m.defaultVoiceValue())
        assertEquals("female is voice 1", "lv_female", m.defaultVoice)
        assertEquals("the male voice stays available as a choice", 0, m.voiceValue("lv_male"))
        assertEquals("24 kHz is what the graph outputs", 24000, m.sampleRate)

        val egy = TtsPins.EGYPTIAN
        assertEquals("female is voice 1 in the Egyptian model too", "arzcs_female", egy.defaultVoice)
        /* config.json lists ["arzcs_male", "arzcs_female"] and the measured female is 1, so the number is
           the 0-based index: male is 0. */
        assertEquals("the male voice stays available as a choice", 0, egy.voiceValue("arzcs_male"))
    }

    @Test
    fun every_pinned_file_states_a_size_and_a_real_hash() {
        models.forEach { m ->
            assertTrue("${m.id} has no files", m.files.isNotEmpty())
            m.files.forEach { f ->
                assertTrue("${f.name} has no size", f.bytes > 0L)
                if (f.hasHash()) {
                    assertTrue("${f.name} hash is not 64 lowercase hex: ${f.sha256}",
                        Regex("[0-9a-f]{64}").matches(f.sha256))
                } else {
                    assertTrue("${f.name} is pinned by size only, which must be said: '${f.sha256}'", f.sha256.isEmpty())
                }
            }
            assertTrue("the model itself must carry a sha256, not only a size",
                m.onnx() != null && m.onnx()!!.hasHash())
        }
    }

    @Test
    fun the_numbers_are_the_ones_the_publisher_states() {
        val m = TtsPins.EGYPTIAN
        val onnx = m.onnx()
        assertNotNull(onnx)
        /* Read from the Hugging Face API on 2026-12-20 at the pinned revision. */
        assertEquals(27_285_164L, onnx!!.bytes)
        assertEquals("f3099dc042bfb9c66d0f61802c23e11c0f601102c618a751deb3dee4e8716a64", onnx.sha256)
        /* The phonemiser is not one of them: libarzphon.so is built into the APK and its data ships
           as the arz-esp.zip asset, both from the tar pinned in scripts/fetch-arz-espeak.sh. Listing
           the tar here made the download plan wait forever for a file no runtime path reads. */
        assertNull("the phonemiser's tar is a build input, not a download", m.file("espeak-ng-arz.tar.gz"))
        assertEquals("every file is named by the registry, not by the caller", 2, m.names().size)
        assertEquals(
            setOf("tiny-voca-neural-egyptian-fp32.onnx", "config.json"),
            m.names().toSet()
        )
    }

    @Test
    fun the_download_url_points_at_the_pinned_commit() {
        val m = TtsPins.EGYPTIAN
        val url = m.onnx()!!.url(m)
        assertTrue("the url must resolve inside the pinned revision: $url", url.contains(m.revision))
        assertTrue("and inside the repo: $url", url.contains(m.repo))
        assertTrue("and name the file: $url", url.endsWith(m.onnx()!!.name))
    }
}
