package com.builder.htmlapp.engine.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The install plan has to be stated before anything is fetched: which files, from which commit, into
 * which folder, and how the app knows a voice is really there.
 */
class TtsInstallTest {

    private fun base(): File = File(System.getProperty("java.io.tmpdir"), "nova-tts-test-" + System.nanoTime())

    @Test
    fun the_plan_covers_every_pinned_file_in_the_model_folder() {
        val base = base()
        val model = TtsPins.default()
        val plan = TtsInstall.plan(base, model)
        assertEquals("every file in the registry must appear once", model.files.size, plan.size)
        assertEquals(model.files.map { it.name }.toSet(), plan.map { it.file.name }.toSet())
        plan.forEach { step ->
            assertTrue("${step.dest} must sit in the model's folder", step.dest.parentFile == TtsInstall.dirFor(base, model))
            assertTrue("the url must name the pinned commit: ${step.url}", step.url.contains(model.revision))
            assertTrue("and the repo: ${step.url}", step.url.contains(model.repo))
            assertTrue("and the file: ${step.url}", step.url.endsWith("/" + step.file.name))
        }
    }

    @Test
    fun nothing_is_installed_until_every_file_is_the_pinned_size() {
        val base = base()
        val model = TtsPins.default()
        assertFalse(TtsInstall.installed(base, model))
        assertEquals(model.files.size, TtsInstall.missing(base, model).size)

        val dir = TtsInstall.dirFor(base, model)
        dir.mkdirs()
        /* All but one file at the right size. */
        model.files.drop(1).forEach { f ->
            val out = File(dir, f.name)
            out.writeBytes(ByteArray(f.bytes.toInt().coerceAtMost(16)))
            /* Write the declared length without holding the bytes in memory. */
            java.io.RandomAccessFile(out, "rw").use { raf -> raf.setLength(f.bytes) }
        }
        assertFalse("one missing file means not installed", TtsInstall.installed(base, model))
        assertEquals(listOf(model.files.first().name), TtsInstall.missing(base, model))

        val first = File(dir, model.files.first().name)
        java.io.RandomAccessFile(first, "rw").use { raf -> raf.setLength(model.files.first().bytes) }
        assertTrue("all files at the pinned size", TtsInstall.installed(base, model))
        assertTrue(TtsInstall.report(base, model).contains("الملفات موجودة"))

        dir.deleteRecursively()
    }

    @Test
    fun a_file_of_the_wrong_size_is_named_in_the_report() {
        val base = base()
        val model = TtsPins.default()
        val dir = TtsInstall.dirFor(base, model)
        dir.mkdirs()
        /* Every file but the first at its pinned size, so the report is about one wrong file and not
           about a voice that was never installed. A fresh folder has all of them missing and the
           report says that instead, which is a different sentence. */
        model.files.drop(1).forEach { f ->
            java.io.RandomAccessFile(File(dir, f.name), "rw").use { raf -> raf.setLength(f.bytes) }
        }
        File(dir, model.files.first().name).writeBytes(ByteArray(3))
        val line = TtsInstall.report(base, model)
        assertTrue("the report must name what is wrong: $line", line.contains(model.files.first().name))
        assertTrue("and say it is short: $line", line.contains("ناقص"))
        dir.deleteRecursively()
    }
}
