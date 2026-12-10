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
            passageId = 2595L,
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

    @Test fun theTimeLeftIsNotGuessedBeforeThereIsAMeasurement() {
        assertEquals(-1L, SufiPackInstaller.etaSeconds(1000L, 500_000L, 500_000L, 2_000_000L))
        assertEquals(-1L, SufiPackInstaller.etaSeconds(5000L, 0L, 0L, 2_000_000L))
        assertEquals(-1L, SufiPackInstaller.etaSeconds(5000L, 10L, 2_000_000L, 2_000_000L))
    }

    @Test fun theTimeLeftFollowsTheSpeedSoFar() {
        // 500 KB in 10 s and 1.5 MB to go is 30 s more.
        assertEquals(30L, SufiPackInstaller.etaSeconds(10_000L, 500_000L, 500_000L, 2_000_000L))
        // 1 MB in 4 s and 1 MB to go is 4 s more.
        assertEquals(4L, SufiPackInstaller.etaSeconds(4_000L, 1_000_000L, 1_000_000L, 2_000_000L))
    }

    @Test fun aBigCorpusAsksForRoomForBothCopies() {
        val big = SufiManifest(
            1, 2, SufiManifest.DB_NAME, 1_061_154_816L, "a".repeat(64), 250, 184_771, 2,
            SufiManifest.NORMALIZER, SufiManifest.STEMMER, SufiManifest.TOKENIZER, 1155, "",
            SufiManifest.URL_PREFIX + "v250/sufi_corpus.db.gz", 244_962_641L, "b".repeat(64)
        )
        // gz + database + margin, which is the peak while both files exist.
        assertEquals(1_061_154_816L + 244_962_641L + SufiPack.SPACE_MARGIN, SufiPackInstaller.needBytes(big))
        assertTrue(SufiPackInstaller.needBytes(big) < 1_500_000_000L)
        assertEquals(1374L, SufiPackInstaller.megabytes(SufiPackInstaller.needBytes(big)))
    }

    @Test fun theInstallerKnowsWhereTheBundledFilesLive() {
        assertEquals("sufi/manifest.txt", SufiPack.MANIFEST_ASSET)
        assertEquals("sufi/sufi_corpus.db.gz", SufiPack.GZ_ASSET)
        assertEquals("sufi/sufi_corpus.db", SufiPack.DB_ASSET)
        assertEquals(64, SufiPack.MANIFEST_SHA256.length)
        assertEquals("sufi_corpus.db", SufiPack.FILE)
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
        val hit = NawahSufiIndex.Hit(
            passageId = 3L,
            book = "كتاب",
            author = null,
            heading = null,
            passageOrd = 3,
            headingOrd = null,
            chunkStart = 10,
            chunkEnd = 12,
            text = "نص المقطع",
            score = -1.5
        )
        val json = SufiStore.toJson(listOf(hit))
        assertTrue(json.startsWith("["))
        assertTrue(json.contains("\"book\":\"كتاب\""))
        assertTrue(json.contains("\"citation\":"))
        assertTrue(json.contains("\"passage\":3"))
        assertTrue(json.contains("\"headingOrd\":null"))
    }
}
