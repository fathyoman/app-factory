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
            if (out.startsWith("ok:") || out == "already") finish(soon = true)
            return out
        }
    }

    fun runIfNeeded() {
        if (SkillsStore(act).imported()) return
        val root = act.findViewById<ViewGroup>(android.R.id.content) ?: return
        val w = try {
            WebView(act)
        } catch (_: Throwable) {
            return
        }
        web = w
        try {
            w.settings.javaScriptEnabled = true
            w.settings.allowFileAccess = true
            w.settings.allowContentAccess = true
            w.setBackgroundColor(0)
            w.isFocusable = false
            w.isFocusableInTouchMode = false
            w.visibility = View.INVISIBLE
            w.addJavascriptInterface(Bridge(), "Android")
            /* ١×١ مش باين: الـWebView لازم يتحط في الشجرة عشان يحمّل وينفّذ، بس مش بيتشاف. */
            root.addView(w, FrameLayout.LayoutParams(1, 1))
            w.loadUrl(PAGE)
        } catch (_: Throwable) {
            finish(soon = false)
            return
        }
        /* لو الصفحة ماوصلتش أو ما نادتش، بنشيلها من غير صوت. */
        handler.postDelayed({ if (!SkillsStore(act).imported()) finish(soon = false) }, TIMEOUT_MS)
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

    private companion object {
        /** نفس المسار اللي التطبيق بيفتحه: أصول التطبيق، مش ملف على الجهاز. */
        const val PAGE = "file:///android_asset/www/index.html"
        const val TIMEOUT_MS = 20000L
        /** مهلة قصيرة بعد الرد عشان الجافاسكريبت تخلص سطرها قبل ما الـWebView يتقفل. */
        const val GRACE_MS = 400L
    }
}
