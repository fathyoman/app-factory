package com.builder.htmlapp.voice

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.webkit.JavascriptInterface

/**
 * الوش اللي الصفحة بتشوفه: مفتاح تشغيل، وحالة، ومفيش حاجة تانية.
 *
 * نفس شكل باقي الجسور في التطبيق (اسم في الـWebView + دوال بترجع نص/بوليان). الصفحة مش شرط
 * تستخدمه — زرار «تحكم نوفا» بيشتغل من غيره — بس وجوده معناه إن الشات يقدر يقول «شغّل
 * السماع» من غير ما فتحي يلف على شاشة تانية.
 */
class VoiceBridge(private val act: Activity) {

    private fun hasMic(): Boolean =
        act.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** true لما الخدمة تبدأ فعلاً. false معناها إذن المايك ناقص. */
    @JavascriptInterface fun start(): Boolean {
        if (!hasMic()) return false
        VoiceService.start(act)
        return true
    }

    @JavascriptInterface fun stop() {
        VoiceService.stop(act)
    }

    @JavascriptInterface fun isOn(): Boolean = VoiceService.isOn(act)

    @JavascriptInterface fun status(): String = VoiceService.statusJson(act)
}
