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
            /* A pinned name can carry a folder of its own (onnx/model.onnx), so the destination has
               to sit under the model's folder, not directly in it. */
            val modelDir = TtsInstall.dirFor(base, model).absolutePath + File.separator
            assertTrue("${step.dest} must sit under the model's folder", step.dest.absolutePath.startsWith(modelDir))
            assertTrue("the url must name the pinned commit: ${step.url}", step.url.contains(model.revision))
            assertTrue("and the repo: ${step.url}", step.url.contains(model.repo))
            assertTrue("and the file: ${step.url}", step.url.endsWith("/" + step.file.name))
        }
    }

    /**
     * The gate is size *and* verification now. The zero-filled files this test used to call "installed"
     * are exactly the case the review found: the right length with the wrong bytes. A pin with a hash
     * cannot be satisfied by writing zeros, so the "everything present" half runs on a size-only model
     * (the shape a config file has), and [TtsStampTest] owns the hashed case.
     */
    @Test
    fun nothing_is_installed_until_every_file_is_there_and_verified() {
        val base = base()
        val real = TtsPins.default()
        assertFalse(TtsInstall.installed(base, real))
        assertEquals(real.files.size, TtsInstall.missing(base, real).size)

        val dir = TtsInstall.dirFor(base, real)
        dir.mkdirs()
        /* All but one file at the right size, filled with zeros: present, but not the pinned bytes. */
        real.files.drop(1).forEach { f ->
            val out = File(dir, f.name)
            /* A pinned name can carry a folder of its own (onnx/model.onnx), so the parent has to
               exist before the file is written. */
            out.parentFile?.mkdirs()
            out.writeBytes(ByteArray(f.bytes.toInt().coerceAtMost(16)))
            java.io.RandomAccessFile(out, "rw").use { raf -> raf.setLength(f.bytes) }
        }
        assertFalse("one missing file means not installed", TtsInstall.installed(base, real))
        assertEquals(listOf(real.files.first().name), TtsInstall.missing(base, real))

        /* The hashed file at the pinned length with the wrong bytes: still not installed. */
        val first = File(dir, real.files.first().name)
        first.parentFile?.mkdirs()
        java.io.RandomAccessFile(first, "rw").use { raf -> raf.setLength(real.files.first().bytes) }
        assertFalse("the pinned length with the wrong bytes is not an install", TtsInstall.installed(base, real))
        dir.deleteRecursively()

        /* A size-only model: every file at its pinned size is the whole check, and it says so. */
        val sizeOnly = TtsPins.TtsModel(
            id = "test", label = "اختبار", repo = "r/r", revision = "abc", license = "x",
            sampleRate = 24000,
            files = listOf(TtsPins.TtsFile("a.bin", 4L, ""), TtsPins.TtsFile("b.bin", 3L, "")),
            voices = listOf(TtsPins.TtsVoice("v", 1, "v")),
            defaultVoice = "v", dir = "tts/test", note = ""
        )
        val base2 = base()
        val dir2 = TtsInstall.dirFor(base2, sizeOnly)
        dir2.mkdirs()
        File(dir2, "a.bin").writeBytes(byteArrayOf(1, 2, 3, 4))
        File(dir2, "b.bin").writeBytes(byteArrayOf(5, 6, 7))
        assertTrue("all files at the pinned size, with no hash pinned", TtsInstall.installed(base2, sizeOnly))
        assertTrue(TtsInstall.report(base2, sizeOnly).contains("الملفات موجودة"))
        dir2.deleteRecursively()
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
            val out = File(dir, f.name)
            out.parentFile?.mkdirs()
            java.io.RandomAccessFile(out, "rw").use { raf -> raf.setLength(f.bytes) }
        }
        File(dir, model.files.first().name).also { it.parentFile?.mkdirs() }.writeBytes(ByteArray(3))
        val line = TtsInstall.report(base, model)
        assertTrue("the report must name what is wrong: $line", line.contains(model.files.first().name))
        assertTrue("and say it is short: $line", line.contains("ناقص"))
        dir.deleteRecursively()
    }
}
