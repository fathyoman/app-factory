package com.builder.htmlapp

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * فهرس البحث (`messages_fts`) لازم يتمسح مع الرسايل، والتعبئة لازم تحصل مرة واحدة.
 *
 * العيب اللي الحارس ده بيقفله: `clearAll()` كانت `DELETE FROM messages` بس، فالفهرس بيفضل
 * فيه المحذوف والبحث بيرجّعه — يعني «الذاكرة اتمسحت» كانت كلمة غير صحيحة. وكمان تعبئة
 * `INSERT INTO messages_fts … SELECT … FROM messages` كانت بتتنفذ في كل ترقية (٣ → ٦ → ٩
 * صفوف لنفس الرسالة).
 *
 * **حدود التست (مهمة):** `SqliteMemoryStore` بيقعد على `android.database.sqlite`، ومفيش
 * Robolectric في المشروع، فمفيش تنفيذ حقيقي للدالة على الـJVM. اللي بيتحقق هنا هو **الكود
 * نفسه**: إن المسح بيمسح الفهرس، وإن التعبئة جوه حارس الترقية، وإن المسح الجزئي بيعيد البناء.
 * ده حارس انحدار (أي حد يرجّع السلوك القديم بيفشل)، مش إثبات سلوك على قاعدة حقيقية.
 */
class SqliteMemoryStoreFtsTest {

    private fun source(): String {
        var d = File("").absoluteFile
        while (d.parentFile != null && !File(d, "gradle.properties").exists()) d = d.parentFile
        val f = File(d, "app/src/main/java/com/builder/htmlapp/localbrain/SqliteMemoryStore.kt")
        assertTrue("SqliteMemoryStore.kt not found at $f", f.exists())
        return f.readText()
    }

    /** جسم دالة بالاسم، من `override fun name(` لحد القوس اللي يقفلها. */
    private fun body(fn: String): String {
        val s = source()
        val at = s.indexOf("fun $fn(")
        assertTrue("fun $fn not found", at >= 0)
        val open = s.indexOf('{', s.indexOf(')', at))
        var depth = 0
        for (i in open until s.length) {
            if (s[i] == '{') depth++
            else if (s[i] == '}') {
                depth--
                if (depth == 0) return s.substring(open, i + 1)
            }
        }
        return s.substring(open)
    }

    @Test
    fun clearAllDeletesTheSearchIndexToo() {
        val b = body("clearAll")
        assertTrue("clearAll must delete messages_fts", b.contains("DELETE FROM messages_fts"))
    }

    @Test
    fun theIndexPopulationRunsOnceInsideTheUpgradeGuard() {
        val s = source()
        val insertAt = s.indexOf("INSERT INTO messages_fts")
        assertTrue("the population statement is gone", insertAt >= 0)
        val guardAt = s.lastIndexOf("if (oldVersion < 3)", insertAt)
        assertTrue("the population must sit inside `if (oldVersion < 3)`", guardAt >= 0)
        // مفيش قوس بيقفل الحارس قبل الـINSERT: يعني الـINSERT جواه فعلًا.
        val between = s.substring(guardAt, insertAt)
        assertFalse("the INSERT is outside the upgrade guard", between.count { it == '}' } > between.count { it == '{' })
    }

    @Test
    fun partialDeletesRebuildTheIndex() {
        assertTrue("clear(convId) must rebuild the index", body("clear").contains("rebuildFts()"))
        assertTrue("deleteOlderThan must rebuild the index", body("deleteOlderThan").contains("rebuildFts()"))
    }

    @Test
    fun theRebuildIsGuardedAgainstOldDatabases() {
        val b = body("rebuildFts")
        assertTrue("rebuildFts must tolerate a database without the table", b.contains("catch"))
    }
}
