package com.builder.htmlapp

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The wake word's lifetime, read out of the sources that have to agree.
 *
 * The loop is in a Java bridge that only the release build compiles in, and the Activity cannot call
 * it by name, so the agreement is: the bridge registers with WakeHost, and the Activity stops WakeHost
 * on pause and on destroy. Neither half can run in a JVM test (one needs a WebView, the other an
 * Activity), so what is checked here is that both halves are still written. WakeHost's own behaviour
 * is covered by WakeHostTest.
 */
class WakeLifecycleWiringTest {

    private fun read(rel: String): String {
        var d = File("").absoluteFile
        while (d.parentFile != null && !File(d, "gradle.properties").exists()) d = d.parentFile
        val f = File(d, rel)
        assertTrue("$rel is missing", f.exists())
        return f.readText()
    }

    @Test
    fun the_activity_stops_the_wake_word_when_it_leaves_the_front() {
        val activity = read("app/src/main/java/com/builder/htmlapp/MainActivity.java")
        val pause = activity.indexOf("protected void onPause()")
        val destroy = activity.indexOf("protected void onDestroy()")
        assertTrue("onPause is gone", pause > 0)
        assertTrue("onDestroy is gone", destroy > 0)
        val pauseBody = activity.substring(pause, activity.indexOf('}', activity.indexOf('{', pause)))
        assertTrue("onPause does not stop the wake host", pauseBody.contains("WakeHost.INSTANCE.onBackground"))
        val destroyBody = activity.substring(destroy, destroy + 500)
        assertTrue("onDestroy does not stop the wake host", destroyBody.contains("WakeHost.INSTANCE.onBackground"))
    }

    @Test
    fun the_bridge_registers_and_unregisters_itself() {
        val wake = read("native-tts/NativeWake.java")
        assertTrue("the bridge no longer implements the host listener", wake.contains("WakeHost.Listener"))
        assertTrue("the bridge no longer registers itself", wake.contains("WakeHost.INSTANCE.register(this)"))
        assertTrue("the bridge no longer unregisters itself", wake.contains("WakeHost.INSTANCE.unregister(this)"))
        assertTrue("the loop no longer checks that the app is in front", wake.contains("WakeHost.INSTANCE.inFront()"))
        assertTrue("a wake can be delivered to a dead Activity again", wake.contains("mayDeliver(alive)"))
        assertTrue("the bridge no longer stops from the host", wake.contains("stopFromHost"))
    }

    @Test
    fun the_bridge_checks_microphone_permission_before_starting() {
        val wake = read("native-tts/NativeWake.java")
        assertTrue("mic permission is not checked", wake.contains("checkSelfPermission(Manifest.permission.RECORD_AUDIO)"))
        assertTrue("mic permission is not exposed in status", wake.contains("micPermission"))
        val start = wake.substring(wake.indexOf("public void start()"))
        assertTrue("wake start does not fail closed without permission", start.contains("if (!hasMicPermission())"))
    }

    @Test
    fun the_page_puts_the_wake_word_back_when_the_app_returns() {
        val page = read("ai-agent/index.html")
        assertTrue("the page has no background hook", page.contains("window.__onAppBackground=function()"))
        assertTrue("the page has no foreground hook", page.contains("window.__onAppForeground=function()"))
        val fg = page.substring(page.indexOf("window.__onAppForeground=function()"))
        assertTrue("returning to the app does not restart the wake word", fg.take(500).contains("NativeWake.start()"))
    }
}
