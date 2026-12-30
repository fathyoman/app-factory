package com.builder.htmlapp.localbrain

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Guards the second model path: LiteRT-LM must download its own pinned file, not the GGUF pin. */
class LiteRtModelRouteTest {
    @Test
    fun `service routes LiteRT to its own resumable installer and cancellation flag`() {
        val src = source("app/src/main/java/com/builder/htmlapp/localbrain/ModelDownloadService.kt")
        assertTrue("service source missing", src != null)
        assertTrue("selected LiteRT engine must dispatch to its own path", src!!.contains("if (activeEngine == EngineKind.LITERTLM)"))
        assertTrue("LiteRT path must use BrainModelInstall", src.contains("BrainModelInstall(this)"))
        assertTrue("LiteRT download must be cancellable", src.contains("cancelled = { cancelRequested || Thread.currentThread().isInterrupted }"))
        assertTrue("large model must respect the network policy", src.contains("BrainNetLine.mayDownload(kind, allowMobile(), st.expectedBytes)"))
    }

    @Test
    fun `installer forwards cancellation to the shared downloader`() {
        val src = source("app/src/main/java/com/builder/htmlapp/localbrain/BrainModelInstall.kt")
        assertTrue("installer source missing", src != null)
        assertTrue(src!!.contains("cancelled: () -> Boolean = { false }"))
        assertTrue(src.contains("cancelled = cancelled"))
        assertTrue("resume must use the current byte offset", src.contains("openAt = { url, offset -> openAuth(url, offset, t) }"))
        assertTrue("server ignoring Range must restart safely", src.contains("throw ModelDownloader.RangeIgnored()"))
    }

    @Test
    fun `bridge exposes LiteRT download status and safe deletion separately`() {
        val src = source("app/src/main/java/com/builder/htmlapp/localbrain/NovaBrain.kt")
        assertTrue("bridge source missing", src != null)
        assertTrue(src!!.contains("fun download()"))
        assertTrue(src.contains("ModelDownloadService.start(app, userTap = true, engine = EngineChoice.get(app))"))
        assertTrue(src.contains("fun downloadLiteRtModel()"))
        assertTrue(src.contains("fun deleteLiteRtModel()"))
        assertTrue(src.contains("fun deleteLiteRtModelInternal()"))
        assertTrue(src.contains("fun deleteModel()"))
        assertTrue(src.contains("EngineChoice.get(app) == EngineKind.LITERTLM"))
        assertTrue(src.contains("litertModelReady"))
        assertTrue(src.contains("litertDownloadActive"))
        assertTrue(src.contains("LocalBrain.unload()"))
        assertTrue(src.contains("BrainModelInstall.part(app)"))
    }

    private fun source(rel: String): String? {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val file = File(dir, rel)
            if (file.isFile) return file.readText()
            dir = dir.parentFile
        }
        return null
    }
}
