package com.builder.htmlapp

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Provider credentials are stored in the WebView's app data. Keep Android's automatic
 * cloud/device backup disabled; Nova exposes an explicit in-app export that omits secrets.
 */
class AppBackupPolicyTest {

    private fun repoRoot(): File {
        var d = File(System.getProperty("nova.root") ?: System.getProperty("user.dir")).absoluteFile
        while (d != null) {
            if (File(d, "app/src/main/AndroidManifest.xml").isFile && File(d, "settings.gradle").isFile) return d
            d = d.parentFile
        }
        throw AssertionError("repository root not found")
    }

    @Test
    fun automaticAndroidBackupIsDisabledForOnDeviceCredentials() {
        val manifest = File(repoRoot(), "app/src/main/AndroidManifest.xml").readText()
        assertTrue(
            "Nova stores provider credentials in WebView storage; automatic Android backup must stay disabled",
            manifest.contains("android:allowBackup=\"false\"")
        )
    }
}
