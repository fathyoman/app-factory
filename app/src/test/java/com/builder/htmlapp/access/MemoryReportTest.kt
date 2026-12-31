package com.builder.htmlapp.access

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryReportTest {
    @Test
    fun ranks_real_process_pss_and_maps_app_labels() {
        val raw = """
            Total RAM: 7,321,000K (status normal)
            Free RAM: 1,200,000K
            Total PSS by process:
              180,000K: com.example.chat (pid 4567)
              420,000K: com.example.video (pid 1234)
            Total PSS by OOM adjustment:
              600,000K: Native
        """.trimIndent()
        val rows = MemoryReport.entries(raw, mapOf(
            "com.example.chat" to "تطبيق المحادثة",
            "com.example.video" to "مشغل الفيديو"
        ))
        assertEquals("com.example.video", rows.first().packageName)
        assertEquals("مشغل الفيديو", rows.first().label)
        assertEquals(420000L, rows.first().pssKb)
        val report = MemoryReport.render(raw, mapOf("com.example.video" to "مشغل الفيديو"))
        assertTrue(report.contains("Total RAM: 7,321,000K"))
        assertTrue(report.contains("مشغل الفيديو"))
    }

    @Test
    fun never_invents_per_app_memory_when_android_hides_process_table() {
        val report = MemoryReport.render("Total RAM: 7,000,000K\nFree RAM: 2,000,000K")
        assertTrue(report.contains("لم يعرض قائمة PSS"))
        assertTrue(report.contains("مش هخمن"))
    }
}