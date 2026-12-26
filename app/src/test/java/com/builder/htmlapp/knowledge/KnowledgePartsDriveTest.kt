package com.builder.htmlapp.knowledge

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * المانيفست الحقيقي (٢٥ ديسمبر): ٨٨ جزء، كل جزء `order` + `name` + `bytes` + `sha256` +
 * `drive_file_id`، مفيش رابط جاهز. والوصول لدرايف بيرجّع 200 ومحتواه صفحة تسجيل دخول HTML
 * لما الملف مش مشارَك. التستات هنا بمانيفست اصطناعي بس: مفيش تنزيل حقيقي ولا حساب درايف.
 */
class KnowledgePartsDriveTest {

    @get:Rule val tmp = TemporaryFolder()

    private fun sha(c: Char) = c.toString().repeat(64)

    /**
     * مانيفست بنفس شكل الملف الحقيقي بالحرف: `archive{name,bytes,sha256,unzipped{name,bytes,sha256}}`،
     * و`parts[]` بـ`order` من الصفر + `name` + `bytes` + `sha256` + `drive_file_id`، ومن غير
     * `url` ومن غير `totalBytes`. الأرقام والمعرّفات هنا اصطناعية — مش من الملف الحقيقي.
     */
    private fun driveManifest(parts: List<Pair<Int, Long>>, withIds: Boolean = true): String {
        val total = parts.sumOf { it.second }
        val o = JSONObject()
        o.put("dataset", "اصطناعي للاختبار")
        o.put("format", "gzip-compressed SQLite archive split into fixed-size parts")
        val archive = JSONObject()
            .put("name", "knowledge_nova.db.gz")
            .put("bytes", total)
            .put("sha256", sha('a'))
            .put("unzipped", JSONObject()
                .put("name", "knowledge_nova.db")
                .put("bytes", 2_785_636_352L)
                .put("sha256", sha('c')))
        o.put("archive", archive)
        val arr = JSONArray()
        for ((order, bytes) in parts) {
            val p = JSONObject()
            p.put("order", order)
            p.put("name", "nova.gz.part-" + order.toString().padStart(2, '0'))
            p.put("bytes", bytes)
            p.put("sha256", sha('b'))
            if (withIds) p.put("drive_file_id", "1AbCdEfGhIjKlMnOpQrStUvWxYz012345$order")
            arr.put(p)
        }
        o.put("parts", arr)
        return o.toString()
    }

    private fun downloader(
        contentTypes: List<String?> = listOf(null),
        body: (File) -> Unit,
        seen: MutableList<String> = mutableListOf()
    ): KnowledgeDownloader {
        var i = 0
        return KnowledgeDownloader(
            dir = tmp.newFolder(),
            freeBytes = { 10L * 1024 * 1024 * 1024 },
            onWifi = { true },
            verifyDb = { null },
            fetchPart = { url, _, f -> seen.add(url); body(f); true },
            lastContentType = { contentTypes[minOf(i++, contentTypes.size - 1)] },
            unpack = { _, _ -> sha('b') },
            sha256 = { sha('b') }
        )
    }

    @Test
    fun `the real manifest shape parses and builds the drive link from the file id`() {
        val m = PartsManifest.parse(driveManifest(listOf(0 to 100L, 1 to 200L)))
        assertNotNull(m)
        assertEquals(2, m!!.parts.size)
        assertEquals(listOf(0, 1), m.parts.map { it.n })
        assertEquals(300L, m.totalBytes)
        assertEquals(sha('a'), m.sha256)
        assertEquals(2_785_636_352L, m.unpackedBytes)
        val first = m.parts[0]
        assertEquals("1AbCdEfGhIjKlMnOpQrStUvWxYz0123450", first.driveId)
        assertEquals("https://drive.google.com/uc?export=download&id=" + first.driveId, first.url)
    }

    @Test
    fun `the real layout with 88 parts numbered from zero parses`() {
        val parts = (0 until 88).map { it to if (it == 87) 12_615_248L else 25_165_824L }
        val m = PartsManifest.parse(driveManifest(parts))
        assertNotNull(m)
        assertEquals(88, m!!.parts.size)
        assertEquals(0, m.parts.first().n)
        assertEquals(87, m.parts.last().n)
        assertEquals(2_202_041_936L, m.totalBytes)
        assertEquals(2_785_636_352L, m.unpackedBytes)
        assertEquals(sha('a'), m.sha256)
        assertTrue(m.parts.all { it.url.startsWith("https://drive.google.com/uc?export=download&id=") })
    }

