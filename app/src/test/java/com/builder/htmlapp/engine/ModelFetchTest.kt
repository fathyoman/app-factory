package com.fathyoman.appfactory

import com.builder.htmlapp.engine.HttpModelOpener
import com.builder.htmlapp.engine.ModelDownloadController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest

class ModelFetchTest {
    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun tmp(): File = File.createTempFile("nova-model", ".gguf").also { it.delete() }

    @Test fun onlyHuggingFaceHttpsAllowed() {
        assertTrue(HttpModelOpener.urlAllowed("https://huggingface.co/a/b"))
        assertTrue(HttpModelOpener.urlAllowed("https://cas-bridge.xethub.hf.co/x"))
        assertFalse(HttpModelOpener.urlAllowed("http://huggingface.co/a"))
        assertFalse(HttpModelOpener.urlAllowed("https://evilhuggingface.co/a"))
        assertFalse(HttpModelOpener.urlAllowed("https://huggingface.co.evil.com/a"))
        assertFalse(HttpModelOpener.urlAllowed("not a url"))
    }

    @Test fun defaultDownloadUrlMatchesThePinnedQwen3Brain() {
        assertEquals(com.builder.htmlapp.localbrain.BrainPins.SMALL.url(), com.builder.htmlapp.engine.LlamaSource.URL)
        assertTrue(com.builder.htmlapp.engine.LlamaSource.URL.contains("/unsloth/Qwen3-0.6B-GGUF/resolve/"))
        assertTrue(com.builder.htmlapp.engine.LlamaSource.URL.endsWith("Qwen3-0.6B-Q4_K_M.gguf"))
    }

    @Test fun downloadsAndVerifiesWithSync() {
        val data = ByteArray(5000) { (it % 251).toByte() }
        val dest = tmp()
        val msg = ModelDownloadController.start(dest, open = { ByteArrayInputStream(data) }, freeBytes = { 1L shl 30 },
            size = data.size.toLong(), sha256 = sha(data), sync = true)
        assertTrue(msg, msg.startsWith("تم"))
        assertTrue(dest.exists())
        assertFalse(ModelDownloadController.isRunning())
        dest.delete()
    }

    @Test fun wrongHashLeavesNoFile() {
        val data = ByteArray(3000) { 7 }
        val dest = tmp()
        val msg = ModelDownloadController.start(dest, open = { ByteArrayInputStream(data) }, freeBytes = { 1L shl 30 },
            size = data.size.toLong(), sha256 = "0".repeat(64), sync = true)
        assertTrue(msg, msg.startsWith("فشل"))
        // A file that fails the hash never lands under the model's name. This used to expect the .part to
        // survive as a resume point - that was the closed loop: a complete part with the wrong hash made
        // every later tap fail the same check for ever. A complete part is dropped now, and only a SHORT
        // one is kept to resume from (ModelDownloaderTest pins both halves).
        assertFalse(dest.exists())
        assertFalse("a complete part with the wrong hash must be dropped",
            File(dest.absolutePath + ".part").exists())
    }

    @Test fun lowSpaceRefusedAndNotRunning() {
        val dest = tmp()
        val msg = ModelDownloadController.start(dest, open = { throw AssertionError("must not open") }, freeBytes = { 10L },
            size = 1000, sha256 = "0".repeat(64), sync = true)
        assertTrue(msg, msg.startsWith("اترفض"))
        assertFalse(ModelDownloadController.isRunning())
        assertEquals("مفيش تنزيل شغال.", ModelDownloadController.cancel())
    }
}
