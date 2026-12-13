package com.fathyoman.appfactory

import com.builder.htmlapp.NovaCommands
import com.builder.htmlapp.engine.*
import org.junit.Assert.*
import org.junit.Test

class MemoryCommandTest {
    @Test fun addListDelete() {
        val m = PersonalMemory()
        assertTrue(MemoryCommand.handle("", m).contains("فاضية"))
        assertTrue(MemoryCommand.handle("add بحب الردود القصيرة", m).contains("#1"))
        assertTrue(MemoryCommand.handle("list", m).contains("بحب الردود القصيرة"))
        assertTrue(MemoryCommand.handle("task رتبت الملفات", m).contains("#2"))
        assertTrue(MemoryCommand.handle("delete #1", m).contains("اتمسح"))
        assertEquals(1, m.list().size)
        assertTrue(MemoryCommand.handle("delete 99", m).contains("مفيش"))
        assertTrue(MemoryCommand.handle("delete abc", m).contains("رقم"))
    }

    @Test fun deleteWithTextIsPinned() {
        val m = PersonalMemory()
        assertTrue(MemoryCommand.handle("add بحب الشاي", m).contains("#1"))
        assertTrue(MemoryCommand.handle("delete 1 بحب القهوة", m).contains("مفيش"))
        assertEquals(1, m.list().size)
        assertTrue(MemoryCommand.handle("delete 1 بحب الشاي", m).contains("اتمسح"))
        assertEquals(0, m.list().size)
    }

    @Test fun secretsAndMoneyAreRefused() {
        val m = PersonalMemory()
        assertTrue(MemoryCommand.handle("add my password is hunter2", m).contains("مش هحفظ"))
        assertTrue(MemoryCommand.handle("add حول فلوس لأحمد", m).contains("مش هحفظ"))
        assertEquals(0, m.list().size)
    }

    @Test fun clearNeedsConfirmation() {
        val m = PersonalMemory(); m.add(PersonalMemory.Kind.TASK, "x1 task")
        assertTrue(MemoryCommand.handle("clear", m).contains("clear yes"))
        assertEquals(1, m.list().size)
        MemoryCommand.handle("clear yes", m); assertEquals(0, m.list().size)
    }

    @Test fun verbIsAllowedAndInHelp() {
        assertTrue(NovaCommands.allowed("memory")); assertTrue(NovaCommands.helpText().contains("/memory"))
        assertTrue(NovaCommands.allowed("skill") && NovaCommands.allowed("ocr") && NovaCommands.allowed("subagent"))
    }
}