    @Test
    fun `a gap in a zero based manifest is still refused`() {
        assertNull(PartsManifest.parse(driveManifest(listOf(0 to 100L, 2 to 100L))))
        assertNull(PartsManifest.parse(driveManifest(listOf(1 to 100L, 3 to 100L))))
    }

    @Test
    fun `a manifest without a link and without an id is refused`() {
        assertNull(PartsManifest.parse(driveManifest(listOf(0 to 100L), withIds = false)))
    }

    @Test
    fun `an html login page instead of bytes is a failure that names the account, not the network`() {
        val why = KnowledgeParts.rejectReason("text/html; charset=utf-8", "<!DO".toByteArray(), 100L, 42L)
        assertEquals("درايف رجّع صفحة بدل بايتات — محتاج تأكيد أو حساب، مش مشكلة شبكة", why)
        /* حتى لو الحجم طابق بالصدفة، النوع بيحكم الأول. */
        val same = KnowledgeParts.rejectReason("TEXT/HTML", "<!DO".toByteArray(), 42L, 42L)
        assertTrue(same.contains("حساب"))
    }

    /* ٢٥ ديسمبر — السبب الجذري لوقوف فتحي على الجزء 1: الترويسة في أول جزء بس. */
    @Test
    fun `parts after the first have no gzip header and that is not a failure`() {
        val second = byteArrayOf(0x99.toByte(), 0xd0.toByte(), 0x31, 0x0f)
        assertEquals("", KnowledgeParts.rejectReason("application/octet-stream", second, 25_165_824L, 25_165_824L, requireGzipHead = false))
        /* ونفس البايتات لو اتفحصت كأول جزء لازم تترفض — الفحص مش اتشال، اتحدّد مكانه. */
        assertTrue(KnowledgeParts.rejectReason("application/octet-stream", second, 25_165_824L, 25_165_824L)
            .contains("ترويسة gzip"))
    }

    @Test
    fun `a page whose content type lies is still caught by the first byte`() {
        assertTrue(KnowledgeParts.looksLikePage("<!DOCTYPE html>".toByteArray()))
        assertTrue(KnowledgeParts.looksLikePage("{\"error\":1}".toByteArray()))
        assertFalse(KnowledgeParts.looksLikePage(byteArrayOf(0x1f, 0x8b.toByte())))
        assertFalse(KnowledgeParts.looksLikePage(null))
        val why = KnowledgeParts.rejectReason("application/octet-stream", "<html>".toByteArray(), 100L, 100L)
        assertTrue(why, why.contains("صفحة HTML"))
    }

    @Test
    fun `bytes that are not gzip are refused`() {
        val why = KnowledgeParts.rejectReason("application/octet-stream", byteArrayOf(0x50, 0x4b), 100L, 100L)
        assertTrue(why, why.contains("gzip"))
        /* الرسالة بتقول إن ده أول جزء — عشان مايتفهمش إن كل جزء محتاج ترويسة. */
        assertTrue(why, why.contains("أول جزء"))
        assertTrue(KnowledgeParts.headIsGzip(byteArrayOf(0x1f, 0x8b.toByte())))
        assertFalse(KnowledgeParts.headIsGzip(byteArrayOf(0x1f)))
        assertFalse(KnowledgeParts.headIsGzip(null))
    }

    @Test
    fun `a wrong size is refused and says both numbers`() {
        val why = KnowledgeParts.rejectReason("application/octet-stream", byteArrayOf(0x1f, 0x8b.toByte()), 25_165_824L, 1024L)
        assertTrue(why.contains("الحجم مش مطابق"))
        assertTrue(why.contains("25165824"))
        assertTrue(why.contains("1024"))
    }

    @Test
    fun `a clean gzip of the right size passes`() {
        assertEquals("", KnowledgeParts.rejectReason("application/octet-stream", byteArrayOf(0x1f, 0x8b.toByte()), 100L, 100L))
        assertEquals("", KnowledgeParts.rejectReason(null, byteArrayOf(0x1f, 0x8b.toByte()), 100L, 100L))
    }

