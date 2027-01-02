package com.builder.htmlapp.engine.queue

import java.io.ByteArrayInputStream
import java.io.EOFException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** الإطار: ترميز وفك، والقناع، والأطوال الثلاثة. ده اللي لو غلط مفيش أمر هيوصل خالص. */
class WsFrameTest {

    private val mask = byteArrayOf(0x11, 0x22, 0x33, 0x44)

    @Test
    fun aClientFrameIsMaskedAndComesBackTheSame() {
        val text = "{\"type\":\"result\",\"id\":8,\"ok\":true}"
        val bytes = WsFrame.encode(WsFrame.text(text), mask)
        assertTrue("بت القناع لازم يكون مرفوع", (bytes[1].toInt() and 0x80) != 0)
        val back = WsFrame.read(ByteArrayInputStream(bytes))
        assertEquals(WsFrame.TEXT, back.opcode)
        assertEquals(text, back.text())
    }

    @Test
    fun thePayloadOnTheWireIsNotThePlaintext() {
        val text = "التوبة"
        val bytes = WsFrame.encode(WsFrame.text(text), mask)
        val body = bytes.copyOfRange(bytes.size - text.toByteArray(Charsets.UTF_8).size, bytes.size)
        assertTrue("اللي ماشي على السلك مش النص", !String(body, Charsets.UTF_8).contains("التوبة"))
    }

    @Test
    fun aMediumPayloadUsesTheTwoByteLength() {
        val text = "x".repeat(300)
        val bytes = WsFrame.encode(WsFrame.text(text), mask)
        assertEquals(126, bytes[1].toInt() and 0x7F)
        assertEquals(text, WsFrame.read(ByteArrayInputStream(bytes)).text())
    }

    @Test
    fun aLargePayloadUsesTheEightByteLength() {
        val text = "y".repeat(70_000)
        val bytes = WsFrame.encode(WsFrame.text(text), mask)
        assertEquals(127, bytes[1].toInt() and 0x7F)
        assertEquals(text, WsFrame.read(ByteArrayInputStream(bytes)).text())
    }

    @Test
    fun aServerFrameWithoutAMaskIsRead() {
        /* السيرفر مابيقنّعش (RFC 6455 §5.1): إطار «pong» بايتين من غير قناع. */
        val bytes = byteArrayOf(0x8A.toByte(), 0x00)
        val f = WsFrame.read(ByteArrayInputStream(bytes))
        assertEquals(WsFrame.PONG, f.opcode)
        assertEquals(0, f.payload.size)
    }

    @Test
    fun pingAndCloseKeepTheirOpcodes() {
        val ping = WsFrame.read(ByteArrayInputStream(byteArrayOf(0x89.toByte(), 0x00)))
        assertEquals(WsFrame.PING, ping.opcode)
        val close = WsFrame.read(ByteArrayInputStream(byteArrayOf(0x88.toByte(), 0x00)))
        assertEquals(WsFrame.CLOSE, close.opcode)
    }

    @Test
    fun aFragmentComesBackWhole() {
        /* إطار متقطّع: «أه» + «لا» = «أهلا». مكتوب بالبايت عشان الـFIN يتحدد بإيدنا؛
           مفتاح القناع أصفار، فالبايتات هي هي النص. */
        val one = "أه".toByteArray(Charsets.UTF_8)
        val two = "لا".toByteArray(Charsets.UTF_8)
        val bytes = byteArrayOf(0x01, (0x80 or one.size).toByte(), 0, 0, 0, 0) + one +
            byteArrayOf(0x80.toByte(), (0x80 or two.size).toByte(), 0, 0, 0, 0) + two
        val f = WsFrame.read(ByteArrayInputStream(bytes))
        assertEquals("أهلا", f.text())
    }

    @Test(expected = EOFException::class)
    fun aHalfFrameIsAnErrorNotAnEmptyPayload() {
        WsFrame.read(ByteArrayInputStream(byteArrayOf(0x81.toByte())))
    }
}
