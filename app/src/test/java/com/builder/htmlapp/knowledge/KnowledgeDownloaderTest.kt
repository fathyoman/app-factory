package com.builder.htmlapp.knowledge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * تستات حتمية للتنزيل بالقطع: مفيش شبكة، مفيش أندرويد، مفيش حساب درايف.
 * كل حاجة محقونة: الدالة اللي بتحاكي fetch بتكتب بايتات معروفة على القرص.
 */
class KnowledgeDownloaderTest {

    @get:Rule
    val tmp = TemporaryFolder()

    /** بايتات فيها رأس gzip حقيقي (1f 8b): المنزّل بيرفض أي حاجة مش أرشيف قبل ما يحسبها جزء. */
    private fun bytesOf(n: Int, seed: Char): ByteArray =
        byteArrayOf(0x1f, 0x8b.toByte()) + ByteArray(n - 2) { i -> (seed.code + (i % 7)).toByte() }

    /** بتبني ملف فيه نفس محتوى الجزء وترجّع بصمته — عشان المانيفست يبقى حقيقي. */
    private fun shaFor(content: ByteArray): String {
        val f = tmp.newFile("sha-${System.nanoTime()}")
        f.writeBytes(content)
        return KnowledgeDownloader.sha256Of(f)
    }

    private fun manifestOf(parts: List<Pair<Int, ByteArray>>, whole: ByteArray, unpacked: Long = 1000L): PartsManifest {
        val json = StringBuilder()
        json.append("{\"version\":1,\"totalBytes\":")
        json.append(parts.sumOf { it.second.size.toLong() })
        json.append(",\"sha256\":\"").append(shaFor(whole)).append("\"")
        json.append(",\"unpackedBytes\":").append(unpacked)
        json.append(",\"parts\":[")
        parts.forEachIndexed { i, (n, content) ->
            if (i > 0) json.append(',')
            json.append("{\"n\":").append(n).append(",\"bytes\":").append(content.size)
                .append(",\"sha256\":\"").append(shaFor(content))
                .append("\",\"url\":\"https://example.invalid/p").append(n).append(".gz\"}")
        }
        json.append("]}")
        return PartsManifest.parse(json.toString())!!
    }

    @Test
    fun `all parts download in order and land in the target`() {
        val dir = tmp.newFolder("k")
        val p1 = bytesOf(10, 'a'); val p2 = bytesOf(20, 'b'); val p3 = bytesOf(30, 'c')
        val m = manifestOf(listOf(1 to p1, 2 to p2, 3 to p3), p1 + p2 + p3)
        val order = ArrayList<Int>()
        val target = File(dir, "salma.db")
        val d = KnowledgeDownloader(
            dir = dir, freeBytes = { Long.MAX_VALUE }, onWifi = { true }, verifyDb = { null },
            fetchPart = { url, from, f ->
                val n = url.substringAfterLast('p').substringBefore('.').toInt()
                order.add(n)
                val content = when (n) { 1 -> p1; 2 -> p2; else -> p3 }
                f.appendBytes(content.copyOfRange(from.toInt(), content.size)); true
            },
            unpack = { parts, dst -> val all = parts.flatMap { it.readBytes().toList() }.toByteArray(); dst.writeBytes(all); shaFor(all) }
        )
        val r = d.run(m, target)
        assertTrue(r.why, r.ok)
        assertEquals(listOf(1, 2, 3), order)
        assertEquals((p1 + p2 + p3).size, target.length().toInt())
        assertFalse("ملفات الأجزاء لازم تتشال بعد النجاح", File(dir, "part-1.gz").exists())
    }

