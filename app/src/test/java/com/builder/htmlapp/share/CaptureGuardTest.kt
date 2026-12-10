package com.builder.htmlapp.share

import com.builder.htmlapp.share.core.CaptureGuard
import com.builder.htmlapp.engine.PrivacyGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureGuardTest {

    private val own = "com.builder.htmlapp"

    @Test fun allowsFacebook() {
        assertTrue(CaptureGuard.decide("com.facebook.katana", own) is CaptureGuard.Decision.Allow)
    }

    @Test fun blocksBankingAndPasswordApps() {
        for (pkg in listOf("com.banquemisr.mobile", "com.onepassword.android", "com.bitwarden.android", "com.google.android.apps.authenticator2")) {
            val d = CaptureGuard.decide(pkg, own)
            assertTrue("should block $pkg", d is CaptureGuard.Decision.Block)
        }
    }

    @Test fun blocksUnknownForeground() {
        assertTrue(CaptureGuard.decide(null, own) is CaptureGuard.Decision.Block)
        assertTrue(CaptureGuard.decide("   ", own) is CaptureGuard.Decision.Block)
    }

    @Test fun blocksNovaItself() {
        assertTrue(CaptureGuard.decide(own, own) is CaptureGuard.Decision.Block)
    }

    @Test fun usesNovasOwnRule() {
        // proves the guard delegates to PrivacyGuard instead of keeping a second list
        for (pkg in listOf("com.facebook.katana", "com.banquemisr.mobile", "com.whatsapp")) {
            assertEquals(PrivacyGuard.isSensitivePackage(pkg), CaptureGuard.isSensitive(pkg))
        }
        assertFalse(CaptureGuard.isSensitive("com.facebook.katana"))
    }
}
