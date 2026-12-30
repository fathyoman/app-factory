package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream

/**
 * حزمة «نوفا تدير موديلاتها»: المنطق كله هنا بيتست من غير تليفون ومن غير نت.
 *
 * اللي بيتثبت: الجمل الأربعة بتوصل للفعل الصح وباقي الأوامر ما بتتأثرش، القرار بيختار الأقوى اللي
 * الرام الفاضية تكفيه، الرام بتتحسب من راس الملف (والمقصوص بيرجع null مش تخمين)، والرد بيقول الحقيقة
 * بدل وعد.
 */
class ModelSelfTest {

    // ------------------------------------------------------------ بناء راس GGUF للاختبار

    private fun u32(v: Long): ByteArray = byteArrayOf(
        (v and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte(),
        ((v shr 16) and 0xFF).toByte(), ((v shr 24) and 0xFF).toByte()
    )

    private fun u64(v: Long): ByteArray = u32(v and 0xFFFFFFFFL) + u32(v ushr 32)

    private fun str(s: String): ByteArray = u64(s.length.toLong()) + s.toByteArray(Charsets.UTF_8)

    /** راس GGUF حقيقي بالحقول اللي المحرك بيقراها. */
    private fun header(
        arch: String = "qwen3",
        blocks: Long = 28,
        heads: Long = 16,
        headsKv: Long = 8,
        emb: Long = 1024,
        keyLen: Long = 128,
        valLen: Long = 128,
        ctx: Long = 32768
    ): ByteArray {
        val keys = listOf(
            Triple("general.architecture", 8L, 0L),
            Triple("$arch.block_count", 4L, blocks),
            Triple("$arch.attention.head_count", 4L, heads),
            Triple("$arch.attention.head_count_kv", 4L, headsKv),
            Triple("$arch.embedding_length", 4L, emb),
            Triple("$arch.attention.key_length", 4L, keyLen),
            Triple("$arch.attention.value_length", 4L, valLen),
            Triple("$arch.context_length", 4L, ctx)
        )
        var out = "GGUF".toByteArray(Charsets.US_ASCII) + u32(3) + u64(0) + u64(keys.size.toLong())
        for ((k, type, num) in keys) {
            out += str(k) + u32(type)
            out += if (type == 8L) str(arch) else u32(num)
        }
        return out
    }

    private fun meta(fileBytes: Long = 1_107_409_472L) = GgufRam.Meta(
        arch = "qwen3", blocks = 28, heads = 16, headsKv = 8, embedding = 1024,
        keyLength = 128, valueLength = 128, contextTrain = 32768, fileBytes = fileBytes
    )

    private fun cand(pin: GgufPin, need: Long, installed: Boolean = false) =
        ModelSelf.Candidate(pin, need, installed)

    // ------------------------------------------------------------ ١) الجمل

    @Test fun tuneInEgyptian() = assertEquals(ModelSelf.CMD_TUNE, ModelSelf.command("ظبطي الموديل"))

    @Test fun tuneWithShadda() = assertEquals(ModelSelf.CMD_TUNE, ModelSelf.command("ظبّطي الموديل"))

    @Test fun tuneWithAlef() = assertEquals(ModelSelf.CMD_TUNE, ModelSelf.command("أظبط الموديل"))

    @Test fun bestQuestion() = assertEquals(ModelSelf.CMD_BEST, ModelSelf.command("إيه أحسن موديل عندي"))

    @Test fun bestShort() = assertEquals(ModelSelf.CMD_BEST, ModelSelf.command("أحسن موديل"))

    @Test fun downloadBest() = assertEquals(ModelSelf.CMD_DOWNLOAD, ModelSelf.command("نزّلي أحسن موديل"))

    @Test fun downloadBestPhrased() =
        assertEquals(ModelSelf.CMD_DOWNLOAD, ModelSelf.command("عايزك تنزلي أحسن موديل"))

    @Test fun statusCommand() = assertEquals(ModelSelf.CMD_STATUS, ModelSelf.command("حالة الموديل"))

    @Test fun readyQuestion() = assertEquals(ModelSelf.CMD_STATUS, ModelSelf.command("الموديل جاهز؟"))

    @Test fun whatsappDownloadIsNotOurs() = assertNull(ModelSelf.command("نزّل واتساب"))

    @Test fun alarmIsNotOurs() = assertNull(ModelSelf.command("ظبط المنبه"))

    @Test fun appDownloadIsNotOurs() = assertNull(ModelSelf.command("نزّل تطبيق من بلاي ستور"))

    @Test fun voiceCommandIsNotOurs() = assertNull(ModelSelf.command("شغّلي السماع"))

    @Test fun plainDownloadOfModel() = assertEquals(ModelSelf.CMD_DOWNLOAD, ModelSelf.command("نزلي موديل"))

    @Test fun englishModelWord() = assertEquals(ModelSelf.CMD_STATUS, ModelSelf.command("model status"))

    // ------------------------------------------------------------ ٢) توحيد الحروف

    @Test fun normDropsDiacritics() = assertEquals("ظبطي الموديل", ModelSelf.norm("ظبّطي الموديل"))

    @Test fun normUnifiesAlef() = assertEquals("احسن", ModelSelf.norm("أحسن"))

    @Test fun normUnifiesTaMarbuta() = assertEquals("حاله", ModelSelf.norm("حالة"))

    // ------------------------------------------------------------ ٣) القرار

    private val power = BrainPins.POWER
    private val medium = BrainPins.MEDIUM
    private val small = BrainPins.SMALL

    @Test fun strongestThatFitsWins() {
        val p = ModelSelf.decide(
            listOf(cand(power, 3_100_000_000L), cand(medium, 1_900_000_000L), cand(small, 1_000_000_000L)),
            4_000_000_000L, 8_000_000_000L
        )
        assertEquals(ModelSelf.V_FITS, p.verdict)
        assertEquals(power, p.pin)
    }

    @Test fun mediumWhenStrongDoesNotFit() {
        val p = ModelSelf.decide(
            listOf(cand(power, 3_100_000_000L), cand(medium, 1_900_000_000L), cand(small, 1_000_000_000L)),
            2_000_000_000L, 8_000_000_000L
        )
        assertEquals(ModelSelf.V_FITS, p.verdict)
        assertEquals(medium, p.pin)
    }

    @Test fun shortWhenNothingFitsButPhoneCould() {
        val p = ModelSelf.decide(
            listOf(cand(power, 3_100_000_000L), cand(medium, 1_900_000_000L), cand(small, 1_000_000_000L)),
            500_000_000L, 8_000_000_000L
        )
        assertEquals(ModelSelf.V_SHORT, p.verdict)
        assertEquals(small, p.pin)
    }

    @Test fun neverWhenSmallestExceedsWholeRam() {
        val p = ModelSelf.decide(
            listOf(cand(power, 3_100_000_000L), cand(medium, 1_900_000_000L), cand(small, 1_000_000_000L)),
            300_000_000L, 900_000_000L
        )
        assertEquals(ModelSelf.V_NEVER, p.verdict)
        assertEquals(small, p.pin)
    }

    @Test fun boundaryFreeEqualsNeedFits() {
        val p = ModelSelf.decide(listOf(cand(medium, 1_900_000_000L)), 1_900_000_000L, 8_000_000_000L)
        assertEquals(ModelSelf.V_FITS, p.verdict)
    }

    @Test fun installedFlagIsCarried() {
        val p = ModelSelf.decide(listOf(cand(medium, 1_900_000_000L, installed = true)), 2_000_000_000L, 8_000_000_000L)
        assertTrue(p.installed)
    }

    @Test fun planCarriesSmallestForTheNeverLine() {
        val p = ModelSelf.decide(listOf(cand(power, 3_100_000_000L), cand(small, 1_000_000_000L)), 100L, 500L)
        assertEquals(small, p.smallest)
        assertEquals(1_000_000_000L, p.smallestNeed)
    }

    // ------------------------------------------------------------ ٤) الحاجة من الراس

    @Test fun needComesFromHeaderNotFromTable() {
        val m = meta()
        val fromFile = ModelSelf.needFromMeta(medium, m)
        val est = GgufRam.estimate(m)!!
        val kv = GgufRam.kvBytes(m, BrainPins.engineContext(medium))
        assertEquals(est.weightsBytes + kv + GgufRam.COMPUTE_BUFFER, fromFile)
        assertTrue("الرقم لازم يختلف عن رقم الجدول", fromFile != medium.needFreeRamBytes)
    }

    @Test fun mmapBudgetDoesNotMistakeTheWholeFileForResidentRam() {
        /* Qwen3.5 4B Q4 is ~2.74GB on disk. With mmap, the hard gate is KV + compute + reserve,
           not the complete file size plus overhead. A phone reporting 2GB free can therefore try
           it safely enough to let the OS page weights, while resident-only engines still refuse. */
        val qwen35 = meta(fileBytes = 2_740_937_888L)
        val resident = GgufRam.estimate(qwen35)!!.totalBytes + LocalBrainManager.RAM_HEADROOM_BYTES
        val mapped = GgufRam.mmapRequirement(qwen35, GgufRam.RUN_CONTEXT)!!
        assertTrue("resident estimate should exceed 2GB", resident > 2_000_000_000L)
        assertTrue("mmap working set should fit under 2GB", mapped < 2_000_000_000L)
        assertTrue("mmap budget must exclude file-backed weights", mapped < resident)
        assertEquals(mapped, BrainPins.needBytes(BrainPins.POWER, qwen35.let {
            // needBytes reads a file, so exercise the same pure policy through the helper above.
            null
        }))
    }

    @Test fun lightTierUsesTheLongerContextTheEngineOpens() {
        val m = meta()
        val light = ModelSelf.needFromMeta(small, m)
        val mediumNeed = ModelSelf.needFromMeta(medium, m)
        assertTrue("سياق الخفيف أطول، فالكاش بتاعه أغلى", light > mediumNeed)
    }

    @Test fun trainContextCapsTheCount() {
        val short = meta().copy(contextTrain = 512)
        val kv = GgufRam.kvBytes(short, 512)
        val est = GgufRam.estimate(short)!!
        assertEquals(est.weightsBytes + kv + GgufRam.COMPUTE_BUFFER, ModelSelf.needFromMeta(medium, short))
    }

    @Test fun missingHeaderFallsBackToTableNumber() {
        assertEquals(medium.needFreeRamBytes, ModelSelf.needFor(medium, null) { null })
    }

    @Test fun remoteHeaderIsUsedWhenFileIsAbsent() {
        val m = meta()
        val need = ModelSelf.needFor(medium, null) { m }
        assertEquals(ModelSelf.needFromMeta(medium, m), need)
    }

    // ------------------------------------------------------------ ٥) قراية الراس من الشبكة

    @Test fun headerParsesFromStream() {
        val m = ModelSelf.headerMeta({ ByteArrayInputStream(header()) }, 1_107_409_472L)
        assertEquals(28, m?.blocks)
        assertEquals(1024, m?.embedding)
    }

    @Test fun headerReadStopsWhenFieldsArrive() {
        val big = header() + ByteArray(2 * 1024 * 1024)
        var counted = 0L
        val counting = object : InputStream() {
            val base = ByteArrayInputStream(big)
            override fun read(): Int { val b = base.read(); if (b >= 0) counted++; return b }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                val n = base.read(b, off, len); if (n > 0) counted += n; return n
            }
        }
        val m = ModelSelf.headerMeta({ counting }, 2_500_000_000L)
        assertEquals(28, m?.blocks)
        assertTrue("قرا $counted بايت — كان لازم يقف عند الراس", counted < ModelSelf.HEADER_BYTES)
    }