    @Test
    fun `an html body written to the part file is rejected by the downloader, not counted`() {
        val seen = mutableListOf<String>()
        val d = downloader(contentTypes = listOf("text/html; charset=utf-8"), body = { f -> f.writeText("<html>Sign in</html>") }, seen = seen)
        val m = PartsManifest.parse(driveManifest(listOf(0 to 100L)))!!
        val r = d.run(m, File(tmp.root, "salma.db"))
        assertFalse(r.ok)
        assertTrue("السبب لازم يقول حساب/تأكيد مش شبكة: " + r.why, r.why.contains("حساب"))
        assertTrue("ولازم ينفي إنها مشكلة شبكة: " + r.why, r.why.contains("مش مشكلة شبكة"))
        /* والرابط اللي اتحاول كان مبني من drive_file_id */
        assertEquals("https://drive.google.com/uc?export=download&id=" + m.parts[0].driveId, seen[0])
        assertFalse("القاعدة مااتلمستش", File(tmp.root, "salma.db").exists())
    }

    @Test
    fun `non gzip bytes are rejected by the downloader`() {
        val d = downloader(body = { f -> f.writeBytes(ByteArray(100) { 7 }) })
        val m = PartsManifest.parse(driveManifest(listOf(0 to 100L)))!!
        val r = d.run(m, File(tmp.root, "salma.db"))
        assertFalse(r.ok)
        assertTrue(r.why.contains("gzip"))
    }

    @Test
    fun `a size mismatch is rejected by the downloader`() {
        val d = downloader(body = { f -> f.writeBytes(byteArrayOf(0x1f, 0x8b.toByte()) + ByteArray(10)) })
        val m = PartsManifest.parse(driveManifest(listOf(0 to 100L)))!!
        val r = d.run(m, File(tmp.root, "salma.db"))
        assertFalse(r.ok)
        assertTrue(r.why.contains("الحجم مش مطابق"))
    }

    /* الصفحة بتعرض حكم البريدج: نفس القارئ هو اللي بيقول سليم ولا لأ، والصفحة مش بتعيد التحقق. */
    @Test
    fun `a good manifest is described with parts and sizes`() {
        val o = JSONObject(PartsManifest.describe(driveManifest(listOf(0 to 100L, 1 to 200L))))
        assertTrue(o.getBoolean("ok"))
        assertEquals(2, o.getInt("parts"))
        assertEquals(300L, o.getLong("bytes"))
        assertEquals(2_785_636_352L, o.getLong("unpacked"))
    }

    @Test
    fun `a file that is not json is refused with a reason the page can show`() {
        val o = JSONObject(PartsManifest.describe("اسم الكتاب: كذا\nمفيش JSON هنا"))
        assertFalse(o.getBoolean("ok"))
        assertTrue(o.getString("why").contains("مش JSON"))
    }

    @Test
    fun `a manifest with a missing part is refused`() {
        val o = JSONObject(PartsManifest.describe(driveManifest(listOf(0 to 100L, 2 to 200L))))
        assertFalse(o.getBoolean("ok"))
        assertTrue(o.getString("why").isNotEmpty())
    }

    @Test
    fun `an empty file is refused`() {
        assertFalse(JSONObject(PartsManifest.describe("")).getBoolean("ok"))
    }

    /* ---- حدود المانيفست وصيغة البصمة ---- */

    @Test
    fun `a manifest with too many parts is refused`() {
        val many = (0 until 1001).map { it to 1L }
        assertNull(PartsManifest.parse(driveManifest(many)))
    }

    @Test
    fun `a signature that is not lowercase hex is refused`() {
        val notHex = "z".repeat(64)
        val o = JSONObject(driveManifest(listOf(0 to 100L)))
        o.getJSONArray("parts").getJSONObject(0).put("sha256", notHex)
        assertNull(PartsManifest.parse(o.toString()))
        assertTrue(PartsManifest.isSha256(sha('a')))
        assertFalse(PartsManifest.isSha256(notHex))
        assertFalse(KnowledgeParts.shaMatches(notHex, sha('a')))
    }

    @Test
    fun `an oversized manifest text is refused`() {
        val big = "{\"x\":\"" + "a".repeat(PartsManifest.MAX_MANIFEST_BYTES) + "\"}"
        assertNull(PartsManifest.parse(big))
    }

    @Test
    fun `the library id is kept so a different library can be refused`() {
        val o = JSONObject(driveManifest(listOf(0 to 100L)))
        o.put("library_id", "salma-main")
        o.put("version", 3)
        val m = PartsManifest.parse(o.toString())
        assertNotNull(m)
        assertEquals("salma-main", m!!.libraryId)
        assertEquals(3, m.version)
    }

