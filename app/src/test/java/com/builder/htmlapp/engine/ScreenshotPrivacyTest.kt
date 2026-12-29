package com.builder.htmlapp.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenshotPrivacyTest {
    @Test fun passwordAndEditableControlsAreAlwaysRedacted() {
        assertTrue(ScreenshotPrivacy.mustRedact(true, false, "Password"))
        assertTrue(ScreenshotPrivacy.mustRedact(false, true, "Search"))
    }

    @Test fun webContainerIsNotRedactedAsOneRegionButSurfaceBackedViewsAre() {
        assertFalse(ScreenshotPrivacy.mustRedact(false, false, null, "android.webkit.WebView"))
        assertTrue(ScreenshotPrivacy.mustRedact(false, false, null, "android.view.SurfaceView"))
    }

    @Test fun sensitiveLabelsAreRedactedButOrdinaryLabelsRemainVisible() {
        assertTrue(ScreenshotPrivacy.mustRedact(false, false, "Enter OTP code"))
        assertTrue(ScreenshotPrivacy.mustRedact(false, false, "كلمة السر"))
        assertFalse(ScreenshotPrivacy.mustRedact(false, false, "Settings"))
        assertFalse(ScreenshotPrivacy.mustRedact(false, false, null))
    }

    @Test fun webviewContainerIsNotMaskedAsOneRectangleButItsSensitiveChildIs() {
        assertFalse(ScreenshotPrivacy.mustRedact(false, false, null, "android.webkit.WebView"))
        assertTrue(ScreenshotPrivacy.mustRedact(false, true, "Search", "android.widget.EditText", true))
        assertTrue(ScreenshotPrivacy.mustRedact(false, false, "OTP code", "android.widget.TextView", true))
    }

    @Test fun accessibilityWrapperWalksAncestorsForWebAndSurfaceContainers() {
        var d = java.io.File("").absoluteFile
        while (d.parentFile != null && !java.io.File(d, "gradle.properties").exists()) d = d.parentFile!!
        val src = java.io.File(d, "app/src/main/java/com/builder/htmlapp/A11yDslNode.java").readText()
        assertTrue(src.contains("hasSensitiveSurfaceAncestor"))
        assertTrue(src.contains("node.getParent()"))
    }

    @Test fun providerScreenshotRefusesSensitiveForegroundPackages() {
        var d = java.io.File("").absoluteFile
        while (d.parentFile != null && !java.io.File(d, "gradle.properties").exists()) d = d.parentFile!!
        val src = java.io.File(d, "app/src/main/java/com/builder/htmlapp/NovaAccessibilityService.java").readText()
        val start = src.indexOf("public synchronized String screenshotForProvider")
        val end = src.indexOf("private static String hex", start)
        assertTrue("provider screenshot method is missing", start >= 0 && end > start)
        val body = src.substring(start, end)
        assertTrue("sensitive app guard must run before capture", body.indexOf("isSensitivePackage") in 0 until body.indexOf("takeScreenshot("))
        assertTrue("sensitive app must be rechecked after capture", body.lastIndexOf("isSensitivePackage") > body.indexOf("afterCapture"))
    }

}