    @Test fun truncatedHeaderIsNull() {
        val full = header()
        val half = full.copyOfRange(0, full.size / 2)
        assertNull(ModelSelf.headerMeta({ ByteArrayInputStream(half) }, 1_107_409_472L))
    }

    @Test fun badMagicIsNull() {
        val bad = "XXXX".toByteArray() + header().copyOfRange(4, header().size)
        assertNull(ModelSelf.headerMeta({ ByteArrayInputStream(bad) }, 1_107_409_472L))
    }

    @Test fun emptyStreamIsNull() {
        assertNull(ModelSelf.headerMeta({ ByteArrayInputStream(ByteArray(0)) }, 1_107_409_472L))
    }

    @Test fun brokenConnectionIsNull() {
        assertNull(ModelSelf.headerMeta({ throw java.io.IOException("no net") }, 1_107_409_472L))
    }

    @Test fun headerKeepsTheTotalSizeItWasTold() {
        val m = ModelSelf.headerMeta({ ByteArrayInputStream(header()) }, 2_497_281_120L)
        assertEquals(2_497_281_120L, m?.fileBytes)
    }

    @Test fun boundedStreamNeverReadsPastTheLimit() {
        val src = ByteArrayInputStream(ByteArray(4096) { 7 })
        val b = ModelSelf.Bounded(src, 1000)
        val buf = ByteArray(4096)
        var total = 0
        while (true) { val n = b.read(buf, 0, buf.size); if (n < 0) break; total += n }
        assertEquals(1000, total)
        assertEquals(1000L, b.read)
    }

