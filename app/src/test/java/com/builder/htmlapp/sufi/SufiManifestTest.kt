package com.builder.htmlapp.sufi

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * البيان: الحقول اللي التطبيق بيثق فيها، والرفض برسالة واضحة لأي بيان مش سليم.
 * الاختبار بيقرا نفس الملف اللي بيتحط في الـAPK، عشان البصمة المثبتة في الكود تفضل مطابقة.
 */
class SufiManifestTest {

    private val asset = File("src/main/assets/sufi/manifest.txt")

    private fun text(): String = asset.readText(Charsets.UTF_8)

    /**
     * نفس البيان من غير سطور التنزيل. اختبارات الرفض بتبني عليه عشان «url» بقى موجود في الأصل
     * نفسه، فأي url بيتضاف عليها بقى «مفتاح مكرر» مش «مصدر مش معروف».
     */
    private fun withoutDownload(): String = text().lineSequence()
        .filterNot { it.startsWith("url ") || it.startsWith("gz_bytes ") || it.startsWith("gz_sha256 ") }
        .joinToString("\n")

    private fun ok(s: String): SufiManifest {
        val r = SufiManifest.parse(s)
        assertTrue(r.error, r.ok)
        return r.manifest!!
    }

    private fun rejected(s: String): String {
        val r = SufiManifest.parse(s)
        assertNull("كان لازم يترفض: " + s, r.manifest)
        assertTrue(r.error.isNotEmpty())
        return r.error
    }

    @Test fun theAssetOnDiskMatchesThePinInTheCode() {
        assertTrue("البيان لازم يكون في " + asset.absolutePath, asset.isFile)
        assertEquals(SufiPack.MANIFEST_SHA256, SufiPackHash.sha256(text().toByteArray(Charsets.UTF_8)))
    }

    @Test fun theBundledManifestCarriesTheVerifiedCorpus() {
        val m = ok(text())
        assertEquals(1, m.format)
        assertEquals(SufiManifest.DB_NAME, m.dbName)
        assertEquals(121_659_392L, m.bytes)
        assertEquals("587079def325640b106e1c76b43e0bb2e0d82dce746a26292cf1040cefd4d3e9", m.sha256)
        assertEquals(19, m.books)
        assertEquals(20_568, m.passages)
        assertEquals(2, m.schema)
        /* الفهرس مابقاش جوّه الـAPK: بقى بيتنزّل أول تشغيل من أصل الإصدار الثابت، والبيان
           لازم يقول الحجم والبصمة اللي الملف النازل هيتحقق بيهم قبل ما يتثبت. */
        assertFalse(m.bundled)
        assertEquals("https://github.com/fathyoman/app-factory/releases/download/sufi-pack/sufi_corpus.db.gz", m.url)
        assertEquals(29_748_574L, m.gzBytes)
        assertEquals("53ac4f88698226019be76dab538d81dc384a32f47c26373a5108ac7b63e3dc34", m.gzSha256)
    }

    @Test fun theManifestSurvivesBeingWrittenBackOut() {
        val m = ok(text())
        val again = ok(m.toText())
        assertEquals(m, again)
    }

    @Test fun aDownloadableManifestParsesWithItsSizeAndHash() {
        val m = ok(
            "format 1\nseq 2\ndb sufi_corpus.db\nbytes 1000\nsha256 " + "a".repeat(64) + "\n" +
                "books 251\npassages 300000\nschema 2\nnormalizer ar-norm-1\nstemmer light10-simplified\n" +
                "tokenizer unicode61 remove_diacritics 2\nmin_native 1200\nbuilt 2026-12-11T01:00:00+0200\n" +
                "url " + SufiManifest.URL_PREFIX + "v1200/sufi_corpus.db.gz\n" +
                "gz_bytes 500\ngz_sha256 " + "b".repeat(64) + "\n"
        )
        assertFalse(m.bundled)
        assertEquals(251, m.books)
        assertEquals(500L, m.gzBytes)
        assertEquals(1200, m.minNative)
        assertEquals("", SufiManifest.compatible(m, 1250L))
        assertTrue(SufiManifest.compatible(m, 1152L).contains("أحدث"))
    }

