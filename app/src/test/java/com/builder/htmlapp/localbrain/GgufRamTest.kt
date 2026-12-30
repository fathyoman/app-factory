package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * تقدير الرام من رأس الـGGUF: بيتقرا من الملف، والحساب بيتقاس بالأرقام.
 *
 * اللي بيتقاس: الحقول اللي بتتقرا من رأس مكتوب بإيد (طبقات/رؤوس/طول متجه/سياق)، والفورمولا،
 * والحالة اللي الرأس ناقص فيها (مفيش تقدير، مش صفر).
 * اللي مابيتقاسش: مطابقة التقدير لاستهلاك حقيقي على موبايل — ده قياس على الجهاز.
 */
class GgufRamTest {

    private fun putU32(o: ByteArrayOutputStream, v: Long) { for (i in 0 until 4) o.write(((v shr (8 * i)) and 0xff).toInt()) }
    private fun putU64(o: ByteArrayOutputStream, v: Long) { for (i in 0 until 8) o.write(((v shr (8 * i)) and 0xff).toInt()) }
    private fun putStr(o: ByteArrayOutputStream, s: String) {
        val b = s.toByteArray(Charsets.UTF_8); putU64(o, b.size.toLong()); o.write(b)
    }

    /** رأس GGUF v3 بحقول الانتباه، من غير تنسورات. */
    private fun header(
        arch: String = "qwen3",
        blocks: Long = 28,
        heads: Long = 16,
        headsKv: Long = 8,
        emb: Long = 2048,
        ctx: Long = 32768
    ): ByteArray {
        val o = ByteArrayOutputStream()
        o.write("GGUF".toByteArray(Charsets.US_ASCII))
        putU32(o, 3); putU64(o, 0) // version, tensors
        putU64(o, 6)                // kv count
        putStr(o, "general.architecture"); putU32(o, 8); putStr(o, arch)
        putStr(o, "$arch.block_count"); putU32(o, 4); putU32(o, blocks)
        putStr(o, "$arch.attention.head_count"); putU32(o, 4); putU32(o, heads)
        putStr(o, "$arch.attention.head_count_kv"); putU32(o, 4); putU32(o, headsKv)
        putStr(o, "$arch.embedding_length"); putU32(o, 4); putU32(o, emb)
        putStr(o, "$arch.context_length"); putU32(o, 4); putU32(o, ctx)
        return o.toByteArray()
    }

    private fun fileWith(bytes: ByteArray, pad: Int = 4096): File {
        val f = File.createTempFile("gguf", ".gguf")
        f.writeBytes(bytes + ByteArray(pad))
        return f
    }

    @Test
    fun `the header fields are read from the file itself`() {
        val m = GgufMeta.read(fileWith(header()))
        assertNotNull("الرأس ماتقراش", m)
        assertEquals("qwen3", m!!.arch)
        assertEquals(28, m.blocks)
        assertEquals(16, m.heads)
        assertEquals(8, m.headsKv)
        assertEquals(2048, m.embedding)
        assertEquals(32768, m.contextTrain)
        assertEquals(2048 / 16, GgufRam.headDim(m))
    }

    @Test
    fun `a header without the attention fields gives no estimate`() {
        /* عدد الطبقات موجود، وعدد الرؤوس مش موجود: الرأس بيتقرا، والتقدير بيرفض — مش صفر. */
        val o = ByteArrayOutputStream()
        o.write("GGUF".toByteArray(Charsets.US_ASCII)); putU32(o, 3); putU64(o, 0); putU64(o, 2)
        putStr(o, "general.architecture"); putU32(o, 8); putStr(o, "llama")
        putStr(o, "llama.block_count"); putU32(o, 4); putU32(o, 28)
        val m = GgufMeta.read(fileWith(o.toByteArray()))
        assertNotNull("الرأس ماتقراش", m)
        assertNull("رأس ناقص ماعملش تقدير", GgufRam.estimate(m!!))
        assertTrue("السطر لازم يقول إنه مش قادر: " + GgufRam.line(null), GgufRam.line(null).contains("مش قادر"))
    }

    @Test
    fun `a header without block count is not read at all`() {
        /* من غير عدد طبقات مفيش أي تقدير ممكن، فبنجيب null بدل كائن نصه فاضي. */
        val o = ByteArrayOutputStream()
        o.write("GGUF".toByteArray(Charsets.US_ASCII)); putU32(o, 3); putU64(o, 0); putU64(o, 1)
        putStr(o, "general.architecture"); putU32(o, 8); putStr(o, "llama")
        assertNull(GgufMeta.read(fileWith(o.toByteArray())))
    }

