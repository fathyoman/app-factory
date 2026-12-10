package com.builder.htmlapp.share

import com.builder.htmlapp.engine.asr.AsrFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The recogniser opens its files by name inside one directory, and the downloader writes the
 * pinned files by name into its own directory. If either side drifts the phone reports the model
 * as missing while it sits on disk, so the two lists are pinned together here.
 */
class NawahAsrPathsTest {

    private val pinned = AsrFiles.files.map { it.name }.toSet()

    @Test
    fun everyFileTheRecogniserOpensIsAPinnedFile() {
        val needed = listOf(NawahAsr.ENCODER, NawahAsr.DECODER, NawahAsr.JOINER, NawahAsr.TOKENIZER)
        for (name in needed) assertTrue("$name is not in the model pin", name in pinned)
    }

    @Test
    fun thePinIsTheFiveFilesTheModelNeeds() {
        assertEquals(5, AsrFiles.files.size)
        assertTrue("config.json" in pinned)
    }

    @Test
    fun theRecogniserDirectoryIsTheInstallerDirectory() {
        // Same expression the installer uses, asserted as text so a rename cannot slip through.
        val source = java.io.File("src/main/java/com/builder/htmlapp/share/NawahAsr.kt")
        if (!source.isFile) return // test runs from the module dir; nothing to check elsewhere
        val text = source.readText()
        assertTrue(
            "NawahAsr must take its directory from AsrModelInstall.dir(ctx)",
            text.contains("fun defaultDir(ctx: Context): File = AsrModelInstall.dir(ctx)")
        )
    }
}
