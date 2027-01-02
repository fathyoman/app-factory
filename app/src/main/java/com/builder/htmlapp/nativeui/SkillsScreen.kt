package com.builder.htmlapp.nativeui

import android.app.Activity
import android.graphics.Typeface
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.builder.htmlapp.engine.skills.SkillCatalog

/**
 * شاشة المهارات: الكتالوج اللي على الجهاز، ومفتاح لكل مهارة، ومهاراته هو.
 *
 * الكتالوج هو نفسه اللي الاختيار بيقرا منه ([SkillCatalog.forContext])، فالمهارة اللي بتتقفل هنا
 * هي نفسها اللي مابقتش تدخل البرومبت. المفاتيح في [SkillsStore]، والصفوف بتتقري من الكتالوج مش
 * من قايمة مكتوبة في الشاشة.
 */
class SkillsScreen(
    private val act: Activity,
    private val host: NativeShellActivity.Host,
) : NativeShellActivity.Screen {

    override val title: String get() = "المهارات"
    override val view: View

    private lateinit var chips: LinearLayout
    private lateinit var list: LinearLayout
    private lateinit var note: TextView
    private lateinit var search: EditText
    private lateinit var scroller: ScrollView
    private val store = SkillsStore(act)
    private val confirm = DeleteConfirm()
    private var cat: String = SkillsText.ALL
    private var message: String = ""
    private var rows: List<SkillCatalog.Row> = emptyList()
    private var enabled: Set<String> = emptySet()

    init {
        view = build()
        reload()
    }

    private fun build(): View {
        val root = LinearLayout(act)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(BG)
        root.layoutDirection = View.LAYOUT_DIRECTION_RTL

        search = EditText(act)
        search.hint = SkillsText.searchHint()
        search.textSize = 13f
        search.setSingleLine(true)
        search.setPadding(dp(12), dp(6), dp(12), dp(6))
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = paint()
        })
        root.addView(search, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        chips = LinearLayout(act)
        chips.orientation = LinearLayout.HORIZONTAL
        val chipScroll = android.widget.HorizontalScrollView(act)
        chipScroll.isHorizontalScrollBarEnabled = false
        chipScroll.addView(chips, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(chipScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        note = TextView(act)
        note.setTextColor(DIM)
        note.textSize = 11.5f
        note.setPadding(dp(12), dp(4), dp(12), dp(4))
        root.addView(note)

        list = LinearLayout(act)
        list.orientation = LinearLayout.VERTICAL
        scroller = ScrollView(act)
        scroller.addView(list, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(scroller, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return root
    }

    /** قراية الكتالوج والمفاتيح من جديد. الكتالوج بيتقرا مرة كل ما الشاشة تتفتح. */
    private fun reload() {
        rows = try {
            SkillCatalog.forContext(act).rows()
        } catch (_: Throwable) {
            emptyList()
        }
        enabled = store.enabled()
        paint()
    }

    override fun resume() {
        reload()
    }

    private fun categories(): List<String> {
        val cats = LinkedHashSet<String>()
        cats.add(SkillsText.ALL)
        for (r in rows) if (r.cat.isNotBlank()) cats.add(r.cat)
        cats.add(SkillsText.MINE)
        return cats.toList()
    }

    private fun paint() {
        paintChips()
        list.removeAllViews()
        if (message.isNotBlank()) addNote(message, TXT)
        if (rows.isEmpty()) {
            addNote(SkillsText.emptyCatalog(), DIM)
            return
        }
        val q = search.text?.toString()?.trim() ?: ""
        if (cat == SkillsText.MINE) {
            paintCustom()
        } else {
            var shown = 0
            for (r in rows) {
                if (cat != SkillsText.ALL && r.cat != cat) continue
                if (q.isNotEmpty() && !(r.name.contains(q) || r.whenLine.contains(q))) continue
                addRow(r)
                shown++
            }
            if (shown == 0) addNote(SkillsText.emptyFilter(), DIM)
        }
        val on = rows.count { SkillsFlags.isOn(enabled, it.id) }
        note.text = SkillsText.countLine(on, rows.size)
        val truth = if (store.imported()) SkillsText.importedNote() else SkillsText.defaultNote()
        if (message.isBlank()) addNote(truth, DIM)
    }

    private fun paintChips() {
        chips.removeAllViews()
        for (c in categories()) {
            val categoryChip = Button(act)
            categoryChip.text = "الكل"
            if (c != SkillsText.ALL) categoryChip.text = c
            if (c == cat) categoryChip.text = "✓ " + categoryChip.text
            categoryChip.textSize = 11f
            categoryChip.setOnClickListener {
                cat = c
                paint()
                scroller.scrollTo(0, 0)
            }
            chips.addView(categoryChip)
        }
    }

    private fun addRow(r: SkillCatalog.Row) {
        val box = LinearLayout(act)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(12), dp(8), dp(12), dp(8))

        val t = TextView(act)
        t.text = r.name
        t.setTextColor(TXT)
        t.textSize = 13.5f
        t.setTypeface(t.typeface, Typeface.BOLD)
        box.addView(t)

        val s = TextView(act)
        s.text = r.whenLine + (if (r.cat.isNotBlank()) "  · " + r.cat else "") +
            (if (r.stale) "  · " + SkillsText.staleTag() else "")
        s.setTextColor(DIM)
        s.textSize = 11.5f
        box.addView(s)

        val toggle = Button(act)
        val on = SkillsFlags.isOn(enabled, r.id)
        toggle.text = "مقفولة"
        if (on) toggle.text = SkillsText.onLabel()
        toggle.textSize = 11f
        toggle.setOnClickListener {
            enabled = store.toggle(r.id)
            message = ""
            paint()
        }
        box.addView(toggle)
        list.addView(box)
    }

    /** مهارات فا = سطور الكتالوج اللي مصدرها «mine»: نفس المصدر اللي الاختيار بيقرا منه. */
    private fun paintCustom() {
        val mine = rows.filter { it.source == "mine" }
        if (mine.isEmpty()) {
            addNote(SkillsText.emptyCustom(), DIM)
            paintAddForm()
            return
        }
        for (c in mine) {
            val box = LinearLayout(act)
            box.orientation = LinearLayout.VERTICAL
            box.setPadding(dp(12), dp(8), dp(12), dp(8))
            val t = TextView(act)
            t.text = c.name
            t.setTextColor(TXT)
            t.textSize = 13.5f
            box.addView(t)
            val del = Button(act)
            del.text = "امسح"
            if (confirm.armed(c.id, now())) del.text = SkillsText.armedLabel()
            del.textSize = 11f
            del.setOnClickListener {
                if (!confirm.armed(c.id, now())) {
                    confirm.arm(c.id, now())
                    paint()
                } else {
                    confirm.clear()
                    store.removeCustom(c.id)
                    enabled = store.enabled()
                    reload()
                }
            }
            box.addView(del)
            list.addView(box)
        }
        paintAddForm()
    }

    /** إضافة مهارة: اسم وسطر «امتى وبتعمل إيه»، والمفاتيح بتتظبط من المخزن. */
    private fun paintAddForm() {
        val box = LinearLayout(act)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(12), dp(10), dp(12), dp(10))
        val head = TextView(act)
        head.text = SkillsText.customHeader()
        head.setTextColor(TXT)
        head.textSize = 13f
        box.addView(head)

        val name = EditText(act)
        name.hint = SkillsText.nameHint()
        name.textSize = 13f
        name.setSingleLine(true)
        box.addView(name)

        val whenField = EditText(act)
        whenField.hint = SkillsText.whenHint()
        whenField.textSize = 13f
        box.addView(whenField)

        val text = EditText(act)
        text.hint = SkillsText.textHint()
        text.textSize = 13f
        box.addView(text)

        val add = Button(act)
        add.text = "أضف"
        add.textSize = 12f
        add.setOnClickListener {
            val (ok, msg) = store.addCustom(
                name.text?.toString() ?: "",
                whenField.text?.toString() ?: "",
                text.text?.toString() ?: "",
            )
            message = msg
            if (ok) {
                name.setText("")
                whenField.setText("")
                text.setText("")
                enabled = store.enabled()
                /* الكتالوج بيتقرا تاني عشان المهارة الجديدة تبان من نفس المصدر. */
                reload()
                return@setOnClickListener
            }
            paint()
        }
        box.addView(add)
        list.addView(box)
    }

    private fun addNote(text: String, color: Int) {
        val v = TextView(act)
        v.text = text
        v.setTextColor(color)
        v.textSize = 12f
        v.setPadding(dp(12), dp(6), dp(12), dp(6))
        list.addView(v)
    }

    private fun now(): Long = System.currentTimeMillis()

    private fun dp(v: Int): Int = Math.round(v * act.resources.displayMetrics.density)

    private companion object {
        val BG = 0xFF0B1020.toInt()
        val TXT = 0xFFE3E3E3.toInt()
        val DIM = 0xFF9AA0A6.toInt()
    }
}
