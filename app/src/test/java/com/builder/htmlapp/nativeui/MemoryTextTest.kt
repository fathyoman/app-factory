package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.PersonalMemory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * كلام الذاكرة: الحقيقة اللي النموذج حفظها لوحده بتتقري «مش متأكد»، والذاكرة المتوقفة مش «فاضية».
 */
class MemoryTextTest {

    private fun entry(kind: PersonalMemory.Kind, text: String, confirmed: Boolean = true) =
        PersonalMemory.Entry(id = 3, kind = kind, text = text, ts = 0L, confirmed = confirmed)

    @Test
    fun eachKindHasItsOwnWord() {
        assertEquals("تفضيل", MemoryText.kind(PersonalMemory.Kind.PREFERENCE))
        assertEquals("مهمة", MemoryText.kind(PersonalMemory.Kind.TASK))
        assertEquals("درس", MemoryText.kind(PersonalMemory.Kind.LESSON))
    }

    @Test
    fun anUnconfirmedFactSaysSoOnItsOwnLine() {
        assertEquals("تفضيل · بيحب القهوة", MemoryText.line(entry(PersonalMemory.Kind.PREFERENCE, "بيحب القهوة")))
        assertEquals(
            "درس · المكالمات بتبدأ متأخرة (مش متأكد)",
            MemoryText.line(entry(PersonalMemory.Kind.LESSON, "المكالمات بتبدأ متأخرة", confirmed = false))
        )
    }

    @Test
    fun theCountNoteSeparatesConfirmedFromNot() {
        assertEquals("", MemoryText.countNote(0, 0))
        assertEquals("4 حاجة محفوظة", MemoryText.countNote(4, 0))
        assertEquals("4 حاجة محفوظة، منهم 2 مش متأكد", MemoryText.countNote(4, 2))
    }

    @Test
    fun theCommandsAreTheSameOnesSlashMemoryTakes() {
        assertEquals("add بيحب القهوة", MemoryText.addCommand(PersonalMemory.Kind.PREFERENCE, "بيحب القهوة"))
        assertEquals("task خلص المشروع", MemoryText.addCommand(PersonalMemory.Kind.TASK, "خلص المشروع"))
        assertEquals("lesson الدرس", MemoryText.addCommand(PersonalMemory.Kind.LESSON, "الدرس"))
        assertEquals("confirm 7", MemoryText.confirmCommand(7))
        assertEquals("delete 7", MemoryText.deleteCommand(7))
        assertEquals("clear yes", MemoryText.clearCommand())
    }

    @Test
    fun theRecallIndexHasItsOwnWords() {
        assertEquals("الاسم: فتحي", MemoryText.factLine("الاسم", "فتحي"))
        assertTrue(MemoryText.recallHeader().isNotEmpty())
        assertTrue(MemoryText.recallEmpty().isNotEmpty())
    }

    @Test
    fun anOffMemoryIsNotAnEmptyMemory() {
        assertTrue(MemoryText.offNote().contains("متوقفة"))
        assertTrue(MemoryText.emptyNote().isNotEmpty())
        assertTrue(MemoryText.offNote() != MemoryText.emptyNote())
    }
}
