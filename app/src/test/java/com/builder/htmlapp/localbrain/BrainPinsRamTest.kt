package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile

/**
 * الرام اللي التير بيحتاجها بتتقرا من رأس الملف اللي على الجهاز، مش من رقم مكتوب في الجدول.
 *
 * اللي بيتقاس: الأرقام الأربعة (خفيف/متوسط/عربي/قوي) محسوبة من رأس حقيقي بحجم الملف المثبّت، والسياق
 * اللي المحرك بيفتحه فعلًا لكل تير، والرجوع لرقم الجدول لما الملف مش موجود.
 * اللي مابيتقاسش: إن التليفون بيفتح الموديل فعلًا بالرام دي — ده قياس على الجهاز.
 */
class BrainPinsRamTest {

    private fun putU32(o: ByteArrayOutputStream, v: Long) { for (i in 0 until 4) o.write(((v shr (8 * i)) and 0xff).toInt()) }
    private fun putU64(o: ByteArrayOutputStream, v: Long) { for (i in 0 until 8) o.write(((v shr (8 * i)) and 0xff).toInt()) }
    private fun putStr(o: ByteArrayOutputStream, s: String) {
        val b = s.toByteArray(Charsets.UTF_8); putU64(o, b.size.toLong()); o.write(b)
    }

    /** رأس GGUF v3 بالشكل اللي Qwen3 بيعلن بيه طبقاته ورؤوسه. */
    private fun header(blocks: Long, heads: Long, headsKv: Long, emb: Long, ctx: Long = 40960): ByteArray {
        val o = ByteArrayOutputStream()
        o.write("GGUF".toByteArray(Charsets.US_ASCII))
        putU32(o, 3); putU64(o, 0)
        putU64(o, 6)
        putStr(o, "general.architecture"); putU32(o, 8); putStr(o, "qwen3")
        putStr(o, "qwen3.block_count"); putU32(o, 4); putU32(o, blocks)
        putStr(o, "qwen3.attention.head_count"); putU32(o, 4); putU32(o, heads)
        putStr(o, "qwen3.attention.head_count_kv"); putU32(o, 4); putU32(o, headsKv)
        putStr(o, "qwen3.embedding_length"); putU32(o, 4); putU32(o, emb)
        putStr(o, "qwen3.context_length"); putU32(o, 4); putU32(o, ctx)
        return o.toByteArray()
    }

    /**
     * ملف بالحجم المثبّت بالظبط ورأسه في أوله. الحجم بيتعمل sparse، فالتست مش بيكتب ٢.٥ جيجا
     * على القرص — الطول هو اللي بيتقرا.
     */
    private fun modelFile(pin: GgufPin, blocks: Long, heads: Long, headsKv: Long, emb: Long): File {
        val f = File.createTempFile("tier-" + pin.tier.replace(".", "_"), ".gguf")
        f.deleteOnExit()
        f.outputStream().use { it.write(header(blocks, heads, headsKv, emb)) }
        RandomAccessFile(f, "rw").use { it.setLength(pin.bytes) }
        return f
    }

    private fun mb(bytes: Long): Long = bytes / (1024 * 1024)

    private fun small() = modelFile(BrainPins.SMALL, 28, 16, 8, 2048)
    private fun medium() = modelFile(BrainPins.MEDIUM, 28, 16, 8, 2048)
    private fun power() = modelFile(BrainPins.POWER, 36, 32, 8, 4096)

    @Test
    fun `the light tier is priced at the long context the engine opens for it`() {
        /* ٤٠٩٦ توكن للخفيف مقابل ٢٠٤٨ للاتنين التانيين: نفس الملف بيتحسب أغلى لما السياق أطول. */
        val f = small()
        assertEquals(GgufEngine.LIGHT_CTX, BrainPins.engineContext(BrainPins.SMALL))
        assertEquals(GgufEngine.N_CTX, BrainPins.engineContext(BrainPins.MEDIUM))
        assertEquals(GgufEngine.N_CTX, BrainPins.engineContext(BrainPins.POWER))
        val need = mb(BrainPins.needBytes(BrainPins.SMALL, f))
        assertTrue("الخفيف لازم يقرب من ١١٢٠ ميجا، طلع $need", need in 1080..1160)
    }

