package com.builder.htmlapp

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The page runs with the full phone bridge, so the hosts it may reach are a security boundary.
 * This reads MainActivity the way BridgeGuardTest reads it: the source is the contract, and a
 * change that widens it fails here instead of shipping.
 */
class RemotePolicyTest {

    private fun source(): String {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }
            .firstOrNull { File(it, "app/src/main/java/com/builder/htmlapp/MainActivity.java").isFile }
        requireNotNull(root) { "repo root not found from " + File("").absolutePath }
        return File(root, "app/src/main/java/com/builder/htmlapp/MainActivity.java").readText()
    }

    private fun allowList(): String {
        val text = source()
        val start = text.indexOf("REMOTE_OK = new String[]")
        require(start > 0) { "REMOTE_OK is missing: the interceptor has no allowlist" }
        val end = text.indexOf("};", start)
        require(end > start) { "REMOTE_OK is not closed" }
        return text.substring(start, end)
    }

    @Test
    fun theThreeThingsHeUsesAreAllowed() {
        val list = allowList()
        assertTrue("Gemini is not allowed", list.contains("generativelanguage.googleapis.com"))
        assertTrue("the update check is not allowed", list.contains("api.github.com"))
        assertTrue("model downloads are not allowed", list.contains("huggingface.co"))
    }

    @Test
    fun theRedirectTargetsOfTheDownloadsAreAllowed() {
        // a 302 lands somewhere else: the model download and the release/artifact downloads
        val list = allowList()
        assertTrue("model CDN is not allowed", list.contains("us.aws.cdn.hf.co"))
        assertTrue("release asset host is not allowed", list.contains("release-assets.githubusercontent.com"))
        assertTrue("artifact download host is not allowed", list.contains("pipelines.actions.githubusercontent.com"))
    }

    @Test
    fun aBlockedHostIsAnsweredWith403() {
        val text = source()
        val start = text.indexOf("noteBlockedRemote(host)")
        val region = text.substring(start, minOf(text.length, start + 500))
        assertTrue("a blocked host still answers with an empty 200", region.contains("403"))
    }

    @Test
    fun noHostThatServesCodeIsAllowed() {
        val list = allowList()
        for (bad in listOf("jsdelivr", "esm.sh", "unpkg", "cdnjs", "skypack", "githubusercontent.com/madjin")) {
            assertFalse("a code host is on the allowlist: $bad", list.contains(bad))
        }
    }

    @Test
    fun theNativeFetchBridgeUsesTheSameList() {
        val text = source()
        val start = text.indexOf("public int fetchUrl(")
        assertTrue("fetchUrl is missing", start > 0)
        val region = text.substring(start, minOf(text.length, start + 1400))
        assertTrue("fetchUrl can still reach any host", region.contains("remoteAllowed(hostOf(url))"))
    }

    @Test
    fun theInterceptorNoLongerTrustsAPageFlag() {
        val text = source()
        val start = text.indexOf("shouldInterceptRequest")
        val end = text.indexOf("onPageFinished", start)
        val region = text.substring(start, end)
        assertFalse("the interceptor still returns early for allowRemote", region.contains("if (allowRemote)"))
        assertTrue("the interceptor does not consult the allowlist", region.contains("remoteAllowed(host)"))
        assertTrue("a blocked request is not recorded", region.contains("noteBlockedRemote(host)"))
    }
}