    // ------------------------------------------------------------ ٦) الرد

    @Test fun fitsNotInstalledSaysHowToGetIt() {
        val plan = ModelSelf.Plan(ModelSelf.V_FITS, medium, 1_910_000_000L, false, medium, 1_910_000_000L)
        val s = ModelSelf.sentence(plan, 2_000_000_000L, 8_000_000_000L)
        assertTrue(s, s.contains("Qwen3-1.7B"))
        assertTrue(s, s.contains("1.91 جيجا"))
        assertTrue(s, s.contains("ظبطي الموديل"))
    }

    @Test fun fitsInstalledDoesNotAskToDownload() {
        val plan = ModelSelf.Plan(ModelSelf.V_FITS, medium, 1_910_000_000L, true, medium, 1_910_000_000L)
        val s = ModelSelf.sentence(plan, 2_000_000_000L, 8_000_000_000L)
        assertTrue(s, s.contains("منزّل"))
        assertFalse(s, s.contains("لسه مش منزّل"))
    }

    @Test fun shortSaysFreeSomeRam() {
        val plan = ModelSelf.Plan(ModelSelf.V_SHORT, small, 1_000_000_000L, false, small, 1_000_000_000L)
        assertTrue(ModelSelf.sentence(plan, 400_000_000L, 8_000_000_000L).contains("اقفل"))
    }

