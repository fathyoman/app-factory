package com.builder.htmlapp.nativeui

import android.app.Activity
import android.graphics.Typeface
import android.text.Editable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.BackgroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.builder.htmlapp.sufi.SufiPackInstaller
import com.builder.htmlapp.sufi.SufiReader
import org.json.JSONObject

/**
 * مصدر الكتب. الشاشة بتقرا منه بس، عشان التست يشغّلها بمصدر مزيف على الكمبيوتر من غير جهاز.
 */
interface BookSource {
    fun booksJson(): String
    fun bookJson(id: Long, fromOrd: Int, limit: Int): String
    fun findJson(id: Long, query: String, limit: Int): String
    /** حالة تجهيز الحزمة: (state، النسبة). */
    fun packStatus(): Pair<String, Int>
}

/**
 * القراءة من القارئ اللي على الجهاز مباشرة — نفس [SufiReader] اللي الصفحة كانت بتناديه عن طريق
 * جسر الجافاسكريبت. مفيش جسر في النص: الشاشة دي كوتلن بتنادي كوتلن.
 */
class AndroidBookSource(private val act: Activity) : BookSource {
    override fun booksJson(): String = SufiReader.booksJson(act)
    override fun bookJson(id: Long, fromOrd: Int, limit: Int): String = SufiReader.bookJson(act, id, fromOrd, limit)
    override fun findJson(id: Long, query: String, limit: Int): String = SufiReader.findJson(act, id, query, limit)
    override fun packStatus(): Pair<String, Int> = try {
        val o = JSONObject(SufiPackInstaller.statusJson(act))
        o.optString("state") to o.optInt("pct")
    } catch (_: Throwable) {
        "" to 0
    }
}

/**
 * المكتبة كشاشة أصلية: قايمة الكتب، صفحة من الكتاب، وبحث جوه الكتاب.
 *
 * ليه الشاشة دي موجودة: القارئ كان في الصفحة، والكتب هي أول حاجة فا بيسأل منها. الشاشة بتعمل
 * نفس اللي `bkList`/`bkOpen`/`bkFind` كانوا بيعملوه في الصفحة — نفس التطبيع، نفس الصفحات
 * (١٢ مقطع)، نفس البحث جوه الكتاب — بس بالكوتلن، فبتفضل شغالة لو الصفحة اتشالت.
 *
 * اللي مش هنا بقصد: التظليل بيتعمل بـ[SpannableString] مش HTML، فمفيش HTML بيتكتب من نص الكتاب.
 */
