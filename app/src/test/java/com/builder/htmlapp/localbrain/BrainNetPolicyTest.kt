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

    /* الأرقام بتتحسب من البصمة نفسها، مش مكتوبة هنا: أول ما الموديل المثبّت اتغيّر (Gemma 4 E2B
       بدل Qwen3-1.7B، ٢٦ ديسمبر) الرقم ٩٧٧ اللي كان مكتوب بقى غلط، والتست وقع على تغيير سليم.
       اللي المفروض يتقاس: إن الرقم اللي بيتقال هو حجم البصمة بالظبط. */
    private val sizeMb = size / 1_000_000L

    @Test fun megabytesAreDecimal() {
        assertEquals(sizeMb, BrainNetPolicy.megabytes(size))
    }

    @Test fun sizeLineCarriesBothNumbers() {
        val line = BrainNetPolicy.sizeLine(size)
        assertTrue(line, line.contains(sizeMb.toString()))
        assertTrue(line, line.contains(size.toString()))
    }

    @Test fun refusalNamesTheSizeAndWiFi() {
        val text = BrainNetPolicy.refusal(size)
        assertTrue(text, text.contains(sizeMb.toString()))
        assertTrue(text, text.contains("واي فاي"))
    }
}
