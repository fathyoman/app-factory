package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** سطر حالة التنزيل: كل شرط من شرايط البوابة ليه حالة هنا. */
class BrainNetLineTest {

    @Test fun wifiWithNoFileSaysReady() {
        assertEquals(BrainNetLine.READY, BrainNetLine.line(BrainNetLine.WIFI, false, 0, false, false, ""))
    }

    @Test fun bigModelOnMobileWaitsForWifi() {
        val big = BrainNetLine.MOBILE_LIMIT_BYTES + 1
        assertEquals(BrainNetLine.WAIT_WIFI, BrainNetLine.line(BrainNetLine.MOBILE, false, 42, false, true, "", big))
    }

    @Test fun smallModelOnMobileDownloadsWithoutWaiting() {
        val small = BrainNetLine.MOBILE_LIMIT_BYTES
        assertEquals("بيكمّل من 42%", BrainNetLine.line(BrainNetLine.MOBILE, false, 42, false, true, "", small))
    }

    @Test fun thresholdIsOneHundredMebibytes() {
        assertEquals(104_857_600L, BrainNetLine.MOBILE_LIMIT_BYTES)
    }

    @Test fun mobileWithOwnerPermissionDownloads() {
        assertEquals("بيكمّل من 42%", BrainNetLine.line(BrainNetLine.MOBILE, true, 42, false, true, ""))
    }

    @Test fun noNetworkSaysSoInsteadOfFailing() {
        assertEquals(BrainNetLine.NO_NET, BrainNetLine.line(BrainNetLine.NONE, true, 10, false, false, ""))
    }

    @Test fun unknownNetworkDoesNotDownload() {
        assertEquals(BrainNetLine.UNKNOWN_NET, BrainNetLine.line(BrainNetLine.UNKNOWN, true, 0, false, false, ""))
        assertFalse(BrainNetLine.mayDownload(BrainNetLine.UNKNOWN, true))
    }

    @Test fun failureReasonIsShown() {
        assertEquals("وقف: فشل قبل التنزيل", BrainNetLine.line(BrainNetLine.WIFI, false, 0, false, false, "فشل قبل التنزيل"))
    }

    @Test fun readyWinsOverEverything() {
        assertEquals("", BrainNetLine.line(BrainNetLine.MOBILE, false, 100, true, false, "قديم"))
    }

    @Test fun kindFromCapabilities() {
        assertEquals(BrainNetLine.WIFI, BrainNetLine.kind(hasWifi = true, hasCellular = true, hasInternet = true))
        assertEquals(BrainNetLine.MOBILE, BrainNetLine.kind(hasWifi = false, hasCellular = true, hasInternet = true))
        assertEquals(BrainNetLine.NONE, BrainNetLine.kind(hasWifi = true, hasCellular = true, hasInternet = false))
        assertEquals(BrainNetLine.UNKNOWN, BrainNetLine.kind(hasWifi = false, hasCellular = false, hasInternet = true))
    }

    @Test fun mayDownloadMatrix() {
        assertTrue(BrainNetLine.mayDownload(BrainNetLine.WIFI, false))
        assertTrue(BrainNetLine.mayDownload(BrainNetLine.MOBILE, true))
        assertFalse(BrainNetLine.mayDownload(BrainNetLine.MOBILE, false, 500L * 1024 * 1024))
        assertTrue(BrainNetLine.mayDownload(BrainNetLine.MOBILE, false, BrainNetLine.MOBILE_LIMIT_BYTES))
        assertFalse(BrainNetLine.mayDownload(BrainNetLine.MOBILE, false, BrainNetLine.MOBILE_LIMIT_BYTES + 1))
        assertFalse(BrainNetLine.mayDownload(BrainNetLine.NONE, true))
    }
}
