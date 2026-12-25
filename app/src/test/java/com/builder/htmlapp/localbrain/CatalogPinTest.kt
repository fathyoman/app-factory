package com.builder.htmlapp.localbrain

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الموديل الكتالوجي بيتحوّل لـpin المحرك بيشغّله، أو بيترفض بسبب مفهوم.
 *
 * اللي بيتقاس هنا: نسخة الفرع مرفوضة، البصمة الناقصة مرفوضة، الملف بره جذر المستودع مرفوض،
 * والمساحة المطلوبة ماتقلّش عن حجم الملف. واللي مابيتقاسش: التنزيل نفسه ولا تحميل المحرك —
 * دول على الجهاز.
 */
class CatalogPinTest {

    private fun json(
        id: String = "qwen3-5-2b",
        label: String = "Qwen3.5 2B",
        repo: String = "unsloth/Qwen3.5-2B-GGUF",
        revision: String = "e87f176479d0855a907a41277aca2f8ee7a09523",
        file: String = "Qwen3.5-2B-Q4_K_M.gguf",
        bytes: Long = 1_950_000_000L,
        sha256: String = "00fe7986ff5f6b463e62455821146049db6f9313603938a70800d1fb69ef11a4",
        ram: Long = 2_200_000_000L,
        disk: Long = 2_340_000_000L
    ): String = JSONObject()
        .put("id", id).put("label", label).put("repo", repo).put("revision", revision)
        .put("file", file).put("bytes", bytes).put("sha256", sha256)
        .put("needFreeRamBytes", ram).put("needFreeDiskBytes", disk)
        .toString()

    private fun ok(j: String): GgufPin {
        val r = CatalogPin.parse(j)
        assertTrue("متوقع قبول، جه رفض: " + (r as? CatalogPin.Parsed.Bad)?.why, r is CatalogPin.Parsed.Ok)
        return (r as CatalogPin.Parsed.Ok).pin
    }

    private fun why(j: String): String {
        val r = CatalogPin.parse(j)
        assertTrue("متوقع رفض، جه قبول", r is CatalogPin.Parsed.Bad)
        return (r as CatalogPin.Parsed.Bad).why
    }

    @Test
    fun `a catalog model becomes a pin the engine can run`() {
        val pin = ok(json())
        assertEquals("cat:qwen3-5-2b", pin.tier)
        assertEquals("Qwen3.5 2B", pin.label)
        assertEquals("https://huggingface.co/unsloth/Qwen3.5-2B-GGUF/resolve/" +
            "e87f176479d0855a907a41277aca2f8ee7a09523/Qwen3.5-2B-Q4_K_M.gguf", pin.url())
        assertEquals(1_950_000_000L, pin.bytes)
        assertEquals(2_200_000_000L, pin.needFreeRamBytes)
    }

    @Test
    fun `a branch name is refused because it moves`() {
        assertTrue(why(json(revision = "main")).contains("كوميت"))
    }

    @Test
    fun `a missing or short sha is refused`() {
        assertTrue(why(json(sha256 = "")).contains("بصمة"))
        assertTrue(why(json(sha256 = "abc123")).contains("بصمة"))
    }

    @Test
    fun `a file outside the repo root is refused`() {
        assertTrue(why(json(file = "sub/model.gguf")).contains("جذر"))
        assertTrue(why(json(file = "../model.gguf")).contains("جذر"))
        assertTrue(why(json(file = "model.bin")).contains("gguf"))
    }

    @Test
    fun `a repo that is not owner name is refused`() {
        assertTrue(why(json(repo = "Qwen3.5-2B-GGUF")).contains("owner/name"))
        assertTrue(why(json(repo = "https://evil.example/x")).contains("owner/name"))
    }

    @Test
    fun `an unknown or absurd size is refused`() {
        assertTrue(why(json(bytes = 0L)).contains("حجم"))
        assertTrue(why(json(bytes = -5L)).contains("حجم"))
    }

    @Test
    fun `demanding less space than the file is refused`() {
        /* الرقم ده هو اللي بيتقال لفتحي قبل أول بايت، فمايقلّش عن الملف نفسه. */
        assertTrue(why(json(bytes = 2_000_000_000L, disk = 1_000_000_000L)).contains("المساحة"))
    }

    @Test
    fun `the stored json is the same model back`() {
        val pin = ok(json())
        val back = ok(CatalogPin.toJson(pin))
        assertEquals(pin.tier, back.tier)
        assertEquals(pin.sha256, back.sha256)
        assertEquals(pin.revision, back.revision)
        assertEquals(pin.url(), back.url())
    }

