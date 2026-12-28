package com.builder.htmlapp.localbrain

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ModelDownloadCancelWiringTest {
    private fun source(path: String): String {
        var d = File("").absoluteFile
        while (d.parentFile != null && !File(d, "gradle.properties").exists()) d = d.parentFile!!
        return File(d, path).readText()
    }

    @Test fun notificationCanCancelTheDownloadWorker() {
        val service = source("app/src/main/java/com/builder/htmlapp/localbrain/ModelDownloadService.kt")
        assertTrue(service.contains("ACTION_CANCEL"))
        assertTrue(service.contains("b.addAction"))
        assertTrue(service.contains("worker?.interrupt()"))
        assertTrue(service.contains("cancelRequested"))
        assertTrue(service.contains("cancelled = { cancelRequested"))
    }

    @Test fun bridgeAndPageExposeAnExplicitCancelAction() {
        val bridge = source("app/src/main/java/com/builder/htmlapp/localbrain/NovaBrain.kt")
        val page = source("ai-agent/index.html")
        assertTrue(bridge.contains("fun cancelDownload()"))
        assertTrue(page.contains("id=\"brainCancelBtn\""))
        assertTrue(page.contains("function brainCancelDownload()"))
    }

    @Test fun cancellationKeepsPartialFileForRangeResume() {
        val downloader = source("app/src/main/java/com/builder/htmlapp/engine/ModelDownloader.kt")
        assertTrue(downloader.contains("if (cancelled()) { return Result.Failed(\"اتلغى\") }"))
        assertTrue("مسار الإلغاء ما زال يمسح .part", !downloader.contains("if (cancelled()) { part.delete()"))
    }
}
