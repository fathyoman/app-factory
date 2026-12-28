package com.builder.htmlapp.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenshotPrivacyTest {
    @Test fun passwordAndEditableControlsAreAlwaysRedacted() {
        assertTrue(ScreenshotPrivacy.mustRedact(true, false, "Password"))
        assertTrue(ScreenshotPrivacy.mustRedact(false, true, "Search"))
    }

    @Test fun webAndSurfaceBackedRegionsAreRedacted() {
        assertTrue(ScreenshotPrivacy.mustRedact(false, false, null, "android.webkit.WebView"))
        assertTrue(ScreenshotPrivacy.mustRedact(false, false, null, "android.view.SurfaceView"))
    }

    @Test fun sensitiveLabelsAreRedactedButOrdinaryLabelsRemainVisible() {
        assertTrue(ScreenshotPrivacy.mustRedact(false, false, "Enter OTP code"))
        assertTrue(ScreenshotPrivacy.mustRedact(false, false, "كلمة السر"))
        assertFalse(ScreenshotPrivacy.mustRedact(false, false, "Settings"))
        assertFalse(ScreenshotPrivacy.mustRedact(false, false, null))
    }
}
