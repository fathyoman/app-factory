package com.builder.htmlapp.nativeui

import android.app.Activity
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.builder.htmlapp.NovaMemory
import com.builder.htmlapp.engine.PersonalMemory
import com.builder.htmlapp.localbrain.Facts
import com.builder.htmlapp.localbrain.SqliteMemoryStore

/**
 * شاشة الذاكرة: الحقائق اللي نوفا فاكراها عن فا، وإضافة وتأكيد ومسح.
 *
 * ليه الشاشة دي: كل ده كان جوه الصفحة، والذاكرة الحقيقية على الجهاز ([NovaMemory] فوق
 * `nova-memory.enc` المشفّر) مكانش ليها واجهة أصلية. الشاشة بتقرا نفس المخزن اللي البرومبت بيقرا
 * منه، فالحاجة اللي بتتشال من هنا بتختفي من البرومبت فورًا — مفيش نسخة تانية.
 *
 * اللي بيتقال هنا هو رد المخزن بالحرف: لو المفتاح مش موجود، الشاشة بتقول كده بدل ما تقول «فاضي».
 */
class MemoryScreen(
    private val act: Activity,
    private val host: NativeShellActivity.Host,
) : NativeShellActivity.Screen {

    override val title: String get() = "الذاكرة"
    override val view: View

    private lateinit var rows: LinearLayout
    private lateinit var note: TextView
    private lateinit var input: EditText
    private var kind: PersonalMemory.Kind = PersonalMemory.Kind.PREFERENCE
    private var message: String = ""
    private val confirm = DeleteConfirm()
    private val clearConfirm = DeleteConfirm()

    init {
        view = build()
        render()
    }

    private fun build(): View {
        val root = LinearLayout(act)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(BG)
        root.layoutDirection = View.LAYOUT_DIRECTION_RTL

        note = TextView(act)
        note.setTextColor(DIM)
        note.textSize = 11.5f
        note.setPadding(dp(14), dp(8), dp(14), dp(4))
        root.addView(note)

        rows = LinearLayout(act)
        rows.orientation = LinearLayout.VERTICAL
        val scroll = ScrollView(act)
        scroll.addView(rows, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val add = LinearLayout(act)
        add.orientation = LinearLayout.VERTICAL
        add.setPadding(dp(12), dp(6), dp(12), dp(10))

        val kinds = LinearLayout(act)
        kinds.orientation = LinearLayout.HORIZONTAL
        val pref = Button(act)
        pref.text = "تفضيل"
        if (kind == PersonalMemory.Kind.PREFERENCE) pref.text = "✓ تفضيل"
        pref.textSize = 11f
        pref.setOnClickListener {
            kind = PersonalMemory.Kind.PREFERENCE
            render()
        }
        kinds.addView(pref)

        val task = Button(act)
        task.text = "مهمة"
        if (kind == PersonalMemory.Kind.TASK) task.text = "✓ مهمة"
        task.textSize = 11f
        task.setOnClickListener {
            kind = PersonalMemory.Kind.TASK
            render()
        }
        kinds.addView(task)

        val lesson = Button(act)
        lesson.text = "درس"
        if (kind == PersonalMemory.Kind.LESSON) lesson.text = "✓ درس"
        lesson.textSize = 11f
        lesson.setOnClickListener {
            kind = PersonalMemory.Kind.LESSON
            render()
        }
        kinds.addView(lesson)
        add.addView(kinds)

        input = EditText(act)
        input.hint = MemoryText.addHint()
        input.textSize = 13f
        input.setSingleLine(true)
        input.inputType = InputType.TYPE_CLASS_TEXT
        add.addView(input)

        val bar = LinearLayout(act)
        bar.orientation = LinearLayout.HORIZONTAL
        val addBtn = Button(act)
        addBtn.text = "أضف"
        addBtn.textSize = 12f
        addBtn.setOnClickListener { addFact() }
        bar.addView(addBtn)

        val clearBtn = Button(act)
        clearBtn.text = "امسح كل الذاكرة"
        if (clearConfirm.armed("all", now())) clearBtn.text = MemoryText.clearArmedLabel()
        clearBtn.textSize = 12f
        clearBtn.setOnClickListener { clearAll() }
        bar.addView(clearBtn)
        add.addView(bar)
        root.addView(add, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return root
    }

    private fun entries(): List<PersonalMemory.Entry> = try {
        NovaMemory.entries(act)
    } catch (_: Throwable) {
        emptyList()
    }

    private fun render() {
        val list = entries()
        rows.removeAllViews()
        if (message.isNotBlank()) {
            val m = TextView(act)
            m.text = message
            m.setTextColor(TXT)
            m.textSize = 12f
            m.setPadding(dp(14), dp(6), dp(14), dp(4))
            rows.addView(m)
        }
        if (list.isEmpty()) {
            val v = TextView(act)
            /* لو المفتاح مش موجود المخزن بيرجّع فاضي — الشاشة بتفرّق بين «مفيش مفتاح» و«مفيش حاجات». */
            v.text = if (NovaMemory.available(act)) MemoryText.emptyNote() else MemoryText.offNote()
            v.setTextColor(DIM)
            v.textSize = 12f
            v.setPadding(dp(14), dp(10), dp(14), dp(10))
            rows.addView(v)
        }
        for (e in list) addRow(e)
        note.text = MemoryText.countNote(list.size, list.count { !it.confirmed })
        addRecallFacts()
    }

    private fun addRow(e: PersonalMemory.Entry) {
        val box = LinearLayout(act)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(14), dp(8), dp(14), dp(8))

        val t = TextView(act)
        t.text = MemoryText.line(e)
        t.setTextColor(TXT)
        t.textSize = 13f
        box.addView(t)

        val bar = LinearLayout(act)
        bar.orientation = LinearLayout.HORIZONTAL
        if (!e.confirmed) {
            val ok = Button(act)
            ok.text = "أكّد"
            ok.textSize = 11f
            ok.setOnClickListener { apply(MemoryText.confirmCommand(e.id)) }
            bar.addView(ok)
        }
        val del = Button(act)
        val key = "m" + e.id
        del.text = "امسح"
        if (confirm.armed(key, now())) del.text = MemoryText.clearArmedLabel()
        del.textSize = 11f
        del.setOnClickListener {
            if (!confirm.armed(key, now())) {
                confirm.arm(key, now())
                render()
            } else {
                confirm.clear()
                apply(MemoryText.deleteCommand(e.id))
            }
        }
        bar.addView(del)
        box.addView(bar)
        rows.addView(box)
    }

    /**
     * فهرس الاسترجاع: حقائق قاعدة الاسترجاع اللي الصفحة كانت بتعرضها تحت «حقائق محفوظة».
     * للقراية بس — الإضافة والمسح من مكانهم (الأوامر والمهارات) لحد ما يبقى ليها واجهة كاملة،
     * وأي حال، الشاشة ما بتكتبش في قاعدة مش بتاعتها.
     */
    private fun addRecallFacts() {
        val facts = try {
            SqliteMemoryStore(act.applicationContext).activeFacts(50)
        } catch (_: Throwable) {
            emptyList<Facts.Fact>()
        }
        val h = TextView(act)
        h.text = MemoryText.recallHeader()
        h.setTextColor(DIM)
        h.textSize = 11.5f
        h.setPadding(dp(14), dp(12), dp(14), dp(4))
        rows.addView(h)
        if (facts.isEmpty()) {
            val v = TextView(act)
            v.text = MemoryText.recallEmpty()
            v.setTextColor(DIM)
            v.textSize = 12f
            v.setPadding(dp(14), dp(4), dp(14), dp(10))
            rows.addView(v)
            return
        }
        for (f in facts) {
            val v = TextView(act)
            v.text = MemoryText.factLine(f.key, f.value)
            v.setTextColor(TXT)
            v.textSize = 12f
            v.setPadding(dp(14), dp(2), dp(14), dp(2))
            rows.addView(v)
        }
    }

    private fun addFact() {
        val text = input.text?.toString()?.trim() ?: ""
        if (text.isEmpty()) return
        val out = apply(MemoryText.addCommand(kind, text))
        if (out) input.setText("")
    }

    private fun clearAll() {
        if (!clearConfirm.armed("all", now())) {
            clearConfirm.arm("all", now())
            render()
            return
        }
        clearConfirm.clear()
        apply(MemoryText.clearCommand())
    }

    /** كل أمر بيروح للمخزن وبيرجّع رده زي ما هو. true لو اتنفّذ. */
    private fun apply(command: String): Boolean {
        message = try {
            NovaMemory.handle(act, command).ifBlank { "تمام." }
        } catch (t: Throwable) {
            "فشل: " + (t.message ?: t.javaClass.simpleName)
        }
        render()
        return true
    }

    private fun now(): Long = System.currentTimeMillis()

    private fun dp(v: Int): Int = Math.round(v * act.resources.displayMetrics.density)

    private companion object {
        val BG = 0xFF0B1020.toInt()
        val TXT = 0xFFE3E3E3.toInt()
        val DIM = 0xFF9AA0A6.toInt()
    }
}
