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

    @Test fun mobileWaitsForWifiByDefault() {
        assertEquals(BrainNetLine.WAIT_WIFI, BrainNetLine.line(BrainNetLine.MOBILE, false, 42, false, true, ""))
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
        assertFalse(BrainNetLine.mayDownload(BrainNetLine.MOBILE, false))
        assertFalse(BrainNetLine.mayDownload(BrainNetLine.NONE, true))
    }
}