    /* ٢٥ ديسمبر: الأرشيف الحقيقي استريم gzip واحد مقسوم ٨٨ جزء. ترويسة gzip في الجزء 0 بس،
       وأي فحص بيرفض الجزء 1..87 كان بيمنع التنزيل كله. التست ده بيبني نفس الشكل بالظبط. */
    @Test
    fun `a split gzip archive passes when only the first part carries the header`() {
        val dir = tmp.newFolder("k")
        val plain = ByteArray(4096) { i -> (i % 251).toByte() }
        val gz = java.io.ByteArrayOutputStream().also { bos ->
            java.util.zip.GZIPOutputStream(bos).use { it.write(plain) }
        }.toByteArray()
        assertTrue("الأرشيف لازم يبدأ بترويسة gzip", gz[0] == 0x1f.toByte() && gz[1] == 0x8b.toByte())
        val cut = gz.size / 3
        val p0 = gz.copyOfRange(0, cut)
        val p1 = gz.copyOfRange(cut, cut * 2)
        val p2 = gz.copyOfRange(cut * 2, gz.size)
        assertFalse("الجزء 1 مش المفروض يبدأ بترويسة", p1[0] == 0x1f.toByte() && p1[1] == 0x8b.toByte())
        val m = manifestOf(listOf(0 to p0, 1 to p1, 2 to p2), gz, unpacked = plain.size.toLong())
        val target = File(dir, "salma.db")
        val d = KnowledgeDownloader(
            dir = dir, freeBytes = { Long.MAX_VALUE }, onWifi = { true }, verifyDb = { null },
            fetchPart = { url, from, f ->
                val n = url.substringAfterLast('p').substringBefore('.').toInt()
                val content = when (n) { 0 -> p0; 1 -> p1; else -> p2 }
                f.appendBytes(content.copyOfRange(from.toInt(), content.size)); true
            },
        )
        val r = d.run(m, target)
        assertTrue(r.why, r.ok)
        assertEquals("المفكوك لازم يطابق الأصل", plain.toList(), target.readBytes().toList())
    }

    /* رد صفحة على جزء: محاولة تانية واحدة، ومش بيتحسب نازل. */
    @Test
    fun `a part that answers with an html page is retried once and then succeeds`() {
        val dir = tmp.newFolder("k")
        val p0 = bytesOf(10, 'a')
        val m = manifestOf(listOf(0 to p0), p0)
        val target = File(dir, "salma.db")
        var calls = 0
        val d = KnowledgeDownloader(
            dir = dir, freeBytes = { Long.MAX_VALUE }, onWifi = { true }, verifyDb = { null },
            lastContentType = { "application/octet-stream" },
            fetchPart = { _, _, f ->
                calls += 1
                if (calls == 1) { f.writeText("<!DOCTYPE html><html>confirm</html>"); true }
                else { f.appendBytes(p0); true }
            },
            unpack = { parts, dst -> val all = parts.flatMap { it.readBytes().toList() }.toByteArray(); dst.writeBytes(all); shaFor(all) }
        )
        val r = d.run(m, target)
        assertTrue(r.why, r.ok)
        assertEquals("محاولة واحدة زيادة بس", 2, calls)
    }

    @Test
    fun `a page on a later part fails with the part number and is not counted`() {
        val dir = tmp.newFolder("k")
        val p0 = bytesOf(10, 'a'); val p1 = bytesOf(20, 'b')
        val m = manifestOf(listOf(0 to p0, 1 to p1), p0 + p1)
        val d = KnowledgeDownloader(
            dir = dir, freeBytes = { Long.MAX_VALUE }, onWifi = { true }, verifyDb = { null },
            lastContentType = { "application/octet-stream" },
            fetchPart = { url, from, f ->
                val n = url.substringAfterLast('p').substringBefore('.').toInt()
                if (n == 1) { f.writeText("<html>Sign in</html>"); true }
                else { f.appendBytes(p0.copyOfRange(from.toInt(), p0.size)); true }
            },
            unpack = { parts, dst -> val all = parts.flatMap { it.readBytes().toList() }.toByteArray(); dst.writeBytes(all); shaFor(all) }
        )
        val r = d.run(m, File(dir, "salma.db"))
        assertFalse(r.ok)
        assertTrue("الرسالة لازم تقول الجزء: " + r.why, r.why.contains("الجزء 1"))
        assertTrue("ولازم تقول إنها صفحة: " + r.why, r.why.contains("صفحة"))
        assertFalse("الجزء البايظ مايفضلش على القرص", File(dir, "part-1.gz").exists())
    }

