package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * بوابة شيل الصفحة: التصدير بيتسجل بس لو كامل، وشيل الصفحة ممنوع من غيره.
 * من غير التست ده، الخطوة اللي بتمنع ضياع بيانات فا بتبقى كلام في التوثيق.
 */
class NovaExportGateTest {

    private fun fullExport(): String {
        val keys = NovaStoreSchema.pageDataKeys.joinToString(",") { "\"" + it + "\":\"[]\"" }
        return "{\"ts\":1,\"keys\":{" + keys + "}}"
    }

    @Test
    fun aCompleteExportIsRecordedWithItsFileNameAndSize() {
        val m = NovaExportGate.mark(fullExport(), 1000L)!!
        assertEquals(1000L, m.ts)
        assertEquals(NovaExport.fileName(1000L), m.fileName)
        assertEquals(NovaStoreSchema.pageDataKeys.size, m.dataKeys)
        assertTrue(m.bytes > 0)
    }

    @Test
    fun anExportMissingAKeyIsNotRecorded() {
        assertNull(NovaExportGate.mark("{\"ts\":1,\"keys\":{\"aiNotes\":\"[]\"}}", 1000L))
    }

    @Test
    fun anExportThatFailedInsideThePageIsNotRecorded() {
        val keys = NovaStoreSchema.pageDataKeys.joinToString(",") { "\"" + it + "\":\"[]\"" }
        assertNull(NovaExportGate.mark("{\"ts\":1,\"error\":\"boom\",\"keys\":{" + keys + "}}", 1000L))
    }

    @Test
    fun nothingAtAllIsNotRecorded() {
        assertNull(NovaExportGate.mark(null, 1000L))
        assertNull(NovaExportGate.mark("", 1000L))
    }

    @Test
    fun removingThePageIsBlockedUntilAnExportIsRecorded() {
        assertTrue(!NovaExportGate.pageRemovalAllowed(0L))
        assertTrue(NovaExportGate.pageRemovalAllowed(1L))
    }
}
