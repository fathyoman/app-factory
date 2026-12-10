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
    fun the_release_stops_and_releases_the_recorder_on_the_calling_thread() {
        val src = source("app/src/main/java/com/builder/htmlapp/MainActivity.java")!!
        val body = src.substringAfter("private void releaseMicForWebView()").substringBefore("private void postNotification")
        assertTrue("the recorder must be stopped: " + body.take(120), body.contains("r.stop()"))
        assertTrue("and released, not just stopped", body.contains("r.release()"))
        assertTrue("and dropped, so nothing reports it as held", body.contains("glRec = null"))
        assertTrue("the recogniser must be let go too", body.contains("AsrBridge.INSTANCE.cancel()"))
        assertTrue("and what was released must reach the log", body.contains("NOVA_MIC"))
    }

    @Test
    fun a_failure_names_the_holder_instead_of_blaming_another_device() {
        val src = source("app/src/main/java/com/builder/htmlapp/MainActivity.java")!!
        val why = src.substringAfter("public String micWhy()").substringBefore("private void postNotification")
        assertTrue("micWhy must ask which of our recorders holds the mic: " + why.take(120), why.contains("micHolders()"))
        assertTrue("and name it on screen", why.contains("\\u0645\\u0627\\u0633\\u0643\\u0647 \\u0627\\u0644\\u062a\\u0637\\u0628\\u064a\\u0642"))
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
