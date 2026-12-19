package com.fathyoman.appfactory

import com.builder.htmlapp.engine.PersonalMemory
import com.builder.htmlapp.engine.PersonalMemory.Kind
import com.builder.htmlapp.engine.PersonalMemoryStore
import java.io.File
import org.junit.Assert.*
import org.junit.Test

/**
 * The memory file is replaced in one step, and a failed step never costs the last good copy.
 * These tests pin the ordering the old code got wrong: it deleted the real file before the new one
 * was in place, so a crash in between left nothing.
 */
class PersonalMemoryAtomicSaveTest {
    private val key = ByteArray(32) { (it * 5).toByte() }

    private fun dir(): File = File.createTempFile("nova-atomic", "").let { it.delete(); it.mkdirs(); it }

    @Test
    fun a_failed_write_keeps_the_last_good_memory() {
        val d = dir()
        val f = File(d, "nova-memory.enc")
        val first = PersonalMemory(); first.add(Kind.PREFERENCE, "الأول")
        assertTrue(PersonalMemoryStore.save(first, f, key))

        /* مجلد مقفول: الكتابة الجديدة هتفشل من أول خطوة. */
        assertTrue(d.setWritable(false))
        try {
            val second = PersonalMemory(); second.add(Kind.TASK, "التاني")
            assertFalse("a write that cannot happen must say so", PersonalMemoryStore.save(second, f, key))
            val back = PersonalMemory()
            assertTrue(PersonalMemoryStore.load(back, f, key))
            assertEquals(listOf("الأول"), back.list().map { it.text })
        } finally {
            d.setWritable(true)
        }
        assertFalse(File(d, "nova-memory.enc.tmp").exists())
        f.delete(); d.delete()
    }

    @Test
    fun the_new_file_replaces_the_old_one_and_no_temp_is_left() {
        val d = dir()
        val f = File(d, "nova-memory.enc")
        val a = PersonalMemory(); a.add(Kind.PREFERENCE, "قديم")
        assertTrue(PersonalMemoryStore.save(a, f, key))
        val b = PersonalMemory(); b.add(Kind.PREFERENCE, "جديد")
        assertTrue(PersonalMemoryStore.save(b, f, key))
        assertFalse(File(d, "nova-memory.enc.tmp").exists())
        val back = PersonalMemory()
        assertTrue(PersonalMemoryStore.load(back, f, key))
        assertEquals(listOf("جديد"), back.list().map { it.text })
        f.delete(); d.delete()
    }
}
