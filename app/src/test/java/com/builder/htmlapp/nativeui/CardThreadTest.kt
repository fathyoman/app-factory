package com.builder.htmlapp.nativeui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * حراس على مسارين اتصلحوا:
 * - الموافقة على الكارت بتتنفّذ على خيط خلفية (connect_phone بينام ٢٥ ثانية → «التطبيق مش بيستجيب»).
 * - استيراد الإعدادات بيمر على نفس مسار الشات اللي بياخد نسخة أمان قبل الكتابة.
 */
class CardThreadTest {

    private fun src(name: String): String? {
        val f = File("app/src/main/java/com/builder/htmlapp/nativeui/$name")
        return if (f.exists()) f.readText() else null
    }

    @Test
    fun approvalRunsOffTheUiThread() {
        val s = src("ChatScreen.kt") ?: return
        val block = s.substringAfter("private fun onCardApprove(").substringBefore("private fun onCardCancel")
        assertTrue("لازم Thread", block.contains("Thread {"))
        assertTrue("النتيجة بترجع للواجهة", block.contains("runOnUiThread"))
        assertTrue("الكارت بيقول بيشتغل", block.contains("بشتغل"))
        /* مفيش نداء مباشر للتنفيذ قبل الخيط */
        val beforeThread = block.substringBefore("Thread {")
        assertTrue("ممنوع تنفيذ على خيط الواجهة", !beforeThread.contains("PendingActions.approve"))
    }

    @Test
    fun theSettingsImportUsesThePathWithASafetyBackup() {
        val s = src("SettingsScreen.kt") ?: return
        val block = s.substringAfter("private fun startImport(").substringBefore("private fun say(")
        assertTrue("لازم AndroidBackup.restore", block.contains("AndroidBackup(act).restore()"))
        assertTrue("ممنوع الاستيراد المباشر", !block.contains("NovaBackup.importText"))
    }
}