    @Test fun neverNamesTheSmallest() {
        val plan = ModelSelf.Plan(ModelSelf.V_NEVER, small, 1_000_000_000L, false, small, 1_000_000_000L)
        val s = ModelSelf.sentence(plan, 200_000_000L, 900_000_000L)
        assertTrue(s, s.contains("مفيش موديل ينفع"))
        assertTrue(s, s.contains("Qwen3-0.6B"))
    }

    @Test fun sizeLabelIsDecimalAndArabic() {
        assertEquals("1.11 جيجا", BrainPins.sizeLabel(1_107_409_472L))
        assertEquals("397 ميجا", BrainPins.sizeLabel(396_705_472L))
    }

    @Test fun statusNamesRunningInstalledAndFree() {
        val plan = ModelSelf.Plan(ModelSelf.V_FITS, medium, 1_900_000_000L, true, medium, 1_900_000_000L)
        val s = ModelSelf.statusLine(plan, medium, listOf(medium, small), 2_000_000_000L)
        assertTrue(s, s.contains("Qwen3-1.7B"))
        assertTrue(s, s.contains("Qwen3-0.6B"))
        assertTrue(s, s.contains("2.00 جيجا"))
    }

    @Test fun statusWithNothingInstalled() {
        val plan = ModelSelf.Plan(ModelSelf.V_SHORT, small, 1_000_000_000L, false, small, 1_000_000_000L)
        val s = ModelSelf.statusLine(plan, null, emptyList(), 500_000_000L)
        assertTrue(s, s.contains("مفيش حاجة منزّلة"))
        assertTrue(s, s.contains("محتاج تحميل"))
    }

    // ------------------------------------------------------------ ٧) التحميل: Ok وAlreadyLoaded

    @Test fun loadOkSaysReady() {
        val s = ModelSelf.loadLine(medium, "ok")
        assertTrue(s, s.contains("جاهز"))
        assertTrue(s, s.contains("Qwen3-1.7B"))
    }

    @Test fun alreadyLoadedIsSuccessNotFailure() {
        val s = ModelSelf.loadLine(medium, "already")
        assertTrue("شغال أصلًا مش فشل: $s", s.contains("شغال أصلًا"))
        assertFalse("مايقولش فشل: $s", s.contains("فشل"))
    }

