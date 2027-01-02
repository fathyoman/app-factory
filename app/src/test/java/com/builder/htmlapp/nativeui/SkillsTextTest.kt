package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** كلام المهارات: الافتراضي مش «مفاتيحك»، والعدد بيتقال بصراحة. */
class SkillsTextTest {

    @Test
    fun theCountSaysAllowedOutOfTotal() {
        assertEquals("14 مسموحة من 102 مهارة.", SkillsText.countLine(14, 102))
        assertEquals("0 مسموحة من 0 مهارة.", SkillsText.countLine(0, 0))
    }

    @Test
    fun theDefaultNoteIsNotTheImportedNote() {
        assertNotEquals(SkillsText.defaultNote(), SkillsText.importedNote())
        assertTrue(SkillsText.defaultNote().contains("الافتراضية"))
        assertTrue("لازم تقول الطريق اللي بيفضل", SkillsText.defaultNote().contains("الواجهة القديمة"))
        assertTrue(SkillsText.importedNote().contains("مفاتيحك"))
    }

    @Test
    fun theEmptyStatesAreDistinct() {
        assertNotEquals(SkillsText.emptyCatalog(), SkillsText.emptyFilter())
        assertNotEquals(SkillsText.emptyCustom(), SkillsText.emptyFilter())
        assertTrue(SkillsText.staleTag().contains("قديمة"))
        assertEquals("الكل", SkillsText.ALL)
        assertEquals("مهاراتي", SkillsText.MINE)
    }
}
