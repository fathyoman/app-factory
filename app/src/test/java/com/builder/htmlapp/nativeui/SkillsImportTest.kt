package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * نسخ المفاتيح من الصفحة: قراية صالحة بس، ومفيش نسخ نص.
 *
 * العيوب اللي بيمنعها: JSON بايظ يتقري كـ«مفيش مفاتيح» فيقفل كل المهارات؛ ومهارات الصفحة توصل
 * ناقصة؛ والقايمة تكبر فوق ٣٠.
 */
class SkillsImportTest {

    private val packs = """{"masry":true,"translator":false,"reader":true}"""
    private val custom = """[{"id":"c_1","name":"مهارتي","text":"امتى وبتعمل إيه"}]"""

    @Test
    fun onlyTheSwitchedOnKeysComeAcross() {
        val p = SkillsImport.parse(packs, custom)
        assertEquals(setOf("masry", "reader"), p!!.enabled)
        assertEquals(1, p.custom.size)
        assertEquals("مهارتي", p.custom[0].name)
    }

    @Test
    fun aBrokenPayloadCopiesNothingRatherThanEverythingOff() {
        assertNull(SkillsImport.parse("not json", custom))
        assertNull(SkillsImport.parse("", custom))
        assertNull(SkillsImport.parse(null, custom))
        assertNull("مهارات بايظة = مفيش نسخ خالص", SkillsImport.parse(packs, "{oops"))
    }

    @Test
    fun anEmptyButValidMapIsNotAPayloadToWrite() {
        val p = SkillsImport.parse("{}", "")
        assertTrue(p != null && p.enabled.isEmpty() && p.custom.isEmpty())
    }

    @Test
    fun customSkillsAreCappedLikeThePage() {
        val many = (1..35).joinToString(",", "[", "]") { """{"id":"c_$it","name":"n$it","text":"t"}""" }
        val p = SkillsImport.parse(packs, many)!!
        assertEquals(30, p.custom.size)
        assertEquals("c_6", p.custom.first().id)
    }

    @Test
    fun theReplyTellsThePageTheTruth() {
        assertEquals("ok:3:1", SkillsImport.result(SkillsImport.Status.IMPORTED, 3, 1))
        assertEquals("already", SkillsImport.result(SkillsImport.Status.ALREADY, 0, 0))
        assertEquals("nothing", SkillsImport.result(SkillsImport.Status.NOTHING, 0, 0))
    }
}
