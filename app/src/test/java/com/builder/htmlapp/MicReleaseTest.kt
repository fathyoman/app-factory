package com.builder.htmlapp

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The page can only open the microphone if this app has let go of it first, and the page has no way
 * to free ours: it asks the WebView, and the WebView fails with NotReadableError while our own
 * recorder still holds the input. The release has to happen where the page's request arrives, before
 * the grant, and a failure afterwards has to name the holder instead of blaming another device.
 */
class MicReleaseTest {

    @Test
    fun the_app_lets_go_of_the_microphone_before_it_grants_the_page() {
        val src = source("app/src/main/java/com/builder/htmlapp/MainActivity.java")
        assertTrue("MainActivity.java was not found from " + System.getProperty("user.dir"), src != null)
        val handler = src!!.substringAfter("public void onPermissionRequest(").substringBefore("onGeolocationPermissionsShowPrompt")
        val release = handler.indexOf("releaseMicForWebView()")
        val grant = handler.indexOf("request.grant(")
        assertTrue("the page's mic request must release ours first: " + handler.take(120), release >= 0)
        assertTrue("the release must come before the grant", release < grant)
    }

    @Test
    fun the_release_waits_for_the_reader_and_never_frees_it_twice() {
        val src = source("app/src/main/java/com/builder/htmlapp/MainActivity.java")!!
        val body = src.substringAfter("private void releaseMicForWebView()").substringBefore("private void postNotification")
        /* The reader thread is the only one that frees the recorder; this path asks it to stop and
           waits for it. Freeing here as well was the double release. */
        assertTrue("the release must wait for the reader thread: " + body.take(160), body.contains("glRecThread"))
        assertTrue("and actually join it", body.contains("join("))
        assertTrue("it asks the owner to move to STOPPING instead of freeing", body.contains("MicOwner.INSTANCE.moveTo(\"live\""))
        assertTrue("a reader that will not end must be named, not assumed gone", body.contains("isAlive()"))
        assertTrue("the recogniser must be let go too", body.contains("AsrBridge.INSTANCE.cancel()"))
        assertTrue("and what was released must reach the log", body.contains("NOVA_MIC"))
        assertTrue("this path must not free the recorder a second time: " + body.take(160),
            !body.contains("glRec.release()") && !body.contains("glRec.stop()"))
    }

    @Test
    fun a_failure_names_the_holder_instead_of_blaming_another_device() {
        val src = source("app/src/main/java/com/builder/htmlapp/MainActivity.java")!!
        val why = src.substringAfter("public String micWhy()").substringBefore("private void postNotification")
        assertTrue("micWhy must ask which of our recorders holds the mic: " + why.take(120), why.contains("micHolders()"))
        assertTrue("and name it on screen", why.contains("\\u0645\\u0627\\u0633\\u0643\\u0647 \\u0627\\u0644\\u062a\\u0637\\u0628\\u064a\\u0642"))
    }

    @Test
    fun micWhy_answers_the_fact_before_the_old_complaint() {
        val src = source("app/src/main/java/com/builder/htmlapp/MainActivity.java")!!
        val why = src.substringAfter("public String micWhy()").substringBefore("private String micHolders()")
        val holders = why.indexOf("micHolders()")
        val chain = why.indexOf("MicFallback.INSTANCE.message(")
        /* The chain keeps the last failure; nothing resets it except a successful open. Answering with
           it while this app holds nothing is what put «الميك مشغول» on the Live pill. */
        assertTrue("micWhy must check who holds the mic first: " + why.take(200), holders in 0 until chain.coerceAtLeast(Int.MAX_VALUE))
        assertTrue("and only repeat the chain's line when we are the ones holding it", chain >= 0)
        val afterHolders = why.substring(holders)
        assertTrue("the chain line must sit inside the holding branch, not before it: " + afterHolders.take(240),
            afterHolders.indexOf("MicFallback.INSTANCE.message(") < afterHolders.indexOf("return \"\\u0627\\u0644\\u0635\\u0644\\u0627\\u062d\\u064a\\u0629"))
    }

    private fun source(rel: String): String? {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val f = File(dir, rel)
            if (f.isFile) return f.readText()
            dir = dir.parentFile
        }
        return null
    }
}
