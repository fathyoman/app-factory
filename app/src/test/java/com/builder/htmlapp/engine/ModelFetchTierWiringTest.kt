package com.builder.htmlapp.engine

import com.builder.htmlapp.localbrain.BrainPins
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertFalse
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
    fun the_command_downloads_the_bytes_of_the_tier_it_names() {
        /* العيب: `command` كان بينادي `start(d)` بالافتراضيات (حجم وبصمة الـ٠.٦B) والمسار بتاع
           التير المختار، فبينزّل ملف ٠.٦B ويسميه باسم التير التاني، يقول «اتحقق»، والشاشة تقول
           «مش منزّل». الحجم والبصمة لازم يبقوا بتوع نفس الـpin اللي المسار بتاعه. */
        val src = read("app/src/main/java/com/builder/htmlapp/engine/ModelFetch.kt")
        val at = src.indexOf("if (a == \"download\"")
        assertTrue("فرع التنزيل اختفى", at > 0)
        val branch = src.substring(at, minOf(src.length, at + 500))
        assertTrue("لازم ياخد الـpin المختار: " + branch.take(200), branch.contains("val pin = target(ctx)"))
        assertTrue("الحجم من نفس الـpin", branch.contains("size = pin.bytes"))
        assertTrue("والبصمة من نفس الـpin", branch.contains("sha256 = pin.sha256"))
        assertFalse("مايرجعش للافتراضي", branch.contains("return start(d)\n"))
    }

    @Test
    fun the_help_text_names_the_model_that_will_be_downloaded() {
        val src = read("app/src/main/java/com/builder/htmlapp/engine/ModelFetch.kt")
        assertTrue("the /model line no longer names the model", src.contains("pin.model"))
        assertTrue("the /model line no longer names the size", src.contains("pin.sizeLabel()"))
    }

    @Test
    fun the_shared_brain_validates_the_same_pinned_file_it_loads() {
        val brain = read("app/src/main/java/com/builder/htmlapp/localbrain/GgufBrain.kt")
        val engine = read("app/src/main/java/com/builder/htmlapp/localbrain/GgufEngine.kt")
        val adapter = read("app/src/main/java/com/builder/htmlapp/engine/GgufBrainModelClient.kt")
        assertTrue("GgufBrain must resolve one file from its selected pin", brain.contains("modelFile(ctx, pin)"))
        assertTrue("the engine must verify the exact pin before native load", engine.contains("GgufCheck.check(candidate, pin).ok"))
        assertTrue("agent generation must reuse the same GgufBrain manager", adapter.contains("GgufBrain.manager(app).generate(system, user)"))
        val commands = read("app/src/main/java/com/builder/htmlapp/NovaCommands.java")
        val activity = read("app/src/main/java/com/builder/htmlapp/MainActivity.java")
        assertFalse("NovaCommands must not recreate a fixed-size JNI model", commands.contains("LlamaModel.SIZE_BYTES"))
        assertFalse("MainActivity must not recreate a fixed-size JNI model", activity.contains("LlamaModel.SIZE_BYTES"))
    }
}
