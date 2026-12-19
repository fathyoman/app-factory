package com.builder.htmlapp.engine

import com.builder.htmlapp.localbrain.BrainPins
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The download and the engine have to agree on one file.
 *
 * `/model download` wrote to `filesDir/models` while the brain loaded
 * `getExternalFilesDir(null)/models`: the download finished and the model still read as missing.
 * These checks are source-level because the paths come from an Android Context, which a JVM test
 * cannot build; what they pin is that there is one definition and that no call site builds its own.
 */
class ModelPathTest {

    private fun source(rel: String): String? {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val f = File(dir, rel)
            if (f.isFile) return f.readText()
            dir = dir.parentFile
        }
        return null
    }

    @Test
    fun the_download_destination_is_the_file_the_brain_loads() {
        val src = source("app/src/main/java/com/builder/htmlapp/engine/ModelFetch.kt")
        assertTrue("ModelFetch.kt was not found from " + System.getProperty("user.dir"), src != null)
        val body = src!!.substringAfter("fun destFor(ctx: android.content.Context): File =")
            .substringBefore("fun command(")
        assertTrue("the destination must be the brain's own file: " + body.take(160),
            body.contains("GgufBrain.modelFile(ctx"))
        assertTrue("and for the pinned tier, not a name typed here: " + body.take(160),
            body.contains("BrainPins.SMALL"))
        assertFalse("it must not build a models directory of its own", body.contains("\"models\""))
    }

    @Test
    fun nothing_else_builds_a_model_path_from_files_dir() {
        listOf(
            "app/src/main/java/com/builder/htmlapp/engine/ModelFetch.kt",
            "app/src/main/java/com/builder/htmlapp/NovaModel.java",
            "app/src/main/java/com/builder/htmlapp/NovaCommands.java",
            "app/src/main/java/com/builder/htmlapp/MainActivity.java"
        ).forEach { rel ->
            val src = source(rel) ?: return@forEach
            assertFalse("$rel still builds the model path from getFilesDir(): " +
                src.substringAfter("destFor(", "").take(40), src.contains("destFor(getFilesDir())"))
            assertFalse("$rel still passes getFilesDir() to the /model command", src.contains("command(ctx.getFilesDir()"))
        }
    }

    @Test
    fun the_file_name_and_size_still_come_from_the_pin() {
        assertEquals("the downloader's file name must be the pinned one",
            BrainPins.SMALL.file, LlamaModel.FILE_NAME)
        assertEquals("and the size the download verifies against", BrainPins.SMALL.bytes, LlamaModel.SIZE_BYTES)
        assertEquals("and the hash", BrainPins.SMALL.sha256, LlamaModel.SHA256)
    }
}