    @Test
    fun `the built-in tiers are priced from their own files and not from the table`() {
        val s = mb(BrainPins.needBytes(BrainPins.SMALL, small()))
        val m = mb(BrainPins.needBytes(BrainPins.MEDIUM, medium()))
        val p = mb(BrainPins.needBytes(BrainPins.POWER, power()))
        assertTrue("متوسط mmap لازم يقرب من ٩٤٠ ميجا، طلع $m", m in 850..950)
        assertTrue("قوي mmap لازم يقرب من ١٠٠٦ ميجا، طلع $p", p in 910..1010)
        assertEquals("Jais 3 has a pinned 1.25 GB runtime floor", 1_250_000_000L, BrainPins.needBytes(BrainPins.JAIS))
        assertTrue("Jais 3 should fit when 2 GB are free", BrainPins.ramFits(BrainPins.JAIS, 2_000_000_000L))
        assertTrue("التكلفة حسب KV والسياق: متوسط < قوي < خفيف: $s / $m / $p", m < p && p < s)
        /* التلاتة أرقام الجدول كانت غلط في التلاتة. */
        assertFalse("خفيف: الجدول قال ٩٠٠ ميجا", s == mb(BrainPins.SMALL.needFreeRamBytes))
        assertFalse("متوسط: الجدول قال ٢.٢ جيجا", m == mb(BrainPins.MEDIUM.needFreeRamBytes))
        assertFalse("قوي: الجدول قال ٦ جيجا", p == mb(BrainPins.POWER.needFreeRamBytes))
    }

    @Test
    fun `the strongest tier fits an eight gigabyte phone that the table number kept it off`() {
        val f = power()
        /* تليفون ٨ جيجا وعليه التطبيق: حوالي ٣.٢ جيجا متاحة. الأوزان mmap، فالمطلوب KV + buffers + reserve.
           حتى ٢.٨ جيجا متاحة تكفي لبدء محاولة التحميل، لكن ٩٠٠ ميجا لا تكفي للتشغيل الآمن. */
        assertFalse("رقم الجدول القديم كان بيرفض ٣.٢ جيجا", BrainPins.ramFits(BrainPins.POWER, 3_200_000_000L))
        assertTrue("ميزانية mmap من رأس الملف تسمح بـ٣.٢ جيجا", BrainPins.ramFits(BrainPins.POWER, 3_200_000_000L, f))
        assertTrue("وتسمح بـ٢.٨ جيجا", BrainPins.ramFits(BrainPins.POWER, 2_800_000_000L, f))
        assertFalse("٩٠٠ ميجا لا تكفي لبفرات التشغيل", BrainPins.ramFits(BrainPins.POWER, 900_000_000L, f))
    }

    @Test
    fun `with no file on the phone the table number is the fallback`() {
        val missing = File("/nonexistent/tier.gguf")
        assertEquals(BrainPins.POWER.needFreeRamBytes, BrainPins.needBytes(BrainPins.POWER, missing))
        assertEquals(BrainPins.POWER.needFreeRamBytes, BrainPins.needBytes(BrainPins.POWER))
        assertEquals(BrainPins.RAM_SHORT, BrainPins.ramVerdict(BrainPins.POWER, 3_200_000_000L, 8_000_000_000L))
        assertEquals(
            BrainPins.RAM_FITS,
            BrainPins.ramVerdict(BrainPins.POWER, 3_200_000_000L, 8_000_000_000L, power())
        )
    }

    @Test
    fun `the pick uses the file reading when the caller supplies it`() {
        val f = power()
        val plentyDisk = 50_000_000_000L
        /* الجدول بيقول القوي محتاج ٦ جيجا، فالتليفون اللي عنده ٣.٢ جيجا بيعتبره «هيشتغل بس بطيء»
           (mmap). من رأس الملف هو بيدخل، فالسبب بيبقى «مثبّت» مش «بطيء». */
        assertEquals(
            BrainPins.REASON_INSTALLED_SLOW,
            BrainPins.pick(null, 3_200_000_000L, plentyDisk, isInstalled = { it.tier == BrainPins.TIER_POWER }).reason
        )
        assertEquals(
            BrainPins.REASON_INSTALLED,
            BrainPins.pick(
                null, 3_200_000_000L, plentyDisk,
                isInstalled = { it.tier == BrainPins.TIER_POWER },
                needFor = { BrainPins.needBytes(it, if (it.tier == BrainPins.TIER_POWER) f else null) }
            ).reason
        )
        assertEquals(
            BrainPins.TIER_POWER,
            BrainPins.pick(
                null, 3_200_000_000L, plentyDisk,
                isInstalled = { it.tier == BrainPins.TIER_POWER },
                needFor = { BrainPins.needBytes(it, if (it.tier == BrainPins.TIER_POWER) f else null) }
            ).pin.tier
        )
    }
}