    @Test
    fun `no wifi stops before a part and leaves the library alone`() {
        val dir = tmp.newFolder("k")
        val p1 = bytesOf(10, 'a')
        val m = manifestOf(listOf(1 to p1, 2 to p1), p1 + p1)
        val target = File(dir, "salma.db").apply { writeBytes(bytesOf(5, 'z')) }
        var calls = 0
        val d = KnowledgeDownloader(
            dir = dir, freeBytes = { Long.MAX_VALUE }, onWifi = { calls++ == 0 }, verifyDb = { null },
            /* سبب الوقوف بقى جاي من الجسر (واي فاي / بيانات مقفولة / الباقة خلصت) — بيتقال زي ما هو. */
            netWhy = { "واقف: مستني واي فاي" },
            fetchPart = { _, _, f -> f.writeBytes(p1); true },
            unpack = { parts, dst -> val all = parts.flatMap { it.readBytes().toList() }.toByteArray(); dst.writeBytes(all); shaFor(all) }
        )
        val r = d.run(m, target)
        assertFalse(r.ok)
        assertTrue("السبب لازم يبان زي ما الجسر قاله: ${r.why}", r.why.contains("واي فاي"))
        assertEquals("القاعدة الشغالة ما اتلمستش", 5, target.length().toInt())
    }

    @Test
    fun `a stop with no reason from the bridge still says the network is out`() {
        val dir = tmp.newFolder("k2")
        val p1 = bytesOf(10, 'a')
        val m = manifestOf(listOf(1 to p1), p1)
        val target = File(dir, "salma.db").apply { writeBytes(bytesOf(5, 'z')) }
        val d = KnowledgeDownloader(
            dir = dir, freeBytes = { Long.MAX_VALUE }, onWifi = { false }, verifyDb = { null },
            fetchPart = { _, _, f -> f.writeBytes(p1); true },
            unpack = { parts, dst -> val all = parts.flatMap { it.readBytes().toList() }.toByteArray(); dst.writeBytes(all); shaFor(all) }
        )
        val r = d.run(m, target)
        assertFalse(r.ok)
        assertTrue("لازم يقول إن الشبكة مش متاحة: ${r.why}", r.why.contains("الشبكة"))
        assertEquals("القاعدة الشغالة ما اتلمستش", 5, target.length().toInt())
    }

    @Test
    fun `a resumed part continues from what is already on disk`() {
        val dir = tmp.newFolder("k")
        val p1 = bytesOf(100, 'a')
        val m = manifestOf(listOf(1 to p1), p1)
        File(dir, "part-1.gz").writeBytes(p1.copyOfRange(0, 40))
        var fromSeen = -1L
        val d = KnowledgeDownloader(
            dir = dir, freeBytes = { Long.MAX_VALUE }, onWifi = { true }, verifyDb = { null },
            fetchPart = { _, from, f -> fromSeen = from; f.appendBytes(p1.copyOfRange(from.toInt(), p1.size)); true },
            unpack = { parts, dst -> val all = parts.flatMap { it.readBytes().toList() }.toByteArray(); dst.writeBytes(all); shaFor(all) }
        )
        val r = d.run(m, File(dir, "salma.db"))
        assertTrue(r.why, r.ok)
        assertEquals(40L, fromSeen)
    }