    @Test fun rejectsAManifestWithNoFormatOrBadOne() {
        assertTrue(rejected("seq 1\ndb sufi_corpus.db\n").isNotEmpty())
        val bad = text().replace("format 1", "format 9")
        assertTrue(rejected(bad).contains("صيغة"))
    }

    @Test fun rejectsAManifestBuiltByADifferentPipeline() {
        assertTrue(rejected(text().replace("stemmer light10-simplified", "stemmer porter")).contains("معالجة نص"))
        assertTrue(rejected(text().replace("schema 2", "schema 3")).contains("مخطط"))
        assertTrue(rejected(text().replace("tokenizer unicode61 remove_diacritics 2", "tokenizer unicode61")).isNotEmpty())
    }

    @Test fun rejectsMissingOrImpossibleNumbers() {
        assertTrue(rejected(text().replace("seq 20261210030247\n", "")).contains("تسلسل"))
        assertTrue(rejected(text().replace("bytes 121659392", "bytes 0")).contains("حجم"))
        assertTrue(rejected(text().replace("books 19", "books 0")).isNotEmpty())
        assertTrue(rejected(text().replace("passages 20568", "passages 0")).isNotEmpty())
    }

    @Test fun rejectsABadHash() {
        assertTrue(rejected(text().replace("587079def325640b106e1c76b43e0bb2e0d82dce746a26292cf1040cefd4d3e9", "xyz")).contains("بصمة"))
    }

    @Test fun rejectsADownloadFromSomewhereElse() {
        val stray = withoutDownload() + "url https://example.com/sufi_corpus.db.gz\ngz_bytes 10\ngz_sha256 " + "c".repeat(64) + "\n"
        assertTrue(rejected(stray).contains("مصدر"))
    }

    @Test fun rejectsDownloadFieldsWithoutTheOtherHalf() {
        val noGz = withoutDownload() + "url " + SufiManifest.URL_PREFIX + "v1/sufi_corpus.db.gz\n"
        assertTrue(rejected(noGz).isNotEmpty())
        val noUrl = withoutDownload() + "gz_bytes 10\ngz_sha256 " + "c".repeat(64) + "\n"
        assertTrue(rejected(noUrl).contains("عنوان"))
    }

    @Test fun rejectsJunkLinesAndRepeatedKeys() {
        assertTrue(rejected(text() + "notakeyvalue\n").contains("مش مفهوم"))
        assertTrue(rejected(text() + "books 19\n").contains("مكرر"))
    }

    @Test fun rejectsADatabaseWithSomeOtherName() {
        assertTrue(rejected(text().replace("db sufi_corpus.db", "db other.db")).contains("اسم ملف"))
    }

    @Test fun aCorpusThatNeedsANewerAppIsNotCompatible() {
        val m = ok(text())
        assertTrue(SufiManifest.compatible(m, 1000L).isEmpty())
        val newer = m.copy(minNative = 2000)
        assertTrue(SufiManifest.compatible(newer, 1152L).contains("أحدث"))
    }

    @Test fun anUnknownVersionCodeDoesNotBlockTheBooks() {
        val m = ok(text())
        assertTrue(SufiManifest.compatible(m, 0L).isEmpty())
    }

    @Test fun megabytesAreRoundedToTheNearest() {
        assertEquals(116L, SufiManifest(1, 1, "sufi_corpus.db", 121_659_392L, "", 1, 1, 2,
            SufiManifest.NORMALIZER, SufiManifest.STEMMER, SufiManifest.TOKENIZER, 1, "", null, 0L, null).megabytes)
    }

    @Test fun aSavedManifestKeepsItsDownloadFields() {
        val m = ok(
            "format 1\nseq 3\ndb sufi_corpus.db\nbytes 1000\nsha256 " + "a".repeat(64) + "\n" +
                "books 2\npassages 10\nschema 2\nnormalizer ar-norm-1\nstemmer light10-simplified\n" +
                "tokenizer unicode61 remove_diacritics 2\nmin_native 1\n" +
                "url " + SufiManifest.URL_PREFIX + "v3/sufi_corpus.db.gz\n" +
                "gz_bytes 400\ngz_sha256 " + "d".repeat(64) + "\n"
        )
        val again = ok(m.toText())
        assertEquals(m, again)
        assertNotNull(again.url)
    }
}
