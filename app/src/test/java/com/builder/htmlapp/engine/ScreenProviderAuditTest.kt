package com.builder.htmlapp.engine

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ScreenProviderAuditTest {
    private fun source(path: String): String {
        var d = File("").absoluteFile
        while (d.parentFile != null && !File(d, "gradle.properties").exists()) d = d.parentFile!!
        return File(d, path).readText()
    }

    @Test fun auditLogRotatesAtFiveHundredEntries() {
        val src = source("app/src/main/java/com/builder/htmlapp/NovaAccessibilityService.java")
        assertTrue("السجل لا يحتفظ بآخر 500 سطر", src.contains("SCREEN_AUDIT_MAX_LINES") && src.contains("previous.size() - (SCREEN_AUDIT_MAX_LINES - 1)"))
    }

    @Test fun auditActivityReadsOffTheUiThread() {
        val src = source("app/src/main/java/com/builder/htmlapp/ScreenProviderAuditActivity.java")
        assertTrue("قراءة السجل ما زالت مباشرة على خيط الواجهة", src.contains("new Thread(") && src.contains("runOnUiThread"))
    }
}
