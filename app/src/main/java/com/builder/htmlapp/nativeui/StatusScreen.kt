package com.builder.htmlapp.nativeui

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.builder.htmlapp.registry.NovaRegistry

/**
 * شاشة الحالة: كل حاجة بتتسأل «شغالة ولا لأ» في مكان واحد، والأرقام من الجهاز.
 *
 * دي الحاجة اللي بتوفر على فا سؤال «هو الصوت شغال؟ الموديل نازل؟ الميك مسموح؟» — بدل ما يدور
 * في الإعدادات والصفحة. قراءة بس: مفيش زرار بيعمل حاجة هنا.
 */
class StatusScreen(
    private val act: Activity,
    private val host: NativeShellActivity.Host
) : NativeShellActivity.Screen {

    override val title: String get() = "الحالة"
    override val view: View

    private lateinit var body: LinearLayout
    private val handler = Handler(Looper.getMainLooper())
    private var ticking = false
    private var last: NativeStatus.Snapshot? = null

    /** سطر السجل: بيتقرا مرة واحدة من الأصول، ومابيتغيّرش غير بتحديث التطبيق. */
    private val registryLine: String by lazy {
        val loaded = try {
            NovaRegistry.parse(act.assets.open(NovaRegistry.ASSET).bufferedReader().use { it.readText() })
        } catch (_: Throwable) {
            NovaRegistry.parse(null)
        }
        StatusText.registry(loaded.entries.size, loaded.broken)
    }

    private val tick = object : Runnable {
        override fun run() {
            render()
            if (ticking) handler.postDelayed(this, 2000L)
        }
    }

    init {
        view = build()
    }

    override fun resume() {
        ticking = true
        handler.post(tick)
    }

    override fun pause() {
        ticking = false
        handler.removeCallbacks(tick)
    }

    override fun destroy() {
        ticking = false
        handler.removeCallbacks(tick)
    }

    private fun build(): View {
        val scroller = ScrollView(act)
        body = LinearLayout(act)
        body.orientation = LinearLayout.VERTICAL
        body.setPadding(dp(12), dp(8), dp(12), dp(12))
        scroller.addView(body, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return scroller
    }

    private fun render() {
        val snap = try {
            NativeStatus.snapshot(act)
        } catch (_: Throwable) {
            return
        }
        if (snap == last) return
        last = snap
        body.removeAllViews()
        row("المحرك", snap.engine)
        row("الموديل", StatusText.model(snap.modelTier, snap.modelReady))
        row("السمع (التفريغ)", snap.asr)
        row("إذن المايك", snap.mic)
        row("بدون نت", snap.offline)
        row("الرام الفاضية", snap.freeRam + " من " + snap.totalRam)
        row("المساحة الفاضية", snap.freeDisk)
        row("نسخة التطبيق", snap.version)
        row("السجل", registryLine)
    }

    private fun row(label: String, value: String) {
        val line = LinearLayout(act)
        line.orientation = LinearLayout.HORIZONTAL
        line.setPadding(0, dp(8), 0, dp(8))

        val l = TextView(act)
        l.text = label
        l.setTextColor(NOTE)
        l.textSize = 13f
        line.addView(l, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val v = TextView(act)
        v.text = value
        v.setTextColor(TEXT)
        v.textSize = 13f
        line.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        body.addView(line)
    }

    private fun dp(v: Int): Int = Math.round(v * act.resources.displayMetrics.density)

    private companion object {
        val TEXT = 0xFFE3E3E3.toInt()
        val NOTE = 0xFF9AA0A6.toInt()
    }
}
