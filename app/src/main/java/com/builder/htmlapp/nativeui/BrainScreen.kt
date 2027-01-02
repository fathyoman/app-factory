package com.builder.htmlapp.nativeui

import android.app.Activity
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.builder.htmlapp.localbrain.EngineKind

/**
 * شاشة المخ: الموديلات اللي على الموبايل، واللي ينفع ينزل، والمحرك الشغال.
 *
 * ليه الشاشة دي: الصفحة كان فيها بلوك المخ جوه الإعدادات، ومكانش فيه شاشة بتقول «إيه اللي عندي
 * وإيه اللي ينفع ينزل» في مكان واحد. الشاشة بتقرا من [NativeModels] — نفس اللي الإعدادات بتقرا
 * منه — فمفيش مصدر تاني للحقيقة، وكل زرار بيرجّع رد المخزن زي ما هو (نجح أو السبب).
 *
 * القرارات الخطرة (امسح، إلغاء) مالهاش دوسة واحدة: المسح بدوستين، والإلغاء بيفضل بنصه من المخزن.
 */
class BrainScreen(
    private val act: Activity,
    private val host: NativeShellActivity.Host,
) : NativeShellActivity.Screen {

    override val title: String get() = "المخ"
    override val view: View

    private lateinit var head: LinearLayout
    private lateinit var rows: LinearLayout
    private val handler = Handler(Looper.getMainLooper())
    private val confirm = DeleteConfirm()
    private var ticking = false
    private var snapshot: NativeModels.Snapshot? = null
    /** آخر رد من المخزن، بيتعرض فوق لحد ما الشاشة تتقفل — مش رسالة بتختفي. */
    private var message: String = ""

    private val tick = object : Runnable {
        override fun run() {
            render()
            if (ticking) handler.postDelayed(this, 1000L)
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
        val root = LinearLayout(act)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(BG)
        root.layoutDirection = View.LAYOUT_DIRECTION_RTL

        head = LinearLayout(act)
        head.orientation = LinearLayout.VERTICAL
        head.setPadding(dp(14), dp(10), dp(14), dp(6))
        root.addView(head, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        rows = LinearLayout(act)
        rows.orientation = LinearLayout.VERTICAL
        val scroll = ScrollView(act)
        scroll.addView(rows, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return root
    }

    private fun render() {
        val snap = try {
            NativeModels.snapshot(act)
        } catch (_: Throwable) {
            null
        }
        snapshot = snap
        head.removeAllViews()
        rows.removeAllViews()
        if (snap == null) {
            head.addView(line("مش قادر أقرا حالة الموديلات.", DIM, 12f))
            return
        }
        if (message.isNotBlank()) head.addView(line(message, TXT, 12f, bold = true))
        head.addView(line(BrainActions.engineLine(snap.engine.name), TXT, 13f, bold = true))
        head.addView(line(BrainActions.runningLine(snap.runningTier, snap.runningWhy), TXT, 12f))
        val ram = BrainActions.ramLine(snap.freeRamText)
        if (ram.isNotBlank()) head.addView(line(ram, DIM, 11.5f))

        val engineRow = LinearLayout(act)
        engineRow.orientation = LinearLayout.HORIZONTAL
        engineRow.setPadding(0, dp(6), 0, dp(2))
        val gguf = Button(act)
        gguf.text = "llama.cpp"
        if (snap.engine == EngineKind.GGUF) gguf.text = "✓ llama.cpp"
        gguf.textSize = 11f
        gguf.isEnabled = snap.engine != EngineKind.GGUF
        gguf.setOnClickListener { say(NativeModels.setEngine(act, EngineKind.GGUF)) }
        engineRow.addView(gguf)

        val litert = Button(act)
        litert.text = "LiteRT-LM"
        if (snap.engine == EngineKind.LITERTLM) litert.text = "✓ LiteRT-LM"
        litert.textSize = 11f
        litert.isEnabled = snap.engine != EngineKind.LITERTLM
        litert.setOnClickListener { say(NativeModels.setEngine(act, EngineKind.LITERTLM)) }
        engineRow.addView(litert)
        head.addView(engineRow)

        for (row in snap.rows) addRow(row)
        if (snap.rows.isEmpty()) head.addView(line("مفيش موديلات في الكتالوج.", DIM, 12f))
    }

    private fun addRow(row: NativeModels.Row) {
        val box = LinearLayout(act)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(14), dp(8), dp(14), dp(8))

        val name = TextView(act)
        name.text = (if (row.running) "● " else "") + row.label + (if (row.chosen) "  ✓" else "")
        name.setTextColor(TXT)
        name.textSize = 13.5f
        name.setTypeface(name.typeface, Typeface.BOLD)
        box.addView(name)

        box.addView(line(BrainActions.rowLine(row), DIM, 11.5f))

        val actions = BrainActions.actions(row)
        if (actions.isNotEmpty()) {
            val bar = LinearLayout(act)
            bar.orientation = LinearLayout.HORIZONTAL
            if (actions.contains(BrainAction.DOWNLOAD)) {
                val download = Button(act)
                download.text = "نزّل"
                download.textSize = 11f
                download.setOnClickListener { run(BrainAction.DOWNLOAD, row) }
                bar.addView(download)
            }
            if (actions.contains(BrainAction.CANCEL)) {
                val cancel = Button(act)
                cancel.text = "إلغاء"
                cancel.textSize = 11f
                cancel.setOnClickListener { run(BrainAction.CANCEL, row) }
                bar.addView(cancel)
            }
            if (actions.contains(BrainAction.CHOOSE)) {
                val choose = Button(act)
                choose.text = "اختار"
                choose.textSize = 11f
                choose.setOnClickListener { run(BrainAction.CHOOSE, row) }
                bar.addView(choose)
            }
            if (actions.contains(BrainAction.DELETE)) {
                val delete = Button(act)
                delete.text = "امسح"
                if (confirm.armed(row.tier, now())) delete.text = "متأكد؟ دوس تاني"
                delete.textSize = 11f
                delete.setOnClickListener { run(BrainAction.DELETE, row) }
                bar.addView(delete)
            }
            box.addView(bar)
        }
        rows.addView(box)
    }

    private fun run(a: BrainAction, row: NativeModels.Row) {
        if (BrainActions.needsConfirm(a) && !confirm.armed(row.tier, now())) {
            confirm.arm(row.tier, now())
            render()
            return
        }
        confirm.clear()
        val result = try {
            when (a) {
                BrainAction.DOWNLOAD -> NativeModels.download(act, row.tier)
                BrainAction.CANCEL -> NativeModels.cancelDownload(act)
                BrainAction.DELETE -> NativeModels.delete(act, row.tier)
                BrainAction.CHOOSE -> NativeModels.choose(act, row.tier)
            }
        } catch (t: Throwable) {
            "فشل: " + (t.message ?: t.javaClass.simpleName)
        }
        say(result)
    }

    /** الرد بيتقال زي ما المخزن رجّعه — نجح أو السبب، من غير تجميل. */
    private fun say(text: String) {
        message = text.ifBlank { "تمام." }
        render()
    }

    private fun line(text: String, color: Int, size: Float, bold: Boolean = false): TextView {
        val v = TextView(act)
        v.text = text
        v.setTextColor(color)
        v.textSize = size
        if (bold) v.setTypeface(v.typeface, Typeface.BOLD)
        return v
    }

    private fun now(): Long = System.currentTimeMillis()

    private fun dp(v: Int): Int = Math.round(v * act.resources.displayMetrics.density)

    private companion object {
        val BG = 0xFF0B1020.toInt()
        val TXT = 0xFFE3E3E3.toInt()
        val DIM = 0xFF9AA0A6.toInt()
    }
}
