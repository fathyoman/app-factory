package com.builder.htmlapp.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * بروتوكول برنامج الكمبيوتر: الأرقام دي اتولدت من نفس التركيب في Python (desktop/nova/crypto.py)،
 * والعميل اتنفّذ على السيرفر الحقيقي كمان (إقران، hello، sys، fs.list، op بموافقة، ونتيجة
 * exitCode 0). التست هنا بيثبّت الرياضيات: أي تغيير في ترتيب النص الموقّع أو في اشتقاق المفتاح
 * بيكسر كل طلب بـ401، وده لازم يبان هنا قبل الموبايل.
 */
class DesktopProtocolTest {

    private val code = "ABCD2345"
    private val deviceId = "9f3a1b2c3d4e"
    private val keyHex = "71d06f2d3ec14ca04d47a8aaa49a3ecbc68ea433ae7ad02eb9a7cd28d503a7c8"
    private val nonce = "00112233445566778899aabbccddeeff"

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    @Test fun thePairKeyIsHkdfSha256OverTheCodeAndTheDeviceId() {
        assertEquals(keyHex, hex(DesktopProtocol.pairKey(code, deviceId)))
    }

    @Test fun theCodeIsNormalisedTheWayTheScreenShowsIt() {
        assertEquals("ABCD2345", DesktopProtocol.normalizeCode("abcd-2345"))
        assertEquals(DesktopProtocol.pairKey("ABCD2345", deviceId).toList(),
            DesktopProtocol.pairKey(" abcd 2345 ", deviceId).toList())
    }

    @Test fun thePairProofCoversTheClientNonce() {
        val k = DesktopProtocol.pairKey(code, deviceId)
        assertEquals("10fc2eba6236413dca446d7eb47e8c746e1e1ec1ec3901365c67c2bacb0e5a65",
            DesktopProtocol.pairProof(k, nonce))
    }

    @Test fun theSignedTextIsSixLinesInThisOrder() {
        val body = """{"op":"sys"}""".toByteArray(Charsets.UTF_8)
        assertEquals(
            "POST\n/v1/op\n\n1700000000000\n$nonce\n35b7a252eed4ec058a21ab431eb8429e7f56872350400d368e63b5fdc13b07d4",
            DesktopProtocol.canonical("POST", "/v1/op", 1_700_000_000_000L, nonce, body)
        )
    }

    @Test fun theQueryIsSignedSeparatelyFromThePath() {
        val text = DesktopProtocol.canonical("GET", "/v1/fs/list?path=/home/a", 1L, nonce, ByteArray(0))
        assertEquals("/v1/fs/list", text.split("\n")[1])
        assertEquals("path=/home/a", text.split("\n")[2])
    }

    @Test fun theSignatureIsHmacOverThatText() {
        val body = """{"op":"sys"}""".toByteArray(Charsets.UTF_8)
        assertEquals("759fca329aeecb5c51833beab5e4cf54ac25b02f25dcd8a8ac13720131f58c7a",
            DesktopProtocol.sign("a".repeat(64), "POST", "/v1/op", 1_700_000_000_000L, nonce, body))
    }

    @Test fun theSealedPairingReplyOpensAndItsTagIsChecked() {
        val plain = DesktopProtocol.openSealed(
            DesktopProtocol.pairKey(code, deviceId),
            "Dx4tPEtaaXiHlqW0w9Lh8A==",
            "S2PUavSypOpVY4rJpgwm/PV7lCrx3ZfJH7HaLh0Ut0ghsDSDMBf/o9eMrv6WDtGd5SKl3zKnb5Sfln0hqQbyyjGxWhXYGzl0NqYF+FhqLSmmlZc9NKlgwDDclfqtu9ksnoQ5qA/4r281m5+/SEcCG/hQI13wGerWO5J4NWNexY25CX5MfmadwztaJt8dYGpP1pfJ1lxZOGKzbFhbDSOAq50Sgg==",
            "5YtZDyCD1ggbr0a2KEWCz9oRlZvUcTLuyKAaZhd69ko=",
            "aad-x"
        )
        assertTrue(plain.contains("\"clientId\":\"cl-1\""))
        assertTrue(plain.contains("\"deviceName\":\"PC\""))
    }

    @Test(expected = IllegalStateException::class)
    fun aTamperedSealedReplyIsRefused() {
        DesktopProtocol.openSealed(
            DesktopProtocol.pairKey(code, deviceId),
            "Dx4tPEtaaXiHlqW0w9Lh8A==",
            "S2PUavSypOpVY4rJpgwm/PV7lCrx3ZfJH7HaLh0Ut0ghsDSDMBf/o9eMrv6WDtGd5SKl3zKnb5Sfln0hqQbyyjGxWhXYGzl0NqYF+FhqLSmmlZc9NKlgwDDclfqtu9ksnoQ5qA/4r281m5+/SEcCG/hQI13wGerWO5J4NWNexY25CX5MfmadwztaJt8dYGpP1pfJ1lxZOGKzbFhbDSOAq50Sgg==",
            "5YtZDyCD1ggbr0a2KEWCz9oRlZvUcTLuyKAaZhd69ko=",
            "wrong-aad"
        )
    }

    @Test fun onlyTheLocalNetworkIsReachable() {
        for (h in listOf("192.168.1.50", "10.0.0.7", "172.16.3.9", "127.0.0.1", "localhost", "169.254.1.1")) {
            assertTrue(h, DesktopClient.isLanHost(h))
        }
        for (h in listOf("8.8.8.8", "172.32.1.1", "example.com", "1.1.1.1", "192.169.1.1")) {
            assertFalse(h, DesktopClient.isLanHost(h))
        }
    }
}