    @Test
    fun `a bad part hash rejects everything and deletes that part`() {
        val dir = tmp.newFolder("k")
        val p1 = bytesOf(10, 'a')
        val m = manifestOf(listOf(1 to p1, 2 to p1), p1 + p1)
        val target = File(dir, "salma.db")
        val d = KnowledgeDownloader(
            dir = dir, freeBytes = { Long.MAX_VALUE }, onWifi = { true }, verifyDb = { null },
            fetchPart = { _, _, f ->
                val bad = byteArrayOf(0x1f, 0x8b.toByte()) + ByteArray(p1.size - 2) { 0 }
                f.writeBytes(if (f.name.contains("1")) p1 else bad); true
            },
            unpack = { parts, dst -> val all = parts.flatMap { it.readBytes().toList() }.toByteArray(); dst.writeBytes(all); shaFor(all) }
        )
        val r = d.run(m, target)
        assertFalse(r.ok)
        assertTrue(r.why.contains("البصمة"))
        assertFalse("الجزء البايظ لازم يتشال", File(dir, "part-2.gz").exists())
        assertFalse("مفيش تركيب", target.exists())
    }

    @Test
    fun `not enough space is refused before the first byte`() {
        val dir = tmp.newFolder("k")
        val p1 = bytesOf(1000, 'a')
        val m = manifestOf(listOf(1 to p1), p1, unpacked = 5000L)
        var fetched = false
        val d = KnowledgeDownloader(
            dir = dir, freeBytes = { 100L }, onWifi = { true }, verifyDb = { null },
            fetchPart = { _, _, f -> fetched = true; f.writeBytes(p1); true },
            unpack = { parts, dst -> val all = parts.flatMap { it.readBytes().toList() }.toByteArray(); dst.writeBytes(all); shaFor(all) }
        )
        val r = d.run(m, File(dir, "salma.db"))
        assertFalse(r.ok)
        assertTrue(r.why.contains("مساحة"))
        assertFalse("مفيش تنزيل قبل فحص المساحة", fetched)
    }

    @Test
    fun `a whole file hash mismatch means no install`() {
        val dir = tmp.newFolder("k")
        val p1 = bytesOf(10, 'a')
        val m = manifestOf(listOf(1 to p1), p1)
        // المانيفست بيعلن بصمة الملف الكامل؛ لو الأجزاء اتجمعت لحاجة تانية → رفض
        val lying = PartsManifest(m.version, m.totalBytes, shaFor(bytesOf(99, 'q')), m.unpackedBytes, m.parts)
        val target = File(dir, "salma.db")
        val d = KnowledgeDownloader(
            dir = dir, freeBytes = { Long.MAX_VALUE }, onWifi = { true }, verifyDb = { null },
            fetchPart = { _, _, f -> f.writeBytes(p1); true },
            unpack = { parts, dst -> val all = parts.flatMap { it.readBytes().toList() }.toByteArray(); dst.writeBytes(all); shaFor(all) }
        )
        val r = d.run(lying, target)
        assertFalse(r.ok)
        /* الكود الثابت، مش نص الرسالة: الصياغة بتتغير والسلوك لأ. */
        assertEquals("archive_sha", r.code)
        assertFalse(target.exists())
    }

    @Test
    fun `a failed unpack means no install`() {
        val dir = tmp.newFolder("k")
        val p1 = bytesOf(10, 'a')
        val m = manifestOf(listOf(1 to p1), p1)
        val target = File(dir, "salma.db")
        val d = KnowledgeDownloader(
            dir = dir, freeBytes = { Long.MAX_VALUE }, onWifi = { true }, verifyDb = { null },
            fetchPart = { _, _, f -> f.writeBytes(p1); true },
            unpack = { _, _ -> null }
        )
        val r = d.run(m, target)
        assertFalse(r.ok)
        assertEquals("unpack", r.code)
        assertFalse(target.exists())
    }

    /* بوابة الجودة (٢٥ ديسمبر): كان `target.delete()` قبل النقلة — لو النقلة فشلت، القاعدة
       الشغالة بتضيع. التبديل بقى: القديمة تتحرك لاسم احتياطي، والجديدة تاخد مكانها، والفشل يرجّع. */
    private fun smallGz(): ByteArray = byteArrayOf(0x1f, 0x8b.toByte()) + ByteArray(30) { 9 }

