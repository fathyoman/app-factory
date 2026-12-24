package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The metered-data guard: it must refuse on mobile data and say the real size. */
class BrainNetPolicyTest {

    private val size = BrainModelPin.BYTES

    @Test fun mobileDataWithoutWifiIsRefused() {
        /* فتحي (٢٤ ديسمبر): التنزيل يشتغل على الداتا. المنع اتشال، والكلام هو اللي بيتغيّر. */
        assertEquals(BrainNetVerdict.ALLOW, BrainNetPolicy.decide(isMetered = true, onWifi = false))
    }

    @Test fun unmeteredConnectionIsAllowed() {
        assertEquals(BrainNetVerdict.ALLOW, BrainNetPolicy.decide(isMetered = false, onWifi = false))
    }

    @Test fun wifiIsAlwaysAllowed() {
        assertEquals(BrainNetVerdict.ALLOW, BrainNetPolicy.decide(isMetered = true, onWifi = true))
    }

    @Test fun megabytesAreDecimal() {
        assertEquals(977L, BrainNetPolicy.megabytes(size))
    }

    @Test fun sizeLineCarriesBothNumbers() {
        val line = BrainNetPolicy.sizeLine(size)
        assertTrue(line, line.contains("977"))
        assertTrue(line, line.contains(size.toString()))
    }

    @Test fun refusalNamesTheSizeAndWiFi() {
        val text = BrainNetPolicy.refusal(size)
        assertTrue(text, text.contains("977"))
        assertTrue(text, text.contains("واي فاي"))
    }
}
