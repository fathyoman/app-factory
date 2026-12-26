package com.builder.htmlapp.knowledge

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * تستات حتمية لمنطق المكتبة الكبيرة: من غير تنزيل حقيقي، ومن غير أي وصول لحساب درايف.
 * كل الحالات هنا بتشتغل على مانيفست اصطناعي وأرقام ثابتة.
 */
class KnowledgePartsTest {

    private fun sha(c: Char) = c.toString().repeat(64)

    private fun manifest(
        parts: List<Pair<Int, Long>>,
        total: Long = parts.sumOf { it.second },
        shaFinal: String = sha('a'),
        unpacked: Long = 2_785_636_352L
    ): String {
        val o = JSONObject()
        o.put("version", 3)
        o.put("totalBytes", total)
        o.put("sha256", shaFinal)
        o.put("unpackedBytes", unpacked)
        val arr = org.json.JSONArray()
        for ((n, bytes) in parts) {
            val p = JSONObject()
            p.put("n", n)
            p.put("bytes", bytes)
            p.put("sha256", sha('b'))
            p.put("url", "https://example.invalid/part$n.gz")
            arr.put(p)
        }
        o.put("parts", arr)
        return o.toString()
    }

    @Test
    fun `a well formed manifest parses and keeps the order`() {
        val m = PartsManifest.parse(manifest(listOf(1 to 100L, 2 to 200L, 3 to 300L)))
        assertNotNull(m)
        assertEquals(3, m!!.parts.size)
        assertEquals(listOf(1, 2, 3), m.parts.map { it.n })
        assertEquals(600L, m.totalBytes)
    }

    @Test
    fun `a gap in the numbering is refused`() {
        assertNull(PartsManifest.parse(manifest(listOf(1 to 100L, 3 to 300L))))
    }

    @Test
    fun `a duplicated part number is refused`() {
        assertNull(PartsManifest.parse(manifest(listOf(1 to 100L, 1 to 100L))))
    }

    @Test
    fun `a part without a sha or with a short one is refused`() {
        val raw = manifest(listOf(1 to 100L)).replace(sha('b'), "abc")
        assertNull(PartsManifest.parse(raw))
    }

    @Test
    fun `a total that does not match the parts is refused`() {
        assertNull(PartsManifest.parse(manifest(listOf(1 to 100L, 2 to 100L), total = 999L)))
    }

    @Test
    fun `a non https url is refused`() {
        val raw = manifest(listOf(1 to 100L)).replace("https://example.invalid/part1.gz", "http://example.invalid/part1.gz")
        assertNull(PartsManifest.parse(raw))
    }

    @Test
    fun `an empty or broken manifest is null, not a crash`() {
        assertNull(PartsManifest.parse(null))
        assertNull(PartsManifest.parse(""))
        assertNull(PartsManifest.parse("{"))
        assertNull(PartsManifest.parse("{\"parts\":[]}"))
    }

    @Test
    fun `the next part is the first incomplete one, in order`() {
        val m = PartsManifest.parse(manifest(listOf(1 to 100L, 2 to 200L, 3 to 300L)))!!
        assertEquals(1, KnowledgeParts.nextPart(m, emptyMap())!!.n)
        assertEquals(2, KnowledgeParts.nextPart(m, mapOf(1 to 100L))!!.n)
        assertEquals(2, KnowledgeParts.nextPart(m, mapOf(1 to 100L, 2 to 40L))!!.n)
        assertNull(KnowledgeParts.nextPart(m, mapOf(1 to 100L, 2 to 200L, 3 to 300L)))
    }

    @Test
    fun `resume counts the bytes already on disk and stops at the declared size`() {
        val m = PartsManifest.parse(manifest(listOf(1 to 100L, 2 to 200L)))!!
        val have = mapOf(1 to 100L, 2 to 60L)
        assertEquals(1, KnowledgeParts.doneParts(m, have))
        assertEquals(160L, KnowledgeParts.doneBytes(m, have))
        assertFalse(KnowledgeParts.allDone(m, have))
        // حجم أكبر من المعلن مايزودش الإجمالي
        assertEquals(300L, KnowledgeParts.doneBytes(m, mapOf(1 to 500L, 2 to 500L)))
        assertTrue(KnowledgeParts.allDone(m, mapOf(1 to 500L, 2 to 500L)))
    }