    @Test
    fun `a failed swap keeps the old database exactly as it was`() {
        val dir = tmp.newFolder("k")
        val p1 = smallGz()
        val m = manifestOf(listOf(1 to p1), p1)
        val target = File(dir, "salma.db")
        target.writeBytes("OLD".toByteArray())
        val d = KnowledgeDownloader(
            dir = dir, freeBytes = { Long.MAX_VALUE }, onWifi = { true }, verifyDb = { null },
            fetchPart = { _, _, f -> f.writeBytes(p1); true },
            unpack = { parts, dst -> val all = parts.flatMap { it.readBytes().toList() }.toByteArray(); dst.writeBytes(all); shaFor(all) },
            rename = { a, b -> if (a.name == "knowledge-new.db") false else a.renameTo(b) }
        )
        val r = d.run(m, target)
        assertFalse(r.ok)
        assertTrue(r.why, r.why.contains("التبديل فشل"))
        assertEquals("OLD", String(target.readBytes()))
        assertFalse("مفيش نسخة احتياطية سايبة", File(dir, "knowledge-old.db").exists())
    }

    @Test
    fun `a good swap replaces the database and leaves no backup behind`() {
        val dir = tmp.newFolder("k")
        val p1 = smallGz()
        val m = manifestOf(listOf(1 to p1), p1)
        val target = File(dir, "salma.db")
        target.writeBytes("OLD".toByteArray())
        val d = KnowledgeDownloader(
            dir = dir, freeBytes = { Long.MAX_VALUE }, onWifi = { true }, verifyDb = { null },
            fetchPart = { _, _, f -> f.writeBytes(p1); true },
            /* البصمة اللي بترجّعها هي بصمة الأرشيف اللي في المانيفست — اللي بتتغير هو المفكوك. */
            unpack = { _, dst -> dst.writeBytes("NEW".toByteArray()); shaFor(p1) }
        )
        val r = d.run(m, target)
        assertTrue(r.why, r.ok)
        assertEquals("NEW", String(target.readBytes()))
        assertFalse(File(dir, "knowledge-old.db").exists())
    }

    /* مانيفست سليم بالبصمة وفاكّ لملف مش قاعدة: لازم يترفض قبل الاستبدال (بوابة الجودة، ٢٥ ديسمبر). */
    @Test
    fun `an archive that unpacks to something that is not a database is refused`() {
        val dir = tmp.newFolder("k")
        val p1 = smallGz()
        val m = manifestOf(listOf(1 to p1), p1)
        val target = File(dir, "salma.db")
        target.writeBytes("OLD".toByteArray())
        val d = KnowledgeDownloader(
            dir = dir, freeBytes = { Long.MAX_VALUE }, onWifi = { true }, verifyDb = { "الملف المفكوك مش قاعدة SQLite" },
            fetchPart = { _, _, f -> f.writeBytes(p1); true },
            unpack = { _, dst -> dst.writeBytes("NOT A DB".toByteArray()); shaFor(p1) }
        )
        val r = d.run(m, target)
        assertFalse(r.ok)
        assertTrue(r.why, r.why.contains("مش قاعدة SQLite"))
        assertEquals("OLD", String(target.readBytes()))
    }

    @Test
    fun `stale parts from an older manifest are removed after a good run`() {
        val dir = tmp.newFolder("k")
        val p1 = smallGz()
        val m = manifestOf(listOf(1 to p1), p1)
        File(dir, "part-9.gz").writeBytes(p1)
        File(dir, "part-1.gz").writeBytes(p1)
        val d = KnowledgeDownloader(
            dir = dir, freeBytes = { Long.MAX_VALUE }, onWifi = { true }, verifyDb = { null },
            fetchPart = { _, _, f -> if (f.length() == 0L) f.writeBytes(p1); true },
            /* البصمة اللي بترجّعها هي بصمة الأرشيف اللي في المانيفست — اللي بتتغير هو المفكوك. */
            unpack = { _, dst -> dst.writeBytes("NEW".toByteArray()); shaFor(p1) }
        )
        val r = d.run(m, File(dir, "salma.db"))
        assertTrue(r.why, r.ok)
        assertFalse("الجزء الزيادة لازم يتشال", File(dir, "part-9.gz").exists())
        assertFalse("أجزاء المانيفست الحالي بتتشال بعد التركيب", File(dir, "part-1.gz").exists())
    }

