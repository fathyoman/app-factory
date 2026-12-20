package com.builder.htmlapp.engine

import com.builder.htmlapp.localbrain.BrainPins
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * `/model download` has to fetch the tier the owner picked, not a fixed one.
 *
 * The bug was a hard-coded light tier in the download path: after choosing the strong model, the
 * command downloaded the light one and the screen called that "the model". The guard that follows a
 * download had the same constant, so a correct file would also have failed the check.
 *
 * The decision itself is [BrainPins.downloadTarget], which is plain Kotlin and runs here for real.
 * What ModelFetch does with it cannot run in a JVM test (it needs a Context and the network), so that
 * half is read out of the source.
 */
class ModelFetchTierWiringTest {

    private fun read(rel: String): String {
        var d = File("").absoluteFile
        while (d.parentFile != null && !File(d, "gradle.properties").exists()) d = d.parentFile
        val f = File(d, rel)
        assertTrue("$rel is missing", f.exists())
        return f.readText()
    }

    @Test
    fun the_download_target_follows_the_chosen_tier() {
        assertEquals(BrainPins.TIER_POWER, BrainPins.downloadTarget(BrainPins.TIER_POWER, BrainPins.SMALL).tier)
        assertEquals(BrainPins.TIER_MEDIUM, BrainPins.downloadTarget("1.7b", BrainPins.SMALL).tier)
        assertSame("with no choice the automatic pick must win", BrainPins.SMALL, BrainPins.downloadTarget(null, BrainPins.SMALL))
        assertSame("an empty choice is not a tier", BrainPins.SMALL, BrainPins.downloadTarget("  ", BrainPins.SMALL))
    }

    @Test
    fun the_download_path_uses_the_chosen_tier() {
        val src = read("app/src/main/java/com/builder/htmlapp/engine/ModelFetch.kt")
        assertTrue("destFor no longer resolves the target tier", src.contains("fun destFor(ctx: android.content.Context): File =\n        com.builder.htmlapp.localbrain.GgufBrain.modelFile(ctx, target(ctx))"))
        assertTrue("sizeOf no longer follows the target", src.contains("fun sizeOf(ctx: android.content.Context): Long = target(ctx).bytes"))
        assertTrue("shaOf no longer follows the target", src.contains("fun shaOf(ctx: android.content.Context): String = target(ctx).sha256"))
        /* The doc comment is allowed to name the old constant; a line of code is not. */
        val code = src.lines().filter { it.contains("BrainPins.SMALL") && !it.trim().startsWith("*") && !it.trim().startsWith("//") }
        assertTrue("the download path is back to a fixed tier: " + code, code.isEmpty())
    }

    @Test
    fun the_help_text_names_the_model_that_will_be_downloaded() {
        val src = read("app/src/main/java/com/builder/htmlapp/engine/ModelFetch.kt")
        assertTrue("the /model line no longer names the model", src.contains("pin.model"))
        assertTrue("the /model line no longer names the size", src.contains("pin.sizeLabel()"))
    }

    @Test
    fun the_guard_after_the_download_checks_the_same_file() {
        val commands = read("app/src/main/java/com/builder/htmlapp/NovaCommands.java")
        assertTrue("NovaCommands still checks the fixed pin", !commands.contains("LlamaModel.SIZE_BYTES"))
        assertTrue("NovaCommands lost the size guard", commands.contains("ModelDownloadController.sizeOf(ctx)"))
        assertTrue("NovaCommands lost the hash guard", commands.contains("ModelDownloadController.shaOf(ctx)"))
        val activity = read("app/src/main/java/com/builder/htmlapp/MainActivity.java")
        assertTrue("MainActivity still checks the fixed pin", !activity.contains("LlamaModel.SIZE_BYTES"))
        assertTrue("MainActivity lost the size guard", activity.contains("ModelDownloadController.sizeOf(MainActivity.this)"))
    }
}
