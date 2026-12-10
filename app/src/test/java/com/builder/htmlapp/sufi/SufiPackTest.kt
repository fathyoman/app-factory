package com.builder.htmlapp.sufi

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pack's pin, the gzip path in, and the words a citation is allowed to say. */
class SufiPackTest {

    @Test fun pinCarriesTheVerifiedHash() {
        assertEquals(121_659_392L, SufiPack.BYTES)
        assertEquals(64, SufiPack.SHA256.length)
        assertEquals("587079def325640b106e1c76b43e0bb2e0d82dce746a26292cf1040cefd4d3e9", SufiPack.SHA256)
    }

    @Test fun gzipMagicIsRecognised() {
        assertTrue(SufiPackInstaller.isGzip(0x1f, 0x8b))
        assertFalse(SufiPackInstaller.isGzip(0x53, 0x51))
        assertFalse(SufiPackInstaller.isGzip(-1, -1))
    }

    @Test fun gzipIsDecompressedOnTheWayIn() {
        val payload = ByteArray(200_000) { (it % 251).toByte() }
        val packed = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(payload) } }.toByteArray()
        val restored = SufiPackInstaller.maybeGunzip(ByteArrayInputStream(packed)).use { it.readBytes() }
        assertTrue(payload.contentEquals(restored))
    }

    @Test fun plainBytesArePassedThroughUntouched() {
        val payload = "SQLite format 3\u0000".toByteArray()
        val out = SufiPackInstaller.maybeGunzip(ByteArrayInputStream(payload)).use { it.readBytes() }
        assertTrue(payload.contentEquals(out))
    }

    @Test fun jsonEscapesQuotesAndBackslashes() {
        assertEquals("\"a\\\"b\\\\c\\nd\"", SufiStore.jsonString("a\"b\\c\nd"))
    }

    @Test fun citationNamesBookAuthorAndPositionAndNoPage() {
        val hit = NawahSufiIndex.Hit(
            book = "مدارج السالكين",
            author = "ابن قيم الجوزية",
            heading = "غيرة المريد",
            passageOrd = 2595,
            headingOrd = 2300,
            chunkStart = 1,
            chunkEnd = 1,
            text = "نص",
            score = -16.6
        )
        val line = NawahSufiIndex.citation(hit)
        assertTrue(line, line.contains("مدارج السالكين"))
        assertTrue(line, line.contains("ابن قيم الجوزية"))
        assertFalse(line, line.contains("صفحة"))
        assertFalse(line, line.contains("page"))
    }

    @Test fun bundledGzipPinIsRecorded() {
        assertEquals(29_748_574L, SufiPack.GZ_BYTES)
        assertEquals("53ac4f88698226019be76dab538d81dc384a32f47c26373a5108ac7b63e3dc34", SufiPack.GZ_SHA256)
        assertEquals("sufi/sufi_corpus.db.gz", SufiPack.GZ_ASSET)
        assertEquals("sufi/sufi_corpus.db", SufiPack.DB_ASSET)
    }

    @Test fun autoUnpackOnlyStartsWhenNotReadyAndNothingRunning() {
        assertTrue(SufiPackInstaller.shouldStart(ready = false, inFlight = false))
        assertFalse(SufiPackInstaller.shouldStart(ready = true, inFlight = false))
        assertFalse(SufiPackInstaller.shouldStart(ready = false, inFlight = true))
        assertFalse(SufiPackInstaller.shouldStart(ready = true, inFlight = true))
    }

    @Test fun matchQuerySearchesHeadingsAndBookColumnToo() {
        val q = NawahSufiIndex.matchQuery("ذكر الموت")!!
        assertTrue(q, q.contains("heading_norm"))
        assertTrue(q, q.contains("stem_norm"))
        val phrase = NawahSufiIndex.matchQuery("صلى الله عليه وسلم", phrase = true)!!
        assertTrue(phrase, phrase.contains("body_norm"))
        assertTrue(phrase, phrase.contains("heading_norm"))
        assertTrue(phrase, phrase.contains("book_norm"))
    }

    @Test fun jsonCarriesTheCitationBesideTheText() {
        val hit = NawahSufiIndex.Hit("كتاب", null, null, 3, null, 10, 12, "نص المقطع", -1.5)
        val json = SufiStore.toJson(listOf(hit))
        assertTrue(json.startsWith("["))
        assertTrue(json.contains("\"book\":\"كتاب\""))
        assertTrue(json.contains("\"citation\":"))
        assertTrue(json.contains("\"passage\":3"))
        assertTrue(json.contains("\"headingOrd\":null"))
    }
}
