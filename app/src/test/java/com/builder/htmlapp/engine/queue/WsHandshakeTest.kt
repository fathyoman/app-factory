package com.builder.htmlapp.engine.queue

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** المصافحة: مفتاح، قبول، وطلب. المتجه من RFC 6455 نفسه. */
class WsHandshakeTest {

    @Test
    fun theRfcExampleAcceptIsReproduced() {
        assertEquals("s3pPLMBiTxaQ9kYGzzhZRbK+xOo=", WsHandshake.accept("dGhlIHNhbXBsZSBub25jZQ=="))
    }

    @Test
    fun aGeneratedKeyIsSixteenBytesInBase64() {
        val k = WsHandshake.key()
        assertEquals(24, k.length)
        assertTrue(k.endsWith("=="))
        assertTrue(k != WsHandshake.key())
    }

    @Test
    fun aProperResponsePasses() {
        val key = WsHandshake.key()
        val head = "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
            "Sec-WebSocket-Accept: " + WsHandshake.accept(key) + "\r\n\r\n"
        assertNull(WsHandshake.verify(head, key))
    }

    @Test
    fun aWrongAcceptIsRefused() {
        val key = WsHandshake.key()
        val head = "HTTP/1.1 101 Switching Protocols\r\nSec-WebSocket-Accept: " +
            WsHandshake.accept("مفتاح تاني") + "\r\n\r\n"
        assertNotNull(WsHandshake.verify(head, key))
    }

    @Test
    fun somethingOtherThan101IsRefused() {
        val key = WsHandshake.key()
        val head = "HTTP/1.1 403 Forbidden\r\nSec-WebSocket-Accept: " + WsHandshake.accept(key) + "\r\n\r\n"
        val why = WsHandshake.verify(head, key)
        assertNotNull(why)
        assertTrue(why!!.contains("101"))
    }

    @Test
    fun theRequestCarriesThePathAndTheKey() {
        val key = WsHandshake.key()
        val req = WsHandshake.request("nova-bot.example.workers.dev", "/device/socket?token=abc", key)
        assertTrue(req.startsWith("GET /device/socket?token=abc HTTP/1.1\r\n"))
        assertTrue(req.contains("Host: nova-bot.example.workers.dev\r\n"))
        assertTrue(req.contains("Sec-WebSocket-Key: " + key + "\r\n"))
        assertTrue(req.contains("Sec-WebSocket-Version: 13\r\n"))
        assertTrue(req.endsWith("\r\n\r\n"))
    }
}
