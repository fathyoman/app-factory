package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * مفاتيح المهارات: البذرة من الصفحة، والقراية ما بتخترعش، والحد ٣٠.
 *
 * العيوب اللي بيمنعها: JSON بايظ يرجّع «كل حاجة مقفولة» بدل الافتراضي؛ واسم مهارة فاضي يدخل
 * القايمة؛ والمهارة رقم ٣١ تدخل وتزحلق اللي قبلها.
 */
class SkillsFlagsTest {

    @Test
    fun theDefaultIsThePagesOwnSeed() {
        val d = SkillsFlags.defaultOn()
        assertEquals(14, d.size)
        assertTrue(d.contains("masry"))
        assertTrue(d.contains("n_eli5"))
        assertFalse(d.contains("linksafe2"))
    }

    @Test
    fun aBrokenStoredValueFallsBackToTheDefaultNotToNothing() {
        assertEquals(SkillsFlags.defaultOn(), SkillsFlags.parseEnabled(null))
        assertEquals(SkillsFlags.defaultOn(), SkillsFlags.parseEnabled(""))
        assertEquals(SkillsFlags.defaultOn(), SkillsFlags.parseEnabled("not json"))
        assertTrue(SkillsFlags.parseEnabled("[]").isEmpty())
    }

    @Test
    fun encodeAndParseRoundTrip() {
        val set = linkedSetOf("a", "b")
        assertEquals(set, SkillsFlags.parseEnabled(SkillsFlags.encodeEnabled(set)))
    }

    @Test
    fun togglingFlipsOneKeyAndLeavesTheRest() {
        val on = linkedSetOf("a", "b")
        assertEquals(linkedSetOf("a"), SkillsFlags.toggle(on, "b"))
        assertEquals(linkedSetOf("a", "b", "c"), SkillsFlags.toggle(on, "c"))
        assertTrue(SkillsFlags.isOn(on, "a"))
        assertFalse(SkillsFlags.isOn(on, "z"))
    }

    @Test
    fun aCustomNameMustBeRealAndShort() {
        assertEquals("مهارة", SkillsFlags.cleanName("  مهارة  "))
        assertNull(SkillsFlags.cleanName("   "))
        assertNull(SkillsFlags.cleanName("ا".repeat(41)))
        assertNull(SkillsFlags.cleanText("  "))
        assertEquals("نص", SkillsFlags.cleanText(" نص "))
    }

    @Test
    fun customSkillsAreCappedAtThirtyKeepingTheNewest() {
        val list = (1..35).map { CustomSkill("c_$it", "n$it", "t") }
        val capped = SkillsFlags.capCustom(list)
        assertEquals(30, capped.size)
        assertEquals("c_6", capped.first().id)
        assertEquals("c_35", capped.last().id)
    }

    @Test
    fun customSkillsRoundTripThroughJson() {
        val list = listOf(CustomSkill("c_1", "اسم", "نص"))
        val back = SkillsFlags.parseCustom(SkillsFlags.encodeCustom(list))
        assertEquals(1, back.size)
        assertEquals("اسم", back[0].name)
        assertEquals("نص", back[0].text)
        assertTrue(SkillsFlags.parseCustom("garbage").isEmpty())
        assertTrue(SkillsFlags.parseCustom(null).isEmpty())
    }
}
