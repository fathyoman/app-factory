package com.builder.htmlapp.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The pieces of "Nova sees" that only a whole build can break: the bridge being registered, the model
 * being in the APK, the checksums matching what the code expects, and the attribution that the
 * weights' licence requires.
 *
 * The reading itself is tested next to its own code; this file tests that the reading can reach the
 * page at all.
 */
class OcrWiringTest {

    private fun repoFile(path: String): File {
        var d = File("").absoluteFile
        while (d.parentFile != null && !File(d, "gradle.properties").exists()) d = d.parentFile
        val f = File(d, path)
        assertTrue("$path is missing", f.exists())
        return f
    }

    @Test
    fun theBridgeIsRegisteredForThePage() {
        val main = repoFile("app/src/main/java/com/builder/htmlapp/MainActivity.java").readText()
        assertTrue(
            "MainActivity does not register NovaVision, so the page can never see it",
            main.contains("com.builder.htmlapp.ocr.NovaVision") && main.contains("\"NovaVision\"")
        )
    }

    @Test
    fun theReleaseBuildDoesNotCarryTheReaderYet() {
        // The reader failed on a real receipt photo (89% character error, 7 rows instead of 25), so
        // it does not ship while it is like that. Without the model in the assets the bridge reports
        // itself as not ready and the page keeps its old path, so the feature is inert, not broken.
        val yml = repoFile(".github/workflows/build-native.yml").readText()
        assertFalse(
            "the release build downloads the OCR model again: the feature is not ready to ship",
            yml.contains("app/src/main/assets/ocr/rec.onnx")
        )
        assertFalse(
            "the release APK check promises a bridge that is not meant to ship yet",
            yml.contains("\"NovaVision\"")
        )
    }

    @Test
    fun theModelIsFetchedWhereTheWorkIsTested() {
        // The debug build keeps it: that is where the emulator self-test runs the reader.
        val debug = repoFile(".github/workflows/build-debug.yml").readText()
        assertTrue("the debug build cannot test the reader without the model", debug.contains("app/src/main/assets/ocr/rec.onnx"))
        assertTrue("the download is not checked against a checksum", debug.contains("sha256sum -c -"))
        assertTrue(
            "the checksum in the build does not match the one the app was measured with",
            debug.contains("01629a023c0a3431ff0809a5655e906054c3f7982c6a7a478aa852b884ad5d62")
        )
        assertTrue(
            "the vocab checksum does not match the one the app was measured with",
            debug.contains("669a3c3a1126d72f4c51345946fd25f986ef1aa4781755c9aab0f17c6d5745fb")
        )
    }

    @Test
    fun theCodeReadsTheSamePathsTheBuildWrites() {
        assertEquals("ocr/rec.onnx", NanoOcr.MODEL)
        assertEquals("ocr/vocab.json", NanoOcr.VOCAB)
        assertTrue(
            "the engine name must say where the text came from",
            NanoOcr.ENGINE.contains("offline")
        )
    }

    @Test
    fun theReadingNeverTouchesTheNetwork() {
        val dir = repoFile("app/src/main/java/com/builder/htmlapp/ocr")
        for (name in listOf("NanoOcr.kt", "NovaVision.kt", "PageRows.kt", "NanoLine.kt", "NanoVocab.kt")) {
            // Comments carry the licence link on purpose; the code must not carry a way out.
            val code = File(dir, name).readLines()
                .filterNot { it.trimStart().startsWith("//") || it.trimStart().startsWith("*") }
                .joinToString("\n")
            for (forbidden in listOf("http://", "https://", "OkHttp", "HttpURLConnection", "java.net.URL", "Socket")) {
                assertFalse("$name must stay offline, its code mentions $forbidden", code.contains(forbidden))
            }
        }
    }

    @Test
    fun theEmulatorSelfTestRunsTheReaderWithTheNetworkOff() {
        val receiver = repoFile("app/src/debug/java/com/builder/htmlapp/OcrSelfTestReceiver.kt").readText()
        assertTrue(
            "the debug receiver has no test for the offline reader",
            receiver.contains("com.builder.htmlapp.NANO_OCR_SELFTEST")
        )
        assertTrue("the self-test does not run the reader", receiver.contains("NanoOcr(ctx)"))
        assertTrue("the self-test does not report the time it took", receiver.contains("NANO_OCR_MS"))
        val script = repoFile("scripts/emu-nova.sh").readText()
        assertTrue("the emulator run does not switch the network off", script.contains("airplane_mode_on 1"))
        assertTrue(
            "the emulator run does not ask for the offline reader's self-test",
            script.contains("com.builder.htmlapp.NANO_OCR_SELFTEST")
        )
        assertTrue("the emulator run keeps no screenshot of the airplane-mode read", script.contains("11-airplane-app"))
        val debug = repoFile(".github/workflows/build-debug.yml").readText()
        assertTrue(
            "the debug build does not fetch the reader's model, so the self-test would find nothing",
            debug.contains("app/src/main/assets/ocr/rec.onnx")
        )
    }

    @Test
    fun theWeightsLicenceTravelsWithTheApp() {
        val notices = repoFile("NOTICES.md").readText()
        assertTrue("NOTICES does not mention the OCR model", notices.contains("arabic-ocr-nano"))
        assertTrue(
            "the weights are CC BY-SA 4.0 and that has to be written down",
            notices.contains("CC BY-SA 4.0")
        )
        assertTrue(
            "the share-alike obligation on fine-tuned weights has to be written down",
            notices.contains("fine-tuned weights must be published")
        )
        assertTrue(
            "the attribution has to name where the model comes from",
            notices.contains("huggingface.co/ahmadsy/arabic-ocr-nano")
        )
    }
}