    /* خيار بيانات الموبايل (٢٥ ديسمبر): واقف افتراضيًا، بيكمّل لو مفتوح، وبيوقف لو الشبكة اتغيرت. */
    @Test
    fun `cellular data is refused when the option is off, before any byte`() {
        val dir = tmp.newFolder("k")
        val p1 = smallGz()
        val m = manifestOf(listOf(1 to p1), p1)
        var fetched = false
        val d = KnowledgeDownloader(
            dir = dir, freeBytes = { Long.MAX_VALUE }, onWifi = { false }, verifyDb = { null },
            netWhy = { "واقف: مستني واي فاي — تقدر تكمّل على بيانات الموبايل من الزرار" },
            fetchPart = { _, _, f -> fetched = true; f.writeBytes(p1); true },
            /* البصمة اللي بترجّعها هي بصمة الأرشيف اللي في المانيفست — اللي بتتغير هو المفكوك. */
            unpack = { _, dst -> dst.writeBytes("NEW".toByteArray()); shaFor(p1) }
        )
        val r = d.run(m, File(dir, "salma.db"))
        assertFalse(r.ok)
        assertTrue(r.why, r.why.contains("مستني واي فاي"))
        assertFalse("مفيش تنزيل على البيانات", fetched)
    }

    @Test
    fun `the same download runs when the person allowed mobile data`() {
        val dir = tmp.newFolder("k")
        val p1 = smallGz()
        val m = manifestOf(listOf(1 to p1), p1)
        val d = KnowledgeDownloader(
            dir = dir, freeBytes = { Long.MAX_VALUE }, onWifi = { true }, verifyDb = { null },
            netWhy = { "" },
            fetchPart = { _, _, f -> f.writeBytes(p1); true },
            /* البصمة اللي بترجّعها هي بصمة الأرشيف اللي في المانيفست — اللي بتتغير هو المفكوك. */
            unpack = { _, dst -> dst.writeBytes("NEW".toByteArray()); shaFor(p1) }
        )
        val r = d.run(m, File(dir, "salma.db"))
        assertTrue(r.why, r.ok)
    }

    @Test
    fun `losing the allowed network mid download stops and keeps what is done`() {
        val dir = tmp.newFolder("k")
        val p1 = smallGz()
        val p2 = smallGz()
        val m = manifestOf(listOf(1 to p1, 2 to p2), p1 + p2)
        var calls = 0
        val d = KnowledgeDownloader(
            dir = dir, freeBytes = { Long.MAX_VALUE },
            onWifi = { calls == 0 }, verifyDb = { null },
            netWhy = { "واقف: مستني واي فاي — تقدر تكمّل على بيانات الموبايل من الزرار" },
            fetchPart = { _, _, f -> calls++; f.writeBytes(if (calls == 1) p1 else p2); true },
            /* البصمة اللي بترجّعها هي بصمة الأرشيف اللي في المانيفست — اللي بتتغير هو المفكوك. */
            unpack = { _, dst -> dst.writeBytes("NEW".toByteArray()); shaFor(p1) }
        )
        val r = d.run(m, File(dir, "salma.db"))
        assertFalse(r.ok)
        assertTrue(r.why, r.why.contains("مستني واي فاي"))
        assertTrue("الجزء اللي خلص بيفضل للاستكمال", File(dir, "part-1.gz").exists())
        assertFalse("مفيش تركيب نصّي", File(dir, "salma.db").exists())
    }
}
