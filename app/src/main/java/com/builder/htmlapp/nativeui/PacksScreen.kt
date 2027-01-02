package com.builder.htmlapp.nativeui

import android.app.Activity
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.builder.htmlapp.pkg.PackStore

/**
 * شاشة الحزم: اللي متاح من السجل، واللي متسطّب على الجهاز، ودوسة واحدة بتنزّل.
 *
 * ليه الشاشة دي موجودة: السجل ومدير الحزم كانوا موجودين بس مش مرئيين. اللي بيستخدم نوفا مكانش
 * يقدر يشوف «إيه المتاح» ولا «إيه اللي عندي» من غير ما يسأل. هنا الاتنين في مكان واحد، وكل سطر
 * بيقول حالته الحقيقية: متاحة · متسطّبة · لسه مش منشورة.
 *
 * القواعد اللي بتحمي من الكدب:
 *  - الحزمة اللي مش موقّعة/منشورة بتبان «لسه مش منشورة» ومفيش ليها زرار تحميل — بدل زرار
 *    بيفشل لما تدوسه.
 *  - الدوسة هي الموافقة، وبعدها النتيجة بتتقال زي ما مدير الحزم رجّعها (نجحت أو السبب).
 *  - الشاشة بتقرا من [PackStore] مش من ملفات بنفسها، فمفيش مصدر تاني للحقيقة.
 */
class PacksScreen(private val act: Activity) : NativeShellActivity.Screen {

    override val title: String get() = "الحزم"
    override val view: View

    private val list = LinearLayout(act)
    private val note = TextView(act)
    private var busy: String? = null
    /* آخر حاجة حصلت («بينزّل …» أو نتيجة التنزيل) وسطر الأعداد — الاتنين بيتكتبوا من مكان واحد،
       فـrender() مابيمسحش النتيجة اللي المستخدم لسه بيقراها. */
    private var status: String? = null
    private var counts: String = ""

    init {
        val root = LinearLayout(act)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(BG)
        root.layoutDirection = View.LAYOUT_DIRECTION_RTL

        val head = TextView(act)
        head.text = "حزم نوفا"
        head.setTextColor(TXT)
        head.textSize = 16f
        head.setPadding(dp(16), dp(12), dp(16), dp(4))
        root.addView(head)

        note.setTextColor(DIM)
        note.textSize = 12f
        note.setPadding(dp(16), 0, dp(16), dp(8))
        root.addView(note)

        list.orientation = LinearLayout.VERTICAL
        val scroll = ScrollView(act)
        scroll.addView(list, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        view = root
        render()
    }

    override fun resume() {
        /* الرجوع للشاشة صفحة جديدة: الحالة القديمة مابتفضلش معروضة، والأعداد هي الحقيقة. */
        status = null
        render()
    }

    private fun refreshNote() {
        note.text = PackNote.text(counts, status)
    }

    /** بيبني القايمة من جديد من السجل ومن الجهاز. مفيش حالة قديمة بتفضل معروضة. */
    private fun render() {
        list.removeAllViews()
        val registry = PackStore.registryJson(act)
        val packsDir = PackStore.packsDir(act)
        val known = PackStore.items(registry, emptySet())
        val installed = PackStore.installed(packsDir, known.map { it.id })
        val items = PackStore.items(registry, installed.keys)
        if (items.isEmpty()) {
            list.addView(line("مفيش حزم في السجل", DIM, 13f))
            counts = ""
            refreshNote()
            return
        }
        counts = PackNote.counts(items.size, installed.size)
        refreshNote()
        for (item in items) {
            list.addView(row(item, installed[item.id]))
        }
    }

    private fun row(item: PackStore.Item, installedVersion: Int?): View {
        val card = LinearLayout(act)
        card.orientation = LinearLayout.VERTICAL
        card.setBackgroundColor(CARD)
        card.setPadding(dp(14), dp(10), dp(14), dp(10))
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.setMargins(dp(12), dp(6), dp(12), dp(6))
        card.layoutParams = lp

        val name = TextView(act)
        name.text = item.titleAr
        name.setTextColor(TXT)
        name.textSize = 15f
        card.addView(name)

        val state = TextView(act)
        state.setTextColor(DIM)
        state.textSize = 12f
        state.text = when {
            installedVersion != null -> "متسطّبة · نسخة " + installedVersion
            item.signed -> "متاحة · نسخة " + item.version + " · " + label(item.type)
            else -> "لسه مش منشورة · " + label(item.type)
        }
        card.addView(state)

        if (item.ready) {
            val go = Button(act)
            /* النص ثابت وواحد: السجل بياخد اسم الزرار من هنا، فحالة «بينزل» مكانها السطر اللي
               فوق (note) مش نص الزرار — وإلا الزرار بيتغيّر اسمه في السجل كل مرة. */
            go.text = "نزّل"
            go.textSize = 12f
            go.isEnabled = busy == null
            go.setOnClickListener { start(item) }
            val bp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            bp.topMargin = dp(6)
            card.addView(go, bp)
        }
        return card
    }

    private fun start(item: PackStore.Item) {
        if (busy != null) return
        busy = item.id
        status = "بينزّل «" + item.titleAr + "»…"
        render()
        PackStore.install(act, item.id) { outcome ->
            act.runOnUiThread {
                busy = null
                /* النتيجة بتفضل معروضة بعد render(): الأعداد بتتحدّث، والنتيجة مابتتمسحش. */
                status = outcome.text
                render()
            }
        }
    }

    private fun label(type: String): String = when (type) {
        "design" -> "ثيم"
        "skills" -> "مهارات"
        "models" -> "موديلات"
        "settings" -> "إعدادات"
        else -> type
    }

    private fun line(text: String, color: Int, size: Float): TextView {
        val t = TextView(act)
        t.text = text
        t.setTextColor(color)
        t.textSize = size
        t.setPadding(dp(16), dp(8), dp(16), dp(8))
        t.gravity = Gravity.START
        return t
    }

    private fun dp(v: Int): Int = Math.round(v * act.resources.displayMetrics.density)

    private companion object {
        const val BG = 0xFF0B1020.toInt()
        const val CARD = 0xFF141B2E.toInt()
        const val TXT = 0xFFE7ECF5.toInt()
        const val DIM = 0xFF9AA6BC.toInt()
    }
}
