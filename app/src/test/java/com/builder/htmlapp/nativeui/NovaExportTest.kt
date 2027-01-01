package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * خطاف التصدير: البوابة اللي بتمنع شيل الصفحة قبل ما البيانات تطلع منها.
 *
 * التستات بتتحقق من اللي ممكن يتكسر بصمت: السكربت يبقى بيقرا بس (مش بيمسح)، الناتج يتفك
 * من غير ما يضيّع حرف، والتصدير مايتقالش عليه كامل وهو ناقص.
 */
class NovaExportTest {

    @Test
    fun theScriptOnlyReads() {
        val s = NovaExport.script()
        assertTrue(s.contains("localStorage.key(i)"))
        assertTrue(s.contains("localStorage.getItem(k)"))
        for (bad in listOf("setItem", "removeItem", "clear(", "localStorage.clear")) {
            assertTrue("السكربت بيمسح/بيغيّر: " + bad, !s.contains(bad))
        }
    }

    @Test
    fun theScriptIsOneExpressionThatReturnsJson() {
        val s = NovaExport.script()
        assertTrue(s.startsWith("(function(){"))
        assertTrue(s.endsWith("})()"))
        assertTrue(s.contains("JSON.stringify(out)"))
    }

    @Test
    fun evaluateJavascriptQuotingIsUndoneExactly() {
        val raw = "\"{\\\"ts\\\":1,\\\"keys\\\":{\\\"aiNotes\\\":\\\"[{\\\\\\\"text\\\\\\\":\\\\\\\"سطر\\\"}]\\\"}}\""
        val plain = NovaExport.unquote(raw)!!
        assertTrue(plain.startsWith("{\"ts\":1"))
        assertTrue(plain.contains("aiNotes"))
        assertEquals(plain, NovaExport.unquote("\"" + plain.replace("\\", "\\\\").replace("\"", "\\\"") + "\""))
    }

    @Test
    fun newlinesAndQuotesSurviveTheUnquote() {
        val plain = "{\"keys\":{\"aiNotes\":\"a\\nb\\\"c\"}}"
        val quoted = "\"" + plain.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        assertEquals(plain, NovaExport.unquote(quoted))
    }

    @Test
    fun aPlainStringIsReturnedAsIsAndGarbageIsNot() {
        assertEquals("hello", NovaExport.unquote("hello"))
        assertNull(NovaExport.unquote(null))
        assertNull(NovaExport.unquote("\"abc\\"))
    }

    @Test
    fun aCompleteExportHasEveryToolKey() {
        val all = NovaStoreSchema.pageDataKeys.joinToString(",") { "\"" + it + "\":\"[]\"" }
        val json = "{\"ts\":1,\"keys\":{" + all + "}}"
        assertEquals(emptyList<String>(), NovaExport.missingDataKeys(json))
        assertTrue(NovaExport.isComplete(json))
    }

    @Test
    fun anExportMissingAKeyIsNotComplete() {
        val json = "{\"ts\":1,\"keys\":{\"aiNotes\":\"[]\"}}"
        assertTrue(NovaExport.missingDataKeys(json).contains("aiTasks"))
        assertTrue(!NovaExport.isComplete(json))
    }

    @Test
    fun anExportThatFailedInsideThePageIsNotComplete() {
        val all = NovaStoreSchema.pageDataKeys.joinToString(",") { "\"" + it + "\":\"[]\"" }
        assertTrue(!NovaExport.isComplete("{\"ts\":1,\"error\":\"quota\",\"keys\":{" + all + "}}"))
        assertTrue(!NovaExport.isComplete(null))
    }

    @Test
    fun theFileNameIsDatedAndSafe() {
        val name = NovaExport.fileName(0L)
        assertTrue(name.startsWith("nova-export-"))
        assertTrue(name.endsWith(".json"))
        assertTrue(!name.contains("/") && !name.contains(":") && !name.contains(" "))
    }
}