    @Test
    fun `space is checked for the compressed and the unpacked file before the first byte`() {
        val m = PartsManifest.parse(manifest(listOf(1 to 2_202_041_936L), unpacked = 2_785_636_352L))!!
        val need = KnowledgeParts.neededBytes(m)
        assertTrue(need > 2_202_041_936L + 2_785_636_352L)
        assertFalse(KnowledgeParts.canStart(2_202_041_936L, m))
        assertFalse(KnowledgeParts.canStart(need - 1, m))
        assertTrue(KnowledgeParts.canStart(need, m))
    }

    /**
     * ٢٦ ديسمبر: تليفون فيه الـ٨٨ جزء كلهم مايتطلبش مساحة المضغوط تاني. الحساب القديم كان بيطلب
     * ٥ جيجا فاضية عشان يعمل حاجة مش محتاجة ولا بايت جديد — والنتيجة إن التركيب بيقف على المساحة
     * والمكتبة موجودة أصلًا.
     */
    @Test
    fun `parts already on disk are not asked for twice`() {
        val total = 2_202_041_936L
        val unpacked = 2_785_636_352L
        val m = PartsManifest.parse(manifest(listOf(1 to total), unpacked = unpacked))!!
        val allOnDisk = KnowledgeParts.neededBytes(m, total)
        assertTrue("المطلوب لازم يبقى المفكوك بس + الهامش: $allOnDisk", allOnDisk < unpacked * 2)
        assertTrue("مش المفكوك + المضغوط", allOnDisk > unpacked)
        /* القديم كان بيطلب المضغوط + المفكوك مع بعض؛ الجديد المفكوك بس. */
        val withNothingOnDisk = KnowledgeParts.neededBytes(m)
        assertTrue("لازم يبقى أقل من القديم: $allOnDisk vs $withNothingOnDisk", allOnDisk < withNothingOnDisk)
        assertTrue(KnowledgeParts.canStart(allOnDisk, m, total))
        assertFalse("تحت المطلوب لازم يترفض", KnowledgeParts.canStart(allOnDisk - 1, m, total))
        /* جزء ناقص: بيتحسب بس هو. */
        val half = KnowledgeParts.neededBytes(m, total / 2)
        assertTrue("الناقص لازم يتحسب", half > allOnDisk)
        assertTrue(half < withNothingOnDisk)
    }

    @Test
    fun `one bad part rejects the whole set`() {
        val m = PartsManifest.parse(manifest(listOf(1 to 100L, 2 to 200L)))!!
        val sizes = mapOf(1 to 100L, 2 to 200L)
        val shas = mapOf(1 to sha('b'), 2 to sha('b'))
        assertTrue(KnowledgeParts.verified(m, sizes, shas))
        assertFalse("بصمة جزء بايظة", KnowledgeParts.verified(m, sizes, mapOf(1 to sha('b'), 2 to sha('c'))))
        assertFalse("حجم جزء بايظ", KnowledgeParts.verified(m, mapOf(1 to 100L, 2 to 199L), shas))
        assertFalse("جزء ناقص", KnowledgeParts.verified(m, mapOf(1 to 100L), shas))
    }

    @Test
    fun `sha comparison ignores case and spacing but not length`() {
        assertTrue(KnowledgeParts.shaMatches(sha('A'), sha('a')))
        assertTrue(KnowledgeParts.shaMatches("  " + sha('a') + " ", sha('a')))
        assertFalse(KnowledgeParts.shaMatches("abc", "abc"))
        assertFalse(KnowledgeParts.shaMatches(sha('a'), ""))
    }

    @Test
    fun `the status line says the part count, the megabytes and why it stopped`() {
        val m = PartsManifest.parse(manifest(listOf(1 to 1_048_576L, 2 to 1_048_576L)))!!
        val running = KnowledgeParts.describe(m, mapOf(1 to 1_048_576L), true, "")
        assertTrue(running.contains("1 من 2"))
        assertTrue(running.contains("بينزّل"))
        val stopped = KnowledgeParts.describe(m, mapOf(1 to 1_048_576L), false, "الشبكة اتغيرت")
        assertTrue(stopped.contains("واقف"))
        assertTrue(stopped.contains("الشبكة اتغيرت"))
        val done = KnowledgeParts.describe(m, mapOf(1 to 1_048_576L, 2 to 1_048_576L), false, "")
        assertTrue(done.contains("نزلت بالكامل"))
    }
}
