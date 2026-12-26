package com.builder.htmlapp.localbrain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * علم «بينزل» اللي بيتقرا في التنضيف وفي الشاشة.
 *
 * عيبين اتقاسوا هنا: التنضيف كان بيقرا علم الـLiteRT بس بينما GGUF بيكتب في prefs تانية،
 * والتنضيف كان بيمسح `.part` لتنزيل شغال. والعلم اللي بيفضل true بعد ما التطبيق يتقتل في نص
 * التنزيل كان بيخلي الشاشة تقول «بينزل ٤٢٪» للأبد.
 */
class DownloadFlagsTest {

    @Test
    fun `a gguf download counts even when the litertlm flag is false`() {
        assertTrue(DownloadFlags.running(service = false, ggufFlag = true, litertlmFlag = false))
        assertTrue(DownloadFlags.running(service = true, ggufFlag = false, litertlmFlag = false))
        assertFalse(DownloadFlags.running(service = false, ggufFlag = false, litertlmFlag = false))
    }

    @Test
    fun `a flag left by a killed process is not believed on the first read`() {
        /* عملية جديدة، مفيش خدمة شغالة، والعلم قديم: مايتصدقش. */
        assertFalse(DownloadFlags.stored(stored = true, serviceRunning = false, firstReadInProcess = true))
        /* والعملية نفسها بعد كده: التنزيل ممكن يبدأ فيها، فالعلم بيتصدق. */
        assertTrue(DownloadFlags.stored(stored = true, serviceRunning = false, firstReadInProcess = false))
        /* خدمة شغالة: العلم صحيح من أول قراءة. */
        assertTrue(DownloadFlags.stored(stored = true, serviceRunning = true, firstReadInProcess = true))
        assertFalse(DownloadFlags.stored(stored = false, serviceRunning = true, firstReadInProcess = false))
    }

    @Test
    fun `the service starts one download from one thread at a time`() {
        /* الفحص والحجز في نفس البلوك: onStartCommand والشبكة الراجعة بينادوا من ثريدين. */
        val src = source("app/src/main/java/com/builder/htmlapp/localbrain/ModelDownloadService.kt")
        assertTrue("ModelDownloadService.kt مش موجود", src != null)
        val at = src!!.indexOf("private fun maybeStart()")
        assertTrue("maybeStart اختفت", at > 0)
        val before = src.substring(maxOf(0, at - 400), at)
        assertTrue("maybeStart لازم تبقى @Synchronized: " + before.takeLast(120), before.contains("@Synchronized"))
        assertTrue("الفحص لازم يبقى جوه القفل", src.substring(at, at + 300).contains("worker?.isAlive"))
    }

    private fun source(rel: String): String? {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val f = File(dir, rel)
            if (f.isFile) return f.readText()
            dir = dir.parentFile
        }
        return null
    }
}
