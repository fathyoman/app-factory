package com.builder.htmlapp.nativeui

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.FrameLayout

/**
 * نقل مفاتيح المهارات من الصفحة من غير ما فا يعمل حاجة.
 *
 * ليه كده: الشل بقى هو الافتراضي، فالصفحة مش بتتفتح لوحدها، والنسخ بيعيش جواها. الطلب إن فا
 * مايشوفش خطوة زيادة، فبنجيب الصفحة مرة واحدة في WebView بحجم ١×١ مش باين، بنسيبها تنادي
 * `Android.skillsImport` زي ما هي بتعمل، وأول ما الخزن يقول «اتنقل» بنقفلها ونشيلها.
 *
 * القواعد اللي بتحمي:
 *  - مفيش نسخ لو الخزن أصلاً متنقل، ولا لو الصفحة ما فتحتش، ولا لو الخزن ما اتغيّرش في الوقت.
 *  - مفيش حاجة بتظهر: الـWebView مش مرئي، وما بيتحطّش في المقدمة.
 *  - أي فشل بيسيب الحالة زي ما هي، والسطر في الشات بيفضل هو الطريق الاحتياطي.
 */
class SkillsHandoff(private val act: Activity) {

    private val handler = Handler(Looper.getMainLooper())
    private var web: WebView? = null
    private var done = false

    /** اللي الصفحة بتناديه: نفس الاسم اللي هي بتدور عليه (`Android.skillsImport`). */
    private inner class Bridge {
        @JavascriptInterface
        fun skillsImport(packsJson: String?, customJson: String?): String {
            val out = try {
                SkillsImport.importFrom(act.applicationContext, packsJson, customJson)
            } catch (_: Throwable) {
                "nothing"
            }
            android.util.Log.i("NOVA_HANDOFF", "skillsImport -> " + out)
            if (out.startsWith("ok:") || out == "already") {
                last = HandoffWait.Verdict.DONE
                finish(soon = true)
            } else {
                /* الصفحة ردّت «مفيش حاجة صالحة»: مش خطأ في التحميل، بس مفيش حاجة تتنقل. */
                last = HandoffWait.Verdict.FAILED
            }
            return out
        }
    }

    fun runIfNeeded() {
        if (SkillsStore(act).imported()) {
            last = HandoffWait.Verdict.DONE
            return
        }
        val root = act.findViewById<ViewGroup>(android.R.id.content) ?: run {
            last = HandoffWait.Verdict.FAILED
            return
        }
        val w = try {
            WebView(act)
        } catch (_: Throwable) {
            last = HandoffWait.Verdict.FAILED
            return
        }
        web = w
        try {
            w.settings.javaScriptEnabled = true
            /* ده اللي كان ناقص في ١٤٨٣: مفاتيح المهارات عايشة في `localStorage` بتاع الصفحة
               (aiPacks / aiCustomSkills)، وWebView من غير DOM storage بيرمي استثناء عند أول
               `localStorage.getItem` — والصفحة لافّة البلوك بتاعها في try/catch، فبيسكت
               ومابينادي `skillsImport` خالص. المسار الحقيقي في MainActivity:367 بيفتحها،
               والـWebView المخفي ما كانش. */
            w.settings.domStorageEnabled = true
            w.settings.databaseEnabled = true
            w.settings.allowFileAccess = true
            w.settings.allowContentAccess = true
            w.setBackgroundColor(0)
            w.isFocusable = false
            w.isFocusableInTouchMode = false
            w.visibility = View.INVISIBLE
            w.addJavascriptInterface(Bridge(), "Android")
            /* ١×١ مش باين: الـWebView لازم يتحط في الشجرة عشان يحمّل وينفّذ، بس مش بيتشاف. */
            root.addView(w, FrameLayout.LayoutParams(1, 1))
            android.util.Log.i("NOVA_HANDOFF", "loading " + PAGE)
            w.loadUrl(PAGE)
        } catch (t: Throwable) {
            android.util.Log.i("NOVA_HANDOFF", "load failed: " + t.javaClass.simpleName)
            last = HandoffWait.Verdict.FAILED
            finish(soon = false)
            return
        }
        /* لو الصفحة ماوصلتش أو ما نادتش، بنشيلها من غير صوت. */
        handler.postDelayed({
            if (!SkillsStore(act).imported()) {
                /* ماوصلش رد في الوقت: بنقول كده، والشات بيستنى النتيجة دي بدل ما يخمّن. */
                android.util.Log.i("NOVA_HANDOFF", "no import within " + TIMEOUT_MS + " ms")
                last = HandoffWait.Verdict.FAILED
                finish(soon = false)
            }
        }, TIMEOUT_MS)
    }

    private fun finish(soon: Boolean) {
        if (done) return
        done = true
        handler.postDelayed({
            try {
                web?.let { w ->
                    (w.parent as? ViewGroup)?.removeView(w)
                    w.destroy()
                }
            } catch (_: Throwable) {
            }
            web = null
        }, if (soon) GRACE_MS else 0L)
    }

    companion object {
        /** آخر نتيجة في العملية دي — الشات بيستناها ([HandoffWait]) بدل ما يعدّ ثواني ويخمّن. */
        @Volatile
        var last: HandoffWait.Verdict = HandoffWait.Verdict.PENDING
            private set

        /** للاختبارات ولإعادة المحاولة بعد فشل: الحالة بترجع لسه. */
        fun reset() {
            last = HandoffWait.Verdict.PENDING
        }
    }

    private companion object {
        /** نفس المسار اللي التطبيق بيفتحه: أصول التطبيق، مش ملف على الجهاز. */
        const val PAGE = "file:///android_asset/www/index.html"
        const val TIMEOUT_MS = 20000L
        /** مهلة قصيرة بعد الرد عشان الجافاسكريبت تخلص سطرها قبل ما الـWebView يتقفل. */
        const val GRACE_MS = 400L
    }
}
