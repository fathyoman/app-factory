package com.builder.htmlapp

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A backup is only a backup if the file is on disk at the size we wrote.
 *
 * The bridge used to write the bytes, close the stream and answer `ok` with the length it had asked
 * to write. A full disk or a provider that truncates leaves a shorter file and the same `ok`, so the
 * phone would say the backup is done over a file that cannot be restored.
 *
 * The write is now followed by a read of the same destination, and only a matching byte count is
 * reported as verified. What this cannot check here is the disk itself; the check is that the code
 * still does the read and still refuses a mismatch.
 */
class BackupReadBackTest {

    private fun read(rel: String): String {
        var d = File("").absoluteFile
        while (d.parentFile != null && !File(d, "gradle.properties").exists()) d = d.parentFile
        val f = File(d, rel)
        assertTrue("$rel is missing", f.exists())
        return f.readText()
    }

    @Test
    fun the_backup_is_read_back_before_it_is_called_saved() {
        val java = read("app/src/main/java/com/builder/htmlapp/MainActivity.java")
        val from = java.indexOf("private String writeBackup")
        val body = java.substring(from, java.indexOf("private boolean canReadAllFiles", from))
        assertTrue("the write is no longer followed by a read of the same file", body.contains("openInputStream(uri)"))
        assertTrue("a legacy file is not measured either", body.contains("legacy.length()"))
        assertTrue("a short file is no longer refused", body.contains("الملف اتحفظ ناقص"))
        assertTrue("a read-back failure is not reported", body.contains("مقدرتش أقراه تاني"))
        assertTrue("the answer no longer says it was verified", body.contains("o.put(\"verified\", true)"))
        assertTrue("the size reported is the written one, not the measured one", !body.contains("o.put(\"bytes\", data.length)"))
    }

    @Test
    fun the_backup_carries_every_store_and_no_key() {
        val page = read("ai-agent/index.html")
        val payload = page.substring(page.indexOf("function nvBackupPayload")).substringBefore("async function nvBackupData")
        listOf("aiNotes", "aiTasks", "aiRoutines", "aiCustomSkills", "aiPacks").forEach { k ->
            assertTrue("$k is not in the backup payload", payload.contains(k))
        }
        assertTrue("preferences are not in the payload", payload.contains("prefs:prefs"))
        listOf("geminiKey", "aiGhTok", "customKey", "aiElKey").forEach { k ->
            assertTrue("$k must never be written into a backup file", !payload.contains(k))
        }
        assertTrue("the payload no longer says what it holds", page.contains("مفاتيح المزودين وتوكن GitHub مش جواها"))
    }
}