    @Test
    fun `empty input is a refusal, not a crash`() {
        assertTrue(why("").contains("مفيش بيانات"))
        assertTrue(why("not json").contains("مش مقروءة"))
        assertNull(CatalogPin.parse(null).let { (it as? CatalogPin.Parsed.Ok)?.pin })
    }

    @Test
    fun `two models with the same file name never share a place`() {
        /* الكتالوج فيه موديلات من مستودعات مختلفة بنفس اسم الملف. لو اتخزنوا في مكان واحد،
           تنزيل واحد بيدوس على التاني، والشاشة تقول منزّل واللي شغال موديل مختلف. */
        val root = java.nio.file.Files.createTempDirectory("models").toFile()
        val a = ok(json(id = "aaa", repo = "x/A", file = "model-Q4_K_M.gguf"))
        val b = ok(json(id = "bbb", repo = "y/B", file = "model-Q4_K_M.gguf"))
        val pa = GgufBrain.pathFor(root, a)
        val pb = GgufBrain.pathFor(root, b)
        assertNotEquals(pa.absolutePath, pb.absolutePath)
        assertEquals("model-Q4_K_M.gguf", pa.name)
        assertTrue("مجلد لكل موديل: " + pa.path, pa.absolutePath.contains("/cat/aaa/"))
        assertTrue("مجلد لكل موديل: " + pb.path, pb.absolutePath.contains("/cat/bbb/"))
    }

    @Test
    fun `the three fixed tiers keep the path they already had`() {
        /* نقلهم كان هيسيب موديل منزّل عند فتحي من غير ما التطبيق يلاقيه. */
        val root = java.io.File("/data/models")
        for (pin in BrainPins.ALL) {
            assertEquals(java.io.File(root, pin.file).path, GgufBrain.pathFor(root, pin).path)
        }
    }

    @Test
    fun `a per model folder that does not exist yet still reads free space`() {
        /* usableSpace على مسار مش موجود بترجع صفر — يعني رفض «مساحة مش كفاية» على تليفون فاضي. */
        val root = java.nio.file.Files.createTempDirectory("storage").toFile()
        val nested = java.io.File(java.io.File(java.io.File(root, "cat"), "aaa"), "m.gguf")
        assertEquals(root.absolutePath, BrainStorage.dirFor(nested).absolutePath)
    }

    @Test
    fun `a catalog choice is a pin the picker can find`() {
        val pin = ok(json())
        val pins = listOf(pin) + BrainPins.ALL
        assertEquals(pin.tier, BrainPins.byTier("cat:qwen3-5-2b", pins)?.tier)
        /* الموديل المختار بيتنزّل هو، مش التلاتة المثبتين. */
        assertEquals(pin.tier, BrainPins.downloadTarget(pin.tier, BrainPins.SMALL, pins).tier)
        /* والاختيار بيسبق التلقائي طول ما ملفه موجود ورامه ماشية. */
        val pick = BrainPins.pick(pin.tier, 8_000_000_000L, 50_000_000_000L, { it.tier == pin.tier }, pins)
        assertEquals(pin.tier, pick.pin.tier)
        assertEquals(BrainPins.REASON_PINNED, pick.reason)
        assertTrue(pick.installed)
    }

    @Test
    fun `a catalog choice that does not fit falls back and keeps the wish`() {
        val pin = ok(json(ram = 9_000_000_000L))
        val pins = listOf(pin) + BrainPins.ALL
        /* رام ٢ جيجا فاضية: الموديل الكتالوجي مش هيلاقي مكان، واللي بيشتغل خفيف — والاختيار يفضل مذكور. */
        val pick = BrainPins.pick(pin.tier, 2_000_000_000L, 50_000_000_000L, { true }, pins)
        assertEquals(BrainPins.TIER_SMALL, pick.pin.tier)
        assertEquals(pin.tier, pick.wanted?.tier)
        assertFalse(pick.reason == BrainPins.REASON_PINNED)
    }

    @Test
    fun `nothing installed still offers the catalog model as the thing to download`() {
        val pin = ok(json())
        val pins = listOf(pin) + BrainPins.ALL
        val pick = BrainPins.pick(pin.tier, 8_000_000_000L, 50_000_000_000L, { false }, pins)
        assertEquals(pin.tier, pick.pin.tier)
        assertEquals(BrainPins.REASON_NOTHING_INSTALLED, pick.reason)
        assertFalse(pick.installed)
    }
}
