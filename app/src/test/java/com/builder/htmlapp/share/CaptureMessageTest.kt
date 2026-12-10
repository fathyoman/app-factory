package com.builder.htmlapp.share

import com.builder.htmlapp.share.core.CaptureMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureMessageTest {

    @Test fun linkMessageCarriesUrlAndExcerpt() {
        val msg = CaptureMessage.forLink("https://www.facebook.com/share/p/AbC/", "خبر مهم", "com.facebook.katana")
        assertTrue(msg.contains("https://www.facebook.com/share/p/AbC/"))
        assertTrue(msg.contains("خبر مهم"))
        assertTrue(msg.contains("فيسبوك"))
    }

    @Test fun linkMessageWorksWithoutExcerpt() {
        val msg = CaptureMessage.forLink("https://x.test/1", "", "com.instagram.android")
        assertTrue(msg.contains("https://x.test/1"))
        assertTrue(msg.contains("إنستجرام"))
        assertTrue(msg.startsWith("📌"))
    }

    @Test fun captionIsCappedAtTelegramLimit() {
        val long = "أ".repeat(5000)
        val caption = CaptureMessage.forImage(long, "com.facebook.katana")
        assertTrue(caption.length <= CaptureMessage.MAX_CAPTION)
    }

    @Test fun clipDoesNotSplitSurrogatePairs() {
        val emoji = "\uD83D\uDE00" // one supplementary char, two chars in a String
        val text = "a".repeat(9) + emoji + "b"
        val clipped = CaptureMessage.clip(text, 10)
        assertEquals(9, clipped.length)
    }

    @Test fun unknownPackageIsShownAsIs() {
        assertEquals("com.example.app", CaptureMessage.appLabel("com.example.app"))
        assertEquals("الشاشة", CaptureMessage.appLabel(""))
    }
}
