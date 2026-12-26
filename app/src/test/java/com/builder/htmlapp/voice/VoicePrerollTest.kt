package com.builder.htmlapp.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * الـpre-roll والواتساب: حاجتين نقيّتين، اختبارهم هو اللي بيثبت إن «أول كلمة بتتقطع» و«الاسم
 * اللي جوه «لماما»» اتحلّوا من غير موبايل.
 */
class VoicePrerollTest {

    @Test
    fun keepsOnlyTheLastBytes() {
        val p = VoicePreroll(8)
        p.push(byteArrayOf(1, 1, 1, 1))
        p.push(byteArrayOf(2, 2, 2, 2))
        p.push(byteArrayOf(3, 3, 3, 3))
        assertEquals(8, p.size())
        val out = p.flush()
        assertEquals(listOf<Byte>(2, 2, 2, 2, 3, 3, 3, 3), out.toList())
        assertEquals(0, p.size())
    }

    @Test
    fun flushEmpties() {
        val p = VoicePreroll(100)
        p.push(byteArrayOf(9, 9))
        assertEquals(2, p.flush().size)
        assertEquals(0, p.flush().size)
    }
}

class VoiceWhatsAppTest {

    @Test
    fun openChatByPlainName() {
        val m = VoiceWhatsApp.match("افتح واتساب ماما")
        assertEquals("ماما", m?.target)
        assertEquals("", m?.body)
    }

    @Test
    fun lamPrefixIsTriedBothWays() {
        val m = VoiceWhatsApp.match("ابعت واتساب لماما")
        assertEquals("لماما", m?.target)
        assertEquals("ماما", m?.alt)
    }

    @Test
    fun bodyAfterTheMarker() {
        val m = VoiceWhatsApp.match("ابعت واتساب لماما وقول لها أنا في الطريق")
        assertEquals("لماما", m?.target)
        assertEquals("انا في الطريق", m?.body)
    }

    @Test
    fun aSentenceWithNoWhatsappIsNotAWhatsappCommand() {
        assertNull(VoiceWhatsApp.match("اتصل بماما"))
        assertNull(VoiceWhatsApp.match("افتح يوتيوب"))
        assertNull(VoiceWhatsApp.match("واتساب"))
    }
}

class VoiceAskTest {

    @Test
    fun theConfirmSuffixIsNotSpoken() {
        val q = VoiceAsk.question("أتصل بـماما؟ (قول اه أو لا)")
        assertEquals("يا فتحي، أتصل بـماما؟", q)
    }

    @Test
    fun whatsappQuestion() {
        assertEquals("يا فتحي، أفتح واتساب ماما؟", VoiceAsk.whatsapp("ماما", ""))
    }
}
