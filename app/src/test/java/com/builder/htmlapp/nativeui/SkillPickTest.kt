package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.skills.SkillCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * المهارة في البرومبت: واحدة، من المفاتيح الشغالة، والغامض مابيتحطّش.
 *
 * العيب اللي بيمنعها: المفتاح في شاشة المهارات كان شكله بس — الكتالوج مكانش بيتقرا في مسار
 * الشات أصلًا، فالمهارة اللي بتتقفل بتفضل شغالة واللي بتتفتح مابتوصلش.
 */
class SkillPickTest {

    private val base = "انت نوفا."

    @Test
    fun onlyAChosenSkillGoesIntoThePrompt() {
        val block = "المهارة: لما يقولي لخّص، لخّص في ٣ نقط."
        val prompt = SkillPick.prompt(base, block)
        assertTrue(prompt.startsWith(base))
        assertTrue(prompt.contains(block))
    }

    @Test
    fun withNoPickThePromptIsExactlyWhatItWas() {
        assertEquals(base, SkillPick.prompt(base, ""))
        assertEquals("", SkillPick.block(SkillCatalog.Pick.None))
    }

    @Test
    fun anAmbiguousPickPutsNothingIn() {
        assertEquals("", SkillPick.block(SkillCatalog.Pick.Shortlist(listOf("a", "b"))))
    }

    @Test
    fun aChosenSkillPutsItsOwnBlockIn() {
        val one = SkillCatalog.Pick.One("n_sum", "تلخيص", "بلوك المهارة")
        assertEquals("بلوك المهارة", SkillPick.block(one))
        assertEquals("انت نوفا.\n\nبلوك المهارة", SkillPick.prompt(base, SkillPick.block(one)))
    }

    @Test
    fun theAllowedSetIsHisEnabledSet() {
        assertEquals(setOf("a", "b"), SkillPick.allowed(setOf("a", "b")))
    }
}
