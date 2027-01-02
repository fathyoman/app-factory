package com.builder.htmlapp.nativeui

import org.json.JSONArray
import org.json.JSONObject

/**
 * قراءة ردود قارئ الكتب وتحويلها لصفوف الشاشة — من غير أندرويد، عشان التست يقيسها على الكمبيوتر.
 *
 * الردود دي بتيجي من [com.builder.htmlapp.sufi.SufiReader]، والصفحة كانت بتقراها بالجافاسكريبت.
 * كل حقل بيتقري بنفس اسمه اللي في الرد: `null` في author أو death معناه «مش موجود»، ومش معناه
 * النص «null» — وده اللي كان بيطلع في القايمة لو حد قرا الرد بالطريقة السهلة.
 */
data class Book(
    val id: Long,
    val title: String,
    val author: String,
    val death: String,
    val full: String,
    val passages: Int,
)

data class Library(val ready: Boolean, val books: List<Book>)

/** مقطع واحد من الكتاب: رقمه في الكتاب (ord)، والعنوان اللي هو تحته، ونصه. */
data class Passage(val ord: Int, val heading: String, val text: String)

/**
 * صفحة من الكتاب. [nextOrd] فاضي معناه آخر الكتاب — وده اللي بيقفل زر «كمّل القراءة»،
 * فمفيش زر بيدوس ومفيش حاجة بتحصل.
 */
data class BookPage(val ready: Boolean, val book: Book?, val items: List<Passage>, val nextOrd: Int?)

data class Hit(val ord: Int, val heading: String, val text: String)

object BookData {

    private fun text(o: JSONObject, key: String): String = if (o.isNull(key)) "" else o.optString(key)

    private fun book(o: JSONObject): Book = Book(
        id = o.optLong("id"),
        title = text(o, "title"),
        author = text(o, "author"),
        death = if (o.isNull("death")) "" else o.optInt("death").toString(),
        full = text(o, "full"),
        passages = o.optInt("passages"),
    )

    fun parseLibrary(json: String?): Library {
        val root = try {
            if (json.isNullOrBlank()) null else JSONObject(json)
        } catch (_: Throwable) {
            null
        } ?: return Library(false, emptyList())
        if (!root.optBoolean("ready")) return Library(false, emptyList())
        val arr: JSONArray = root.optJSONArray("books") ?: return Library(true, emptyList())
        val out = ArrayList<Book>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(book(o))
        }
        return Library(true, out)
    }

    fun parsePage(json: String?): BookPage {
        val root = try {
            if (json.isNullOrBlank()) null else JSONObject(json)
        } catch (_: Throwable) {
            null
        } ?: return BookPage(false, null, emptyList(), null)
        if (!root.optBoolean("ready")) return BookPage(false, null, emptyList(), null)
        val b = root.optJSONObject("book")?.let { book(it) }
        val arr = root.optJSONArray("items") ?: JSONArray()
        val items = ArrayList<Passage>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            items.add(Passage(o.optInt("ord"), text(o, "heading"), text(o, "text")))
        }
        val next = if (root.isNull("nextOrd")) null else root.optInt("nextOrd")
        return BookPage(true, b, items, next)
    }

    fun parseHits(json: String?): List<Hit> {
        val root = try {
            if (json.isNullOrBlank()) null else JSONObject(json)
        } catch (_: Throwable) {
            null
        } ?: return emptyList()
        val arr = root.optJSONArray("hits") ?: return emptyList()
        val out = ArrayList<Hit>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(Hit(o.optInt("ord"), text(o, "heading"), text(o, "text")))
        }
        return out
    }

    /**
     * فلتر القايمة: الاسم أو المؤلف أو الاسم الكامل. نفس الحقول اللي الصفحة بتفلتر بيها،
     * بنفس التطبيع — فلو البحث في الصفحة لقى كتاب، هنا كمان بيلاقيه.
     */
    fun filter(books: List<Book>, query: String): List<Book> {
        val q = BookText.norm(query.trim())
        if (q.isEmpty()) return books
        return books.filter { BookText.norm(it.title + " " + it.full + " " + it.author).contains(q) }
    }

    /** سطر تحت القايمة: كام كتاب، وبعدهم إيه اللي يتعمل. */
    fun listNote(shown: Int, query: String): String =
        "$shown كتاب" + (if (query.trim().isEmpty()) " في مكتبتك" else "") +
            ". دوس على أي كتاب تقراه، وفيه بحث جوه الكتاب نفسه."

    /**
     * حالة تجهيز الحزمة: لو الكتب لسه بتتجهز، الشاشة بتقول كده بنسبتها بدل ما تقول «مفيش كتب»
     * — والفرق بينهم كبير: واحدة معناها استنى، والتانية معناها مفيش.
     */
    fun packNote(state: String, pct: Int): String {
        if (state.isBlank() || state == "ready") return ""
        val p = pct.coerceIn(0, 100)
        return "الكتب لسه بتتجهز على الموبايل" + (if (p > 0) " — $p%" else "") +
            ". أول مرة بتنزل مرة واحدة وبعدها بتفضل."
    }

    /** لو القارئ مش جاهز ومفيش حالة حزمة: السطر اللي بيقوله. */
    fun notReadyNote(pack: String): String = pack.ifBlank { "مكتبة الكتب مش جاهزة على الموبايل لسه." }

    fun emptyNote(): String = "مفيش كتب في المكتبة."

    fun openFailedNote(pack: String): String = pack.ifBlank { "مش قادر أفتح الكتاب ده." }

    /** تحت اسم الكتاب: المؤلف، وسنة الوفاة الهجرية لو موجودة. */
    fun rowSubtitle(b: Book): String = b.author + (if (b.death.isBlank()) "" else " — ت ${b.death}هـ")

    fun passagesNote(count: Int): String = "$count مقطع"

    fun hitNote(count: Int, query: String): String =
        if (count == 0) "مفيش نتيجة لـ«${query.trim()}» جوه الكتاب ده."
        else "$count نتيجة جوه الكتاب — دوس على أي واحدة تروح لمكانها."

    fun lastPageNote(): String = "آخر الكتاب."
}