    @Test fun failedLoadSaysSo() {
        assertTrue(ModelSelf.loadLine(medium, "failed").contains("فشل"))
    }

    // ------------------------------------------------------------ ٨) كاش الرؤوس والميزانية

    @Test fun headerCacheReturnsWhatWasStored() {
        ModelSelf.clearHeaderCache()
        val url = "https://huggingface.co/x/resolve/abc/m.gguf"
        val now = 1_000_000L
        ModelSelf.headerRemember(url, meta(), now)
        assertEquals(28, ModelSelf.headerCached(url, now + 1000L)?.blocks)
    }

    @Test fun headerCacheExpires() {
        ModelSelf.clearHeaderCache()
        val url = "https://huggingface.co/x/resolve/abc/expire.gguf"
        ModelSelf.headerRemember(url, meta(), 1_000_000L)
        assertNull(ModelSelf.headerCached(url, 1_000_000L + ModelSelf.HEADER_TTL_MS + 1))
    }

    @Test fun aCachedMissIsNotRetriedOnEveryCommand() {
        ModelSelf.clearHeaderCache()
        val url = "https://huggingface.co/x/resolve/abc/miss.gguf"
        ModelSelf.headerRemember(url, null, 5_000_000L)
        assertTrue(ModelSelf.headerCachedMiss(url, 5_000_000L + 1000L))
        assertFalse("بعد مدة الفشل بيعيد المحاولة", ModelSelf.headerCachedMiss(url, 5_000_000L + ModelSelf.HEADER_MISS_TTL_MS + 1))
    }

    @Test fun budgetIsShorterThanTheOldThreeReads() {
        assertTrue(ModelSelf.BUDGET_MS <= 8000L)
        assertTrue(ModelSelf.WAIT_MS <= ModelSelf.BUDGET_MS)
    }

    @Test fun aTierThatDoesNotAnswerInTimeIsUnknownNotBlocking() {
        /* المصدر بينام ٥ ثواني، والميزانية ٢٠٠ مللي: لازم يرجع «مش معروف» بسرعة مش يستنى. */
        val started = System.currentTimeMillis()
        val m = ModelSelf.headerWithin("https://huggingface.co/never/answers.gguf", 1000L, 200L) { _ ->
            Thread.sleep(5000)
            ByteArrayInputStream(header())
        }
        val took = System.currentTimeMillis() - started
        assertNull("مفيش رد = مش معروف", m)
        assertTrue("مايعلّقش أكتر من الميزانية: $took", took < 2000L)
    }

    // ------------------------------------------------------------ ٩) الرقم التقديري

    @Test fun unmeasuredNumberIsCalledAnEstimate() {
        val plan = ModelSelf.Plan(ModelSelf.V_FITS, medium, 1_900_000_000L, false, medium, 1_900_000_000L, measured = false)
        val s = ModelSelf.sentence(plan, 2_000_000_000L, 8_000_000_000L)
        assertTrue(s, s.contains("تقديري"))
    }

    @Test fun measuredNumberIsNotCalledAnEstimate() {
        val plan = ModelSelf.Plan(ModelSelf.V_FITS, medium, 1_900_000_000L, false, medium, 1_900_000_000L, measured = true)
        assertFalse(ModelSelf.sentence(plan, 2_000_000_000L, 8_000_000_000L).contains("تقديري"))
    }

    @Test fun decideCarriesWhetherTheNumberWasMeasured() {
        val p = ModelSelf.decide(listOf(cand(medium, 1_900_000_000L).copy(measured = false)), 2_000_000_000L, 8_000_000_000L)
        assertFalse(p.measured)
    }

    @Test fun deviceLineSpeaksAboutThePhone() {
        val ph = ModelSelf.Phone(2_000_000_000L, 8_000_000_000L, 10_000_000_000L, 8, true, 34, 300_000_000L)
        val line = ModelSelf.deviceLine(ph)
        assertTrue(line, line.contains("8 أنوية"))
        assertTrue(line, line.contains("٦٤-بت"))
        assertTrue(line, line.contains("API 34"))
        assertTrue(line, line.contains("نوفا"))
    }
}