    /* ---- قرار الملف المفكوك قبل الاستبدال ---- */

    @Test
    fun `a wrong unpacked size is refused`() {
        val m = PartsManifest.parse(driveManifest(listOf(0 to 100L)))!!
        val why = KnowledgeParts.unpackedVerdict(m, 2_000L, true, null)
        assertTrue(why != null && why.contains("مش مطابق"))
    }

    @Test
    fun `bytes that are not sqlite are refused`() {
        val m = PartsManifest.parse(driveManifest(listOf(0 to 100L)))!!
        val why = KnowledgeParts.unpackedVerdict(m, m.unpackedBytes, false, null)
        assertTrue(why != null && why.contains("SQLite"))
    }

    @Test
    fun `a broken schema is refused with its own reason`() {
        val m = PartsManifest.parse(driveManifest(listOf(0 to 100L)))!!
        val why = KnowledgeParts.unpackedVerdict(m, m.unpackedBytes, true, "ناقصة جداول: passages")
        assertEquals("ناقصة جداول: passages", why)
    }

    @Test
    fun `a clean database passes`() {
        val m = PartsManifest.parse(driveManifest(listOf(0 to 100L)))!!
        assertNull(KnowledgeParts.unpackedVerdict(m, m.unpackedBytes, true, null))
    }

    /* القاعدة اللي حددها فتحي: مانيفست من غير library_id لازم يبقى مقبول، ولو رفضناه الزرار بيقف. */
    private fun manifestWith(libraryId: String, version: Int): PartsManifest {
        val o = JSONObject(driveManifest(listOf(0 to 100L)))
        if (libraryId.isNotEmpty()) o.put("library_id", libraryId)
        if (version > 0) o.put("version", version)
        return PartsManifest.parse(o.toString())!!
    }

    @Test
    fun `a manifest without a library id is accepted when nothing is installed`() {
        val m = manifestWith("", 0)
        assertEquals("", m.libraryId)
        assertTrue(KnowledgeParts.accept(m, "", 0, "", false) is KnowledgeParts.Accept.Ok)
    }

    @Test
    fun `a manifest with the same library id is accepted`() {
        assertTrue(KnowledgeParts.accept(manifestWith("salma-main", 3), "salma-main", 2, "", false) is KnowledgeParts.Accept.Ok)
    }

    @Test
    fun `a manifest for another library needs a confirmation`() {
        val d = KnowledgeParts.accept(manifestWith("salma-2", 1), "salma-main", 1, sha('d'), false)
        assertTrue(d is KnowledgeParts.Accept.Other)
        assertTrue((d as KnowledgeParts.Accept.Other).why.contains("مكتبة تانية"))
        /* وبعد التأكيد بيمشي. */
        assertTrue(KnowledgeParts.accept(manifestWith("salma-2", 1), "salma-main", 1, sha('d'), true) is KnowledgeParts.Accept.Ok)
    }

    @Test
    fun `an older version is refused`() {
        assertTrue(KnowledgeParts.accept(manifestWith("salma-main", 2), "salma-main", 3, sha('d'), false) is KnowledgeParts.Accept.Older)
    }

    @Test
    fun `a manifest without a version is not judged as older`() {
        assertTrue(KnowledgeParts.accept(manifestWith("salma-main", 0), "salma-main", 9, sha('d'), false) is KnowledgeParts.Accept.Ok)
    }

    /* الترتيب اللي اتفق عليه: نفس الأرشيف → مفيش سؤال؛ مختلف وبدون تعريف → سؤال. */
    @Test
    fun `the same archive is recognised without asking`() {
        val m = manifestWith("", 0)
        assertTrue(KnowledgeParts.accept(m, "salma-main", 3, sha('a'), false) is KnowledgeParts.Accept.Same)
    }

    @Test
    fun `a different archive without a library id asks before replacing`() {
        val d = KnowledgeParts.accept(manifestWith("", 0), "salma-main", 0, sha('d'), false)
        assertTrue(d is KnowledgeParts.Accept.Other)
        assertTrue((d as KnowledgeParts.Accept.Other).why.contains("مفيهوش تعريف مكتبة"))
    }

    @Test
    fun `a different archive with a matching library id goes ahead`() {
        val d = KnowledgeParts.accept(manifestWith("salma-main", 2), "salma-main", 1, sha('d'), false)
        assertTrue(d is KnowledgeParts.Accept.Ok)
    }
}
