package com.builder.htmlapp.voice

import android.Manifest
import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.content.pm.PackageManager
import android.webkit.JavascriptInterface

/**
 * الوش اللي الصفحة بتشوفه: مفتاح تشغيل، وحالة، وأمر من الشات، ومفيش حاجة تانية.
 *
 * نفس شكل باقي الجسور في التطبيق (اسم في الـWebView + دوال بترجع نص/بوليان). الصفحة مش شرط
 * تستخدمه — زرار «تحكم نوفا» بيشتغل من غيره — بس وجوده معناه إن الشات يقدر يقول «شغّل
 * السماع» من غير ما فتحي يلف على شاشة تانية.
 */
class VoiceBridge(private val act: Activity) {

    /* الجسر بيتركّب في onCreate، فأول onResume بييجي بعده. التسجيل من هنا بيرجّع السماع مع كل
       فتح للتطبيق من غير تعديل MainActivity. */
    init {
        act.application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(a: Activity) {
                if (a === act) VoiceService.resumeIfWanted(act)
            }
            override fun onActivityDestroyed(a: Activity) {
                if (a === act) act.application.unregisterActivityLifecycleCallbacks(this)
            }
            override fun onActivityCreated(a: Activity, s: Bundle?) {}
            override fun onActivityStarted(a: Activity) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivityStopped(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, s: Bundle) {}
        })
    }

    private fun hasMic(): Boolean =
        act.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /**
     * تصنيف جملة الشات: «start» أو «stop» أو «none». القواعد نفسها في [VoiceCommand] وبتتفحص
     * على الـJVM، والصفحة بتنادي `start()`/`stop()` بعدها — مفيش نسخة تانية من القواعد في JS.
     */
    @JavascriptInterface fun command(text: String): String =
        when (VoiceCommand.read(text ?: "")) {
            VoiceCommand.Action.START -> "start"
            VoiceCommand.Action.STOP -> "stop"
            else -> "none"
        }

    /**
     * true لما السماع يبقى شغال فعلًا.
     *
     * false ليها سببان والصفحة بتفرّق بينهم بـ[status]: إذن المايك ناقص (والصفحة بتطلبه)، أو
     * الخدمة اترفضت (أندرويد بيرفض خدمة ميك من غير واجهة، وبيظهر إشعار «دوس»).
     */
    @JavascriptInterface fun start(): Boolean {
        if (!hasMic()) return false
        if (VoiceService.isRunning()) return true
        /* إشارة من الخدمة نفسها بدل حلقة نوم على thread الجسر: بنستنى اللي الخدمة هترفعه
           لما تبقى شغالة، وبحد أقصى ثانية ونص. */
        VoiceService.arm()
        VoiceService.start(act)
        VoiceService.awaitOn(1500)
        return VoiceService.isRunning()
    }

    @JavascriptInterface fun stop() {
        VoiceService.stop(act)
    }

    /**
     * إذن المايك من جوه الشات. النداء بيوصل على thread الجسر مش الـUI thread، والطلب لازم يكون
     * على الـUI thread. بترجع true لو الإذن موجود أصلًا، وfalse لما الطلب اتبعت.
     */
    @JavascriptInterface fun requestMic(): Boolean {
        if (hasMic()) return true
        act.runOnUiThread {
            try {
                act.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), MIC_REQUEST)
            } catch (t: Throwable) {
                /* النشاط بيتقفل أو مش قادر يطلب: الصفحة قالت للمستخدم إن الإذن مطلوب،
                   ومفيش فشل صامت. */
            }
        }
        return false
    }

    @JavascriptInterface fun isOn(): Boolean = VoiceService.isOn(act)

    @JavascriptInterface fun status(): String = VoiceService.statusJson(act)

    companion object {
        /** رمز طلب إذن المايك من الشات — مختلف عن رموز MainActivity عشان ما يتلخبطوش. */
        const val MIC_REQUEST = 1011
    }
}
