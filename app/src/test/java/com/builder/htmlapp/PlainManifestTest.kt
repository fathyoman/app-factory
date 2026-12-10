package com.builder.htmlapp

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A plain app built from app-content must not inherit Nova's powers. build.yml copies
 * app/src/plain/AndroidManifest.xml over the Nova one, and this test is the guard on that file:
 * it must keep the launcher activity and stay free of Nova's services and permissions.
 */
class PlainManifestTest {

    private fun root(): File {
        var d = File("").absoluteFile
        while (d.parentFile != null && !File(d, "gradle.properties").exists()) d = d.parentFile
        return d
    }

    private fun plain(): String = File(root(), "app/src/plain/AndroidManifest.xml").readText()

    @Test
    fun keepsTheLauncher() {
        assertTrue(plain().contains(".MainActivity"))
        assertTrue(plain().contains("android.intent.action.MAIN"))
    }

    @Test
    fun dropsNovasComponents() {
        val m = plain()
        for (forbidden in listOf(
            "NovaAccessibilityService", "FloatingShareService", "ShareSetupActivity", "ShareConsentActivity",
            "GuardService", "BrainSetupActivity", "SufiSetupActivity", "NovaControlActivity", "NovaWidget",
            "ApkUpdateService", "BatteryReceiver", "DiagActivity"
        )) {
            assertFalse("plain manifest must not declare " + forbidden, m.contains(forbidden))
        }
    }

    @Test
    fun dropsNovasPermissions() {
        val m = plain()
        for (forbidden in listOf(
            "BIND_ACCESSIBILITY_SERVICE", "MANAGE_EXTERNAL_STORAGE", "QUERY_ALL_PACKAGES", "READ_CONTACTS",
            "READ_CALENDAR", "READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO", "USE_BIOMETRIC", "SYSTEM_ALERT_WINDOW",
            "SCHEDULE_EXACT_ALARM", "SET_ALARM", "REQUEST_INSTALL_PACKAGES", "FOREGROUND_SERVICE_MEDIA_PROJECTION"
        )) {
            assertFalse("plain manifest must not declare " + forbidden, m.contains(forbidden))
        }
    }
}
