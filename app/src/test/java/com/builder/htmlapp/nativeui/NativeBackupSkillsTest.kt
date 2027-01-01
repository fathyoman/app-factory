package com.builder.htmlapp.nativeui

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** backup_data وrestore_data: الاستيراد بكارت وبنسخة أمان قبل الكتابة. */
class NativeBackupSkillsTest {

    private class Fake(
        var name: String? = "nova-export-2027-01-01-2230.json",
        var exportOk: Boolean = true,
        var restoreOk: Boolean = true
    ) : NativeBackupSkills.Backups {
        var exports = 0
        var restores = 0
        override fun latestName() = name
        override fun export(): Pair<Boolean, String> {
            exports++
            return exportOk to (if (exportOk) "اتحفظت نسخة: nova-export-x.json (123 بايت)" else "النسخة فشلت")
        }
        override fun restore(): Pair<Boolean, String> {
            restores++
            return restoreOk to "دخل: 3 · اتخطى: 1"
        }
    }

    private val now = 10_000_000L

    @Before
    fun clean() = PendingActions.clear()

    @After
    fun tidy() = PendingActions.clear()

    private fun run(f: Fake, id: String): Pair<Boolean, String> =
        NativeBackupSkills.build(true, f).first { it.id == id }.execute(emptyMap())

    @Test
    fun theToolsAreOffWithoutBackups() {
        assertEquals(0, NativeBackupSkills.build(true, null).size)
        assertEquals(0, NativeBackupSkills.build(false, Fake()).size)
        assertEquals(listOf("backup_data", "restore_data"), NativeBackupSkills.build(true, Fake()).map { it.id })
    }

    @Test
    fun exportingIsDirectAndSaysWhatWasWritten() {
        val f = Fake()
        val (ok, text) = run(f, "backup_data")
        assertTrue(ok)
        assertTrue(text.contains("اتحفظت نسخة"))
        assertEquals(1, f.exports)
        assertTrue(PendingActions.pending(now).isEmpty())
    }

    @Test
    fun aFailedExportIsNotReportedAsSaved() {
        val (ok, text) = run(Fake(exportOk = false), "backup_data")
        assertTrue(!ok)
        assertTrue(text.contains("فشلت"))
    }

    @Test
    fun restoringNamesTheFileAndWaitsForTheCard() {
        val f = Fake()
        val (ok, text) = run(f, "restore_data")
        assertTrue(!ok)
        assertTrue(text.contains("nova-export-2027-01-01-2230.json"))
        assertTrue(text.contains("نسخة احتياطية"))
        assertEquals(0, f.restores)

        val card = PendingActions.pending(now).single()
        val (ran, said) = PendingActions.approve(card.id, now)!!
        assertTrue(ran)
        assertTrue(said.contains("دخل: 3"))
        assertEquals(1, f.restores)
    }

    @Test
    fun restoringWithoutAFileIsRefusedBeforeAnyCard() {
        val (ok, text) = run(Fake(name = null), "restore_data")
        assertTrue(!ok)
        assertTrue(text.contains("مفيش ملف"))
        assertTrue(PendingActions.pending(now).isEmpty())
    }
}
