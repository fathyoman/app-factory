package com.builder.htmlapp.localbrain

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Where the owner's tier choice is saved, and in what order.
 *
 * The page saves the choice, calls setTier and refreshes the row 250 ms later, reading the saved tier
 * back. When setTier saved AFTER the engine unload, a slow unload meant the refresh read the old
 * tier, the switch snapped back and the tap looked ignored. The order is the fix, and an order is
 * invisible to a compiler, so it is read out of the source here: this test fails if the save moves
 * after the unload again.
 */
class BrainTierPersistTest {

    private fun source(rel: String): String {
        var d = File("").absoluteFile
        while (d.parentFile != null && !File(d, "gradle.properties").exists()) d = d.parentFile
        val f = File(d, rel)
        assertTrue("$rel is missing", f.exists())
        return f.readText()
    }

    private fun setTierBody(): String {
        val text = source("app/src/main/java/com/builder/htmlapp/localbrain/NovaBrain.kt")
        val start = text.indexOf("fun setTier(")
        assertTrue("setTier is gone", start > 0)
        var depth = 0
        var i = text.indexOf('{', start)
        val from = i
        while (i < text.length) {
            if (text[i] == '{') depth++
            if (text[i] == '}') { depth--; if (depth == 0) break }
            i++
        }
        return text.substring(from, i + 1)
    }

    @Test
    fun the_choice_is_saved_before_the_engine_is_unloaded() {
        val body = setTierBody()
        val save = body.indexOf("setTierOverride")
        val unload = body.indexOf("GgufBrain.unload()")
        assertTrue("setTier no longer saves the choice", save > 0)
        assertTrue("setTier no longer unloads the engine", unload > 0)
        assertTrue("the choice is saved after the unload again, so a slow unload undoes the tap", save < unload)
    }

    @Test
    fun setTier_refuses_a_tier_that_is_not_a_pin() {
        val body = setTierBody()
        assertTrue("setTier no longer checks the tier against the pins", body.contains("BrainPins.byTier"))
        assertTrue("setTier no longer normalises the tier", body.contains("lowercase()"))
    }

    @Test
    fun the_download_target_is_the_choice_not_the_running_fallback() {
        val gguf = source("app/src/main/java/com/builder/htmlapp/localbrain/GgufBrain.kt")
        val start = gguf.indexOf("fun pinForJob(")
        assertTrue("pinForJob is gone", start > 0)
        val body = gguf.substring(start, minOf(gguf.length, start + 400))
        assertTrue("the download job no longer takes the chosen tier", body.contains("BrainPins.downloadTarget"))
    }
}
