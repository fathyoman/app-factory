package com.builder.htmlapp.knowledge

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/* استيراد قاعدة سلمى: الفحص اللي بيقول «ده ملف SQLite» قبل ما نستبدل قاعدة شغالة.
 * الملف اللي المستخدم بيختاره ممكن يكون أي حاجة، والاستبدال غلط بيمسح مكتبته. */
class KnowledgeImportTest {

    private fun head(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

    @Test fun acceptsARealSqliteHeader() {
        val real = head(0x53, 0x51, 0x4C, 0x69, 0x74, 0x65, 0x20, 0x66,
                        0x6F, 0x72, 0x6D, 0x61, 0x74, 0x20, 0x33, 0x00)
        assertTrue(KnowledgeImport.looksLikeSqlite(real))
    }

    @Test fun refusesAPngEvenThoughItIsBinary() {
        val png = head(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
                       0, 0, 0, 0x0D, 0x49, 0x48, 0x44, 0x52)
        assertFalse(KnowledgeImport.looksLikeSqlite(png))
    }

    @Test fun refusesAZipAndATextFile() {
        assertFalse(KnowledgeImport.looksLikeSqlite(head(0x50, 0x4B, 0x03, 0x04, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0)))
        val text = "بسم الله الرحمن".toByteArray()
        assertFalse(KnowledgeImport.looksLikeSqlite(text))
    }

    @Test fun refusesSomethingTooShortToBeAHeader() {
        assertFalse(KnowledgeImport.looksLikeSqlite(ByteArray(4)))
        assertFalse(KnowledgeImport.looksLikeSqlite(null))
    }

    @Test fun theLastByteHasToBeZero() {
        val almost = head(0x53, 0x51, 0x4C, 0x69, 0x74, 0x65, 0x20, 0x66,
                          0x6F, 0x72, 0x6D, 0x61, 0x74, 0x20, 0x33, 0x01)
        assertFalse(KnowledgeImport.looksLikeSqlite(almost))
    }
}
