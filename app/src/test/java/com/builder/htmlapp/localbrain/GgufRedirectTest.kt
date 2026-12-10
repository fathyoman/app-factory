package com.builder.htmlapp.localbrain

import com.builder.htmlapp.engine.ModelDownloader
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The download used to die on the first hop: the pinned URL answers with a 302 to Hugging Face's CDN,
 * and the code allowed only huggingface.co. These tests pin the rule that replaced it, and the pin that
 * still keeps the download anchored to its starting host.
 */
class GgufRedirectTest {

    /** The host that actually came back from the pinned URLs on 2026-12-10. */
    @Test
    fun theCdnHuggingFaceRedirectsToIsAllowed() {
        for (host in listOf(
            "us.aws.cdn.hf.co",
            "cdn-lfs.huggingface.co",
            "cdn-lfs-us-1.hf.co",
            "huggingface.co",
            "hf.co"
        )) {
            assertTrue("must allow: $host", GgufBrainInstall.hostAllowedForRedirect(host))
        }
    }

    @Test
    fun aForeignHostIsStillRefused() {
        for (host in listOf(
            "evil.example",
            "huggingface.co.evil.example",
            "hf.co.evil.example",
            "not-hf.co",
            "",
            null
        )) {
            assertFalse("must refuse: $host", GgufBrainInstall.hostAllowedForRedirect(host))
        }
    }

    @Test
    fun everyPinStartsOnThePinnedHost() {
        for (pin in BrainPins.ALL) {
            assertTrue(pin.url(), pin.url().startsWith("https://" + BrainPins.HOST + "/"))
            assertTrue(pin.url(), pin.url().contains(pin.revision))
            assertTrue(pin.url(), pin.url().endsWith("/" + pin.file))
        }
    }

    /** The downloader still refuses to open anything that is not on the pinned host. */
    @Test
    fun theDownloaderRefusesAStartUrlOutsideThePinnedHost() {
        val dest = File.createTempFile("gguf_redirect_test", ".gguf").also { it.delete() }
        var opened = false
        val result = ModelDownloader.download(
            confirmed = true,
            dest = dest,
            open = { opened = true; throw AssertionError("must not open a foreign url") },
            freeBytes = { Long.MAX_VALUE },
            url = "https://evil.example/Qwen3-1.7B-Q4_K_M.gguf",
            size = 16L,
            sha256 = ""
        )
        assertTrue(result is ModelDownloader.Result.Refused)
        assertFalse("a refused url must never be opened", opened)
    }

    @Test
    fun aDownloadThatGetsItsBytesIsAcceptedAndVerified() {
        val payload = ByteArray(4096) { (it % 251).toByte() }
        val dest = File.createTempFile("gguf_redirect_ok", ".gguf").also { it.delete() }
        val result = ModelDownloader.download(
            confirmed = true,
            dest = dest,
            open = { payload.inputStream() },
            freeBytes = { Long.MAX_VALUE },
            url = "https://huggingface.co/unsloth/x/resolve/abc/x.gguf",
            size = payload.size.toLong(),
            sha256 = "",
            verify = { f -> f.length() == payload.size.toLong() }
        )
        assertTrue(result is ModelDownloader.Result.Done)
        assertTrue(dest.isFile)
        dest.delete()
    }
}
