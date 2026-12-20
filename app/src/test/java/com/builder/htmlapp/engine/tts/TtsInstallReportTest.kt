package com.builder.htmlapp.engine.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The voice's one line has to say which case it is.
 *
 * Both files missing and both files present used to read "2/2", so the screen showed the same number
 * for a voice that works and a voice with nothing on disk. The words now separate the three cases,
 * and the file names are still listed so a partial install says what is missing.
 */
class TtsInstallReportTest {

    private fun model(vararg sizes: Pair<String, Long>) = TtsPins.TtsModel(
        id = "test",
        label = "صوت تجربة",
        repo = "x/y",
        revision = "r",
        license = "apache-2.0",
        sampleRate = 24000,
        files = sizes.map { TtsPins.TtsFile(it.first, it.second, "") },
        voices = listOf(TtsPins.TtsVoice("v", 1, "افتراضي")),
        defaultVoice = "v",
        dir = "tts/test",
        note = ""
    )

    private fun dir(): File = kotlin.io.path.createTempDirectory("tts").toFile()

    /** The files live under the model's own folder, the same place the downloader writes them. */
    private fun put(base: File, model: TtsPins.TtsModel, name: String, size: Int) {
        val d = TtsInstall.dirFor(base, model)
        d.mkdirs()
        File(d, name).writeBytes(ByteArray(size))
    }

    @Test
    fun nothing_installed_is_not_the_same_line_as_everything_installed() {
        val d = dir()
        val m = model("a.onnx" to 10L, "config.json" to 4L)
        val missing = TtsInstall.report(d, m)
        assertTrue("a completely missing voice must not read as a count of files: " + missing,
            missing.contains("مفيش ولا ملف من 2 موجود"))
        assertTrue("and it must name the files", missing.contains("a.onnx") && missing.contains("config.json"))
        assertTrue("the old ambiguous form is gone", !missing.contains("2/2"))

        put(d, m, "a.onnx", 10)
        put(d, m, "config.json", 4)
        val complete = TtsInstall.report(d, m)
        assertTrue("a complete voice says so in words: " + complete,
            complete.contains("كل الملفات موجودة ومطابقة للحجم (2 من 2)"))
        assertEquals("both cases must not read the same", false, complete == missing)
    }

    @Test
    fun a_partial_install_names_what_is_missing() {
        val d = dir()
        val m = model("a.onnx" to 10L, "config.json" to 4L)
        put(d, m, "a.onnx", 10)
        val line = TtsInstall.report(d, m)
        assertTrue("a partial install says how many are missing: " + line, line.contains("ناقص 1 من 2"))
        assertTrue("and names the one that is missing", line.contains("config.json"))
        assertTrue("and does not claim the present one is missing", !line.contains("(a.onnx"))
    }

    @Test
    fun a_wrong_size_file_counts_as_missing() {
        val d = dir()
        val m = model("a.onnx" to 10L)
        put(d, m, "a.onnx", 9)
        assertTrue("a file of the wrong size is not installed", TtsInstall.report(d, m).contains("مفيش ولا ملف من 1 موجود"))
    }
}