    @Test
    fun `not a gguf is not read as one`() {
        val f = File.createTempFile("notgguf", ".bin")
        f.writeBytes(ByteArray(2048) { 7 })
        assertNull(GgufMeta.read(f))
    }

    @Test
    fun `the estimate adds weights kv and buffer`() {
        val m = GgufMeta.read(fileWith(header()))!!
        val e = GgufRam.estimate(m)!!
        val weights = (m.fileBytes * GgufRam.WEIGHT_MARGIN).toLong()
        val kv = 28L * 8L * 128L * 2L * GgufRam.RUN_CONTEXT * GgufRam.KV_BYTES_PER_ELEMENT
        assertEquals(weights, e.weightsBytes)
        assertEquals(kv, e.kvBytes)
        assertEquals(weights + kv + GgufRam.COMPUTE_BUFFER, e.totalBytes)
        assertEquals(GgufRam.RUN_CONTEXT, e.contextTokens)
    }

    @Test
    fun `a small context in the file wins over the run context`() {
        val m = GgufMeta.read(fileWith(header(ctx = 1024)))!!
        val e = GgufRam.estimate(m)!!
        assertEquals(1024, e.contextTokens)
    }

    @Test
    fun `the verdict says fits short or never from the device numbers`() {
        val m = GgufMeta.read(fileWith(header()))!!
        val total = GgufRam.estimate(m)!!.totalBytes
        assertEquals(BrainPins.RAM_FITS, GgufRam.estimate(m, freeRamBytes = total * 2, totalRamBytes = total * 4)!!.verdict)
        assertEquals(BrainPins.RAM_SHORT, GgufRam.estimate(m, freeRamBytes = total / 2, totalRamBytes = total * 4)!!.verdict)
        assertEquals(BrainPins.RAM_NEVER, GgufRam.estimate(m, freeRamBytes = total / 2, totalRamBytes = total - 1)!!.verdict)
    }

    @Test
    fun `pinned Qwen35 hybrid mmap budget fits two GB free without charging mapped weights`() {
        val pin = GgufPin(
            tier = CatalogPin.TIER_PREFIX + "qwen3-5-4b",
            label = "Qwen3.5 4B",
            model = "Qwen3.5 4B",
            repo = "unsloth/Qwen3.5-4B-GGUF",
            revision = "e87f176479d0855a907a41277aca2f8ee7a09523",
            file = "Qwen3.5-4B-Q4_K_M.gguf",
            bytes = 2_740_937_888L,
            sha256 = "00fe7986ff5f6b463e62455821146049db6f9313603938a70800d1fb69ef11a4",
            needFreeRamBytes = 3_600_000_000L,
            needFreeDiskBytes = 3_289_125_465L
        )
        val need = GgufRam.qwen35MmapRequirement(pin, 2048)
        assertNotNull("لازم يستخدم حساب Qwen3.5 الهجين المثبّت", need)
        assertEquals(1L shl 30, need)
        assertTrue("ميزانية التشغيل لازم تدخل في ٢ جيجا فاضية", need!! < 2_000_000_000L)

        val other = pin.copy(
            tier = CatalogPin.TIER_PREFIX + "other",
            repo = "some/other-model"
        )
        assertNull("الحساب الخاص مايتطبقش على موديل تاني", GgufRam.qwen35MmapRequirement(other, 2048))
    }

    @Test
    fun `Jais 3 exact official Q6 pin gets a phone-sized mmap budget`() {
        val pin = BrainPins.JAIS
        val need = GgufRam.pinnedMmapRequirement(pin, 2048)
        assertNotNull("Jais K2 Horizon must use its pinned mmap budget", need)
        assertEquals(1_250_000_000L, need)
        assertTrue("Jais runtime budget must fit within 2 GB free", need!! < 2_000_000_000L)
        assertNull("Jais override must not leak to a different pin",
            GgufRam.pinnedMmapRequirement(pin.copy(sha256 = "0".repeat(64)), 2048))
    }

    @Test
    fun `the line says it is an estimate from the file`() {
        val m = GgufMeta.read(fileWith(header()))!!
        val line = GgufRam.line(GgufRam.estimate(m))
        assertTrue(line, line.contains("رام"))
        assertTrue(line, line.contains("رأس الملف"))
        assertTrue("لازم يقول إنه تقدير: " + line, line.contains("محسوبة"))
    }
}
