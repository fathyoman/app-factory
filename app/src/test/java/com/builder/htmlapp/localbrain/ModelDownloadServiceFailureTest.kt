package com.builder.htmlapp.localbrain

import org.junit.Assert.assertTrue
import org.junit.Test

class ModelDownloadServiceFailureTest {
    @Test fun serviceStartFailureIncludesTheActionAndOriginalReason() {
        val message = ModelDownloadService.failureMessage(
            "بدء خدمة تنزيل الموديل",
            SecurityException("foreground service denied")
        )
        assertTrue(message.contains("بدء خدمة تنزيل الموديل"))
        assertTrue(message.contains("foreground service denied"))
    }

    @Test fun missingExceptionMessageStillNamesTheExceptionType() {
        val message = ModelDownloadService.failureMessage("فحص ملف الموديل", IllegalStateException())
        assertTrue(message.contains("فحص ملف الموديل"))
        assertTrue(message.contains("IllegalStateException"))
    }
}