class LibraryScreen(
    private val act: Activity,
    private val host: NativeShellActivity.Host,
    private val source: BookSource = AndroidBookSource(act),
) : NativeShellActivity.Screen {

    override val title: String get() = if (cur == null) LIST_TITLE else (cur?.title?.ifBlank { "كتاب" } ?: LIST_TITLE)
    override val view: View

    private lateinit var search: EditText
    private lateinit var note: TextView
    private lateinit var column: LinearLayout
    private lateinit var scroller: ScrollView

    private var library: Library? = null
    private var cur: Book? = null
    private var nextOrd: Int? = null
    private var hitOrd: Int? = null
    private var busy = false
    /** آخر عنوان قسم اتكتب، عشان عنوان واحد مايتكررش مع كل مقطع ولا مع «كمّل القراءة». */
    private var lastHeading: String? = null

    init {
        view = build()
        refresh()
    }

    private fun build(): View {
        val root = LinearLayout(act)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(BG)
        root.layoutDirection = View.LAYOUT_DIRECTION_RTL

        search = EditText(act)
        search.hint = SEARCH_LIST
        search.textSize = 13f
        search.setSingleLine(true)
        search.imeOptions = EditorInfo.IME_ACTION_SEARCH
        search.setPadding(dp(12), dp(6), dp(12), dp(6))
        search.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                if (cur == null) renderList() else find()
                true
            } else {
                false
            }
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            /* في القايمة الفلتر بيحصل وانت بتكتب زي الصفحة. جوه الكتاب البحث بيبقى بالEnter،
               عشان كل حرف مايعملش بحث في الفهرس. */
            override fun afterTextChanged(s: Editable?) {
                if (cur == null) renderList()
            }
        })
        root.addView(search, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        note = TextView(act)
        note.setTextColor(DIM)
        note.textSize = 11.5f
        note.setPadding(dp(12), 0, dp(12), dp(4))
        root.addView(note)

        column = LinearLayout(act)
        column.orientation = LinearLayout.VERTICAL
        scroller = ScrollView(act)
        scroller.addView(column, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(scroller, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return root
    }

    /* ===== القايمة ===== */

    /** قراية المكتبة من جديد. بتتنادى أول ما الشاشة تتبني وبعد الرجوع من كتاب. */
    private fun refresh() {
        library = BookData.parseLibrary(source.booksJson())
        renderList()
    }

    private fun renderList() {
        column.removeAllViews()
        search.hint = SEARCH_LIST
        val lib = library
        if (lib == null || !lib.ready) {
            val (state, pct) = source.packStatus()
            note.text = ""
            addNote(BookData.notReadyNote(BookData.packNote(state, pct)))
            return
        }
        if (lib.books.isEmpty()) {
            note.text = ""
            addNote(BookData.emptyNote())
            return
        }
        val q = search.text?.toString() ?: ""
        val shown = BookData.filter(lib.books, q)
        note.text = ""
        for (b in shown) addBookRow(b)
        addNote(BookData.listNote(shown.size, q))
    }

    private fun addBookRow(b: Book) {
        val row = LinearLayout(act)
        row.orientation = LinearLayout.VERTICAL
        row.setPadding(dp(14), dp(10), dp(14), dp(10))
        row.isClickable = true
        row.setOnClickListener { open(b.id, 0, "") }

        val t = TextView(act)
        t.text = b.title
        t.setTextColor(TXT)
        t.textSize = 14f
        t.setTypeface(t.typeface, Typeface.BOLD)
        row.addView(t)

        val s = TextView(act)
        s.text = BookData.rowSubtitle(b)
        s.setTextColor(DIM)
        s.textSize = 11.5f
        row.addView(s)

        val n = TextView(act)
        n.text = BookData.passagesNote(b.passages)
        n.setTextColor(DIM)
        n.textSize = 11f
        row.addView(n)
        column.addView(row)
    }

    /* ===== كتاب ===== */

    /** فتح كتاب من أوله، أو من مقطع معيّن (نتيجة بحث)، أو بنتيجة بحث عشان تتظلل. */
    private fun open(id: Long, fromOrd: Int, query: String) {
        if (busy) return
        busy = true
        val page = BookData.parsePage(source.bookJson(id, fromOrd, PAGE))
        busy = false
        if (!page.ready || page.book == null) {
            column.removeAllViews()
            val (state, pct) = source.packStatus()
            addNote(BookData.openFailedNote(BookData.packNote(state, pct)))
            return
        }
        cur = page.book
        nextOrd = page.nextOrd
        hitOrd = if (fromOrd > 0) fromOrd else null
        lastHeading = null
        column.removeAllViews()
        search.hint = SEARCH_BOOK
        if (search.text?.toString().isNullOrEmpty()) search.text = ""
        host.setTitle(title)
        addPassages(page.items)
        addPageFooter()
        if (!search.text.isNullOrBlank()) find()
        scroller.scrollTo(0, 0)
        val jump = hitOrd
        if (jump != null) {
            /* سكرول بعد ما الليوت يترسم: قبل كده الارتفاع لسه صفر. */
            scroller.post { scrollToOrd(jump) }
        }
    }

    private fun addPassages(items: List<Passage>) {
        val q = search.text?.toString() ?: ""
        for (p in items) {
            if (p.heading.isNotEmpty() && p.heading != lastHeading) {
                val h = TextView(act)
                h.text = p.heading
                h.setTextColor(0xFF93C5FD.toInt())
                h.textSize = 13f
                h.setTypeface(h.typeface, Typeface.BOLD)
                h.setPadding(dp(14), dp(12), dp(14), dp(2))
                column.addView(h)
                lastHeading = p.heading
            }
            val body = TextView(act)
            body.text = marked(p.text, q)
            body.setTextColor(TXT)
            body.textSize = 13.5f
            body.setLineSpacing(dp(3).toFloat(), 1f)
            body.setPadding(dp(14), dp(6), dp(14), dp(6))
            body.tag = p.ord
            column.addView(body)
        }
    }

    /** زر «كمّل القراءة» أو سطر «آخر الكتاب» — واحد منهم بس، وحسب رد القارئ مش حسب تخمين. */
    private fun addPageFooter() {
        val next = nextOrd
        if (next == null) {
            addNote(BookData.lastPageNote())
            return
        }
        val more = Button(act)
        more.text = MORE
        more.textSize = 13f
        more.setOnClickListener { more() }
        column.addView(more, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun more() {
        val book = cur ?: return
        val from = nextOrd ?: return
        if (busy) return
        busy = true
        val page = BookData.parsePage(source.bookJson(book.id, from, PAGE))
        busy = false
        if (!page.ready) return
        nextOrd = page.nextOrd
        /* الزر بيتشال قبل ما المقاطع الجديدة تتحط، عشان مايفضلش في النص. */
        val footer = column.getChildAt(column.childCount - 1)
        if (footer != null) column.removeViewAt(column.childCount - 1)
        addPassages(page.items)
        addPageFooter()
    }

    /* ===== البحث جوه الكتاب ===== */

    private fun find() {
        val book = cur ?: return
        val q = search.text?.toString()?.trim() ?: ""
        if (q.isEmpty()) {
            note.text = ""
            open(book.id, 0, "")
            return
        }
        val hits = BookData.parseHits(source.findJson(book.id, q, FIND))
        note.text = BookData.hitNote(hits.size, q)
        if (hits.isEmpty()) return
        /* النتائج بتتحط فوق مقاطع الكتاب، زي الصفحة: اللي بيدوّر بيلاقي اللي هو عايزه أول حاجة. */
        val block = LinearLayout(act)
        block.orientation = LinearLayout.VERTICAL
        for (h in hits) {
            val row = LinearLayout(act)
            row.orientation = LinearLayout.VERTICAL
            row.setPadding(dp(14), dp(8), dp(14), dp(8))
            row.isClickable = true
            row.setOnClickListener { jump(h.ord) }
            if (h.heading.isNotEmpty()) {
                val hd = TextView(act)
                hd.text = h.heading
                hd.setTextColor(0xFF93C5FD.toInt())
                hd.textSize = 11.5f
                row.addView(hd)
            }
            val c = TextView(act)
            c.text = context(h.text, q)
            c.setTextColor(TXT)
            c.textSize = 12.5f
            row.addView(c)
            block.addView(row)
        }
        column.addView(block, 0)
        scroller.scrollTo(0, 0)
    }

    /** الروح للمقطع: صفحة من قبله (زي الصفحة: `ord-1`) عشان السطر اللي فيه الكلمة يبان. */
    private fun jump(ord: Int) {
        val book = cur ?: return
        open(book.id, maxOf(0, ord - 1), search.text?.toString() ?: "")
    }

    private fun scrollToOrd(ord: Int) {
        for (i in 0 until column.childCount) {
            val v = column.getChildAt(i) ?: continue
            if ((v.tag as? Int) == ord) {
                scroller.post { scroller.smoothScrollTo(0, v.top) }
                return
            }
        }
    }

    /* ===== التظليل ===== */

    /** نص المقطع وكلمات البحث متظللة — نفس اللي `bkPaint` كان بيعمله، بس من غير HTML. */
    private fun marked(text: String, query: String): CharSequence {
        val spans = BookText.spans(text, query)
        if (spans.isEmpty()) return text
        val s = SpannableString(text)
        for (sp in spans) {
            if (sp.start < 0 || sp.end > text.length || sp.start >= sp.end) continue
            s.setSpan(BackgroundColorSpan(MARK), sp.start, sp.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return s
    }

    /** سطر حوالين أول نتيجة، وفيه «…» لو الكلام مقطوع. */
    private fun context(text: String, query: String): CharSequence {
        val w = BookText.window(text, query)
        val body = StringBuilder()
        if (w.head) body.append("… ")
        val start = body.length
        body.append(w.text)
        if (w.tail) body.append(" …")
        val s = SpannableString(body.toString())
        for (m in w.marks) {
            val a = start + m.start
            val b = start + m.end
            if (a < 0 || b > body.length || a >= b) continue
            s.setSpan(BackgroundColorSpan(MARK), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return s
    }

    /* ===== الشل ===== */

    /** الرجوع من كتاب بيرجّع للقايمة، والرجوع من القايمة بيسيب الشل يقرر. */
    override fun onBack(): Boolean {
        if (cur == null) return false
        cur = null
        nextOrd = null
        hitOrd = null
        lastHeading = null
        note.text = ""
        search.text = ""
        host.setTitle(LIST_TITLE)
        refresh()
        return true
    }

    private fun addNote(text: String) {
        val v = TextView(act)
        v.text = text
        v.setTextColor(DIM)
        v.textSize = 12f
        v.gravity = Gravity.START
        v.setPadding(dp(14), dp(10), dp(14), dp(10))
        column.addView(v)
    }

    private fun dp(v: Int): Int = Math.round(v * act.resources.displayMetrics.density)

    private companion object {
        const val LIST_TITLE = "المكتبة"
        const val SEARCH_LIST = "دوّر باسم الكتاب أو المؤلف"
        const val SEARCH_BOOK = "دوّر جوه الكتاب"
        const val MORE = "كمّل القراءة"
        /** نفس حجم الصفحة: ١٢ مقطع، و٤٠ نتيجة بحث. */
        const val PAGE = 12
        const val FIND = 40
        val BG = 0xFF0B1020.toInt()
        val TXT = 0xFFE3E3E3.toInt()
        val DIM = 0xFF9AA0A6.toInt()
        val MARK = 0xFF1E3A8A.toInt()
    }
}
