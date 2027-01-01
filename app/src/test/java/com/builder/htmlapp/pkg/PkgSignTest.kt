package com.builder.htmlapp.pkg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.KeyPairGenerator
import java.security.Signature

/**
 * التوقيع: اللي بيتوقّع، واللي بيرفض.
 *
 * التست بيشتغل على بيان حقيقي موقّع بـ`scripts/pkg-key.mjs` (ECDSA P-256 · SHA-256 · DER).
 * يعني لو Node والكوتلن اتفقوا على شكل التوقيع، ده اللي بيثبته — مش كلام في تعليق.
 */
class PkgSignTest {

    private fun fixture(name: String): File {
        val candidates = listOf(File("../qa/pkg-fixtures/$name"), File("qa/pkg-fixtures/$name"))
        for (f in candidates) if (f.exists()) return f
        throw AssertionError("مفيش qa/pkg-fixtures/$name")
    }

    private fun publicKey(): String = fixture("test-public.b64").readText().trim()

    private fun signed(body: String, publicB64: String, privateKey: java.security.PrivateKey): String {
        val s = Signature.getInstance("SHA256withECDSA")
        s.initSign(privateKey)
        s.update(body.toByteArray(Charsets.UTF_8))
        return java.util.Base64.getEncoder().encodeToString(s.sign())
    }

    @Test
    fun theCommittedManifestVerifiesWithTheCommittedKey() {
        val result = PkgSign.verifyManifest(fixture("sample.manifest").readText(), publicKey())
        assertTrue("التوقيع اترفض: " + (result as? PkgSign.Result.Bad)?.why, result is PkgSign.Result.Ok)
    }

    @Test
    fun changingOneDigitBreaksTheSignature() {
        val text = fixture("sample.manifest").readText().replace("version 2", "version 3")
        val result = PkgSign.verifyManifest(text, publicKey())
        assertTrue(result is PkgSign.Result.Bad)
    }

    @Test
    fun anotherKeyDoesNotVerify() {
        val kp = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        val other = java.util.Base64.getEncoder().encodeToString(kp.public.encoded)
        val result = PkgSign.verifyManifest(fixture("sample.manifest").readText(), other)
        assertTrue(result is PkgSign.Result.Bad)
    }

    @Test
    fun withNoPinnedKeyNothingSignedIsAccepted() {
        val result = PkgSign.verifyManifest(fixture("sample.manifest").readText(), "")
        assertTrue(result is PkgSign.Result.Bad)
        assertTrue((result as PkgSign.Result.Bad).why.contains("مفيش مفتاح عام"))
        /* المفتاح الحقيقي بقى مثبّت: ده اللي بيخلي «مفيش مفتاح» حالة مقصودة في التست، مش
           الحالة اللي التطبيق بيشتغل بيها. */
        assertEquals(true, PkgSign.pinned())
    }

    @Test
    fun thePinnedKeyIsTheRealPackKeyNotTheFixtureKey() {
        val pinned = PkgSign.PINNED_PUBLIC_KEY
        assertTrue("المفتاح المثبّت فاضي", pinned.isNotBlank())
        /* مفتاح EC P-256 بصيغة SPKI DER = ٩١ بايت بالظبط. الطول ده بيقول إن اللي مثبّت مفتاح
           حقيقي مقروء، مش سطر اتلزق غلط. */
        val der = PkgBase64.decode(pinned)
        assertTrue("المفتاح المثبّت مش base64 صحيح", der != null)
        assertEquals(91, der!!.size)
        /* المفتاح التجريبي مش هو المفتاح الحقيقي: بيان الفيكستشر بيتحقق بمفتاحه، وبيترفض
           بالمفتاح المثبّت. لو الاتنين بقوا واحد يوم، التست ده بيفشل. */
        assertTrue(fixture("test-public.b64").readText().trim() != pinned)
        val withFixture = PkgSign.verifyManifest(fixture("sample.manifest").readText(), fixture("test-public.b64").readText().trim())
        assertTrue("بيان الفيكستشر مش بيتحقق بمفتاحه", withFixture is PkgSign.Result.Ok)
        val withPinned = PkgSign.verifyManifest(fixture("sample.manifest").readText())
        assertTrue("بيان الفيكستشر اتحقق بالمفتاح الحقيقي — يعني المفتاحين واحد", withPinned is PkgSign.Result.Bad)
    }

    @Test
    fun aBrokenManifestIsRejectedBeforeTheSignature() {
        val result = PkgSign.verifyManifest("مش بيان", publicKey())
        assertTrue(result is PkgSign.Result.Bad)
    }

    @Test
    fun garbageBase64IsRejected() {
        val r1 = PkgSign.verify("body".toByteArray(), "!!!", publicKey())
        assertTrue(r1 is PkgSign.Result.Bad)
        val r2 = PkgSign.verify("body".toByteArray(), "AAAA", "!!!")
        assertTrue(r2 is PkgSign.Result.Bad)
    }

    @Test
    fun aFreshKeyRoundTrip() {
        val kp = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        val pub = java.util.Base64.getEncoder().encodeToString(kp.public.encoded)
        val body = "format 1\nid design.x\ntype design\n"
        val sig = signed(body, pub, kp.private)
        assertTrue(PkgSign.verify(body.toByteArray(Charsets.UTF_8), sig, pub) is PkgSign.Result.Ok)
        assertTrue(PkgSign.verify((body + "x").toByteArray(Charsets.UTF_8), sig, pub) is PkgSign.Result.Bad)
    }

    @Test
    fun base64DecodesWhatItShouldAndRefusesTheRest() {
        assertEquals("hello", String(PkgBase64.decode("aGVsbG8=")!!, Charsets.UTF_8))
        assertEquals("Man", String(PkgBase64.decode("TWFu")!!, Charsets.UTF_8))
        assertEquals("hello", String(PkgBase64.decode("aGVs\nbG8=")!!, Charsets.UTF_8))
        assertEquals(1, PkgBase64.decode("AB==")!!.size)
        assertEquals(2, PkgBase64.decode("ABC=")!!.size)
        assertNull(PkgBase64.decode("abc"))
        assertNull(PkgBase64.decode("!!!!"))
        assertNull(PkgBase64.decode("aGVsbG8=AAAA"))
        /* padding في النص أو زيادة بعده أو حروف برّه الأبجدية: كله رفض، مش «كمّل اللي تعرفه». */
        assertNull(PkgBase64.decode("AA=A"))
        assertNull(PkgBase64.decode("AB=C"))
        assertNull(PkgBase64.decode("===="))
        assertNull(PkgBase64.decode("A==="))
        assertNull(PkgBase64.decode("A"))
        assertNull(PkgBase64.decode("AB"))
        assertNull(PkgBase64.decode(null))
        /* فاضي بقى مرفوض: القاعدة اتغيّرت بطلب main (padding آخره بس + الطول مضاعف ٤)،
           والقديم كان بيرجّع مصفوفة فاضية. ده تغيير في الدالة، مش تست اتظبّط عشان يعدّي. */
        assertNull(PkgBase64.decode(""))
    }
}
