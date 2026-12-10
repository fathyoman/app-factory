package com.builder.htmlapp.sufi

import android.database.sqlite.SQLiteDatabase

/**
 * واجهة بحث فهرس كتب التصوف (sufi_corpus.db).
 *
 * هذا الملف نسخة كوتلن من منطق search.py نفسه: التطبيع، والتجذيع الخفيف، وبناء
 * تعبير MATCH، والتعرف على اسم الكتاب داخل السؤال، ووضع التصفح. أي اختلاف بين
 * الاثنين يجعل نتيجة الهاتف تختلف عن نتيجة الاختبار، فعدّل الاثنين معاً.
 */
object NawahSufiIndex {

    private val TASHKEEL = Regex("[\\u0610-\\u061A\\u064B-\\u065F\\u0670\\u06D6-\\u06ED]")
    private val NOT_INDEXED = Regex("[^\\u0621-\\u064A0-9a-zA-Z]+")
    private val SPACES = Regex("\\s+")

    private val STOPWORDS = setOf(
        "من", "في", "علي", "الي", "عن", "ان", "انه", "انها", "ما", "لا", "هو", "هي",
        "هم", "كان", "كانت", "قال", "قالت", "قد", "ثم", "او", "ام", "بل", "هذا",
        "هذه", "ذلك", "تلك", "التي", "الذي", "الذين", "و", "يا", "به", "له", "منه",
        "فيه", "فيها", "بها", "بهم", "مع", "كل", "بعض", "غير", "بين", "حتي", "اذا",
        "كانوا", "وقال", "وهو", "وهي", "وما", "ومن", "وفي", "وعن", "وعلي", "والي",
        "ولا", "كذلك", "لكن", "لقد", "هنا", "هناك", "عند", "حيث", "كيف", "لم", "لن",
        "سوي", "اي", "ايها", "الان", "وقد", "وكان", "ولم", "فان", "كانا"
    )

    private val PREFIXES = listOf("وال", "بال", "كال", "فال", "ال", "و", "ف", "ب", "ك", "ل")
    private val SUFFIXES = listOf("هما", "كما", "هم", "هن", "كم", "نا", "ها", "ات", "ون", "ين", "ان", "ه", "ي")

    /**
     * صورة البحث: بلا تشكيل ولا ترقيم، بألف وياء وتاء موحّدة (مثل normalize_index في بايثون).
     *
     * فجوة معروفة، مسجّلة هنا عمداً ولم تُصلَح بعد: الأرقام الهندية (٠١٢٣٤٥٦٧٨٩) لا تُحوَّل إلى
     * أرقام لاتينية، فسنة مكتوبة ١٤٣٠ لا تُطبَّع مثل 1430. أي إصلاح لازم يتم في الاثنين معاً،
     * بايثون وكوتلن، وإلا اختلفت نتيجة الهاتف عن نتيجة البناء.
     */
    fun normalize(input: String): String {
        var s = TASHKEEL.replace(input, "").replace("\u0640", "")
        s = s.replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ٱ', 'ا')
        s = s.replace('ى', 'ي').replace('ة', 'ه').replace('ؤ', 'و').replace('ئ', 'ي')
        s = NOT_INDEXED.replace(s, " ")
        return SPACES.replace(s, " ").trim()
    }

    /** تجذيع خفيف (Light10 مبسّط) — مطابق لدالة stem() في بايثون. */
    fun stem(token: String): String {
        var t = token
        if (t.length <= 3 || STOPWORDS.contains(t)) return t
        for (p in PREFIXES) {
            if (t.startsWith(p) && t.length - p.length >= 3) {
                if (p.length == 1 && t.length < 5) continue
                t = t.substring(p.length)
                break
            }
        }
        for (suf in SUFFIXES) {
            if (t.endsWith(suf) && t.length - suf.length >= 3) {
                t = t.substring(0, t.length - suf.length)
                break
            }
        }
        return t
    }

    /**
     * يبني تعبير FTS5 MATCH.
     *
     * كل كلمة تُطلب في النص المجذَّع أو في عنوان الباب أو في النص نفسه. هذا هو
     * الإصلاح: قبل ذلك كانت الكلمات تُطلب في body_norm و stem_norm فقط، فكان
     * سؤال يذكر عنوان باب أو اسم كتاب يرجع فارغاً. لا يحتاج أي تغيير في الفهرس.
     */
    fun matchQuery(query: String, phrase: Boolean = false): String? {
        val norm = normalize(query)
        if (norm.isEmpty()) return null
        if (phrase) {
            return "(body_norm : \"$norm\" OR heading_norm : \"$norm\" OR book_norm : \"$norm\")"
        }
        val terms = norm.split(" ").filter { it.isNotEmpty() }.map { w ->
            if (w in STOPWORDS || w.length <= 2) {
                "(body_norm : \"$w\" OR heading_norm : \"$w\")"
            } else {
                val st = stem(w)
                "(stem_norm : (\"$st\" OR \"$st\"*) OR heading_norm : (\"$st\" OR \"$st*\") OR body_norm : \"$w\")"
            }
        }
        if (terms.isEmpty()) return null
        return terms.joinToString(" AND ")
    }

    private data class BookKey(
        val id: Long,
        val tokens: Set<String>,
        val stems: Set<String>,
        val shortNorm: String
    )

    private fun bookIndex(db: SQLiteDatabase): List<BookKey> {
        val out = ArrayList<BookKey>()
        db.rawQuery("SELECT id, short_title, title, author FROM books", null).use { c ->
            while (c.moveToNext()) {
                val short = c.getString(1) ?: ""
                val title = if (c.isNull(2)) "" else c.getString(2)
                val author = if (c.isNull(3)) "" else c.getString(3)
                val key = normalize(
                    listOf(short, title, author).filter { it.isNotEmpty() }.joinToString(" ")
                )
                val toks = key.split(" ").filter { it.isNotEmpty() }.toSet()
                out.add(BookKey(c.getLong(0), toks, toks.map { stem(it) }.toSet(), normalize(short)))
            }
        }
        return out
    }

    /**
     * هل الاستعلام يسمّي كتاباً؟ يقرأ جدول books فقط ولا يلمس الفهرس.
     * يرجع (معرّفات الكتب، الكلمات الباقية بعد اسم الكتاب).
     */
    fun resolveBooks(db: SQLiteDatabase, query: String): Pair<List<Long>, List<String>> {
        val qn = normalize(query)
        val qt = qn.split(" ").filter { it.isNotEmpty() }
        if (qt.isEmpty()) return Pair(emptyList(), emptyList())
        val covs = ArrayList<Int>()
        val books = bookIndex(db)
        for (b in books) {
            val cov = qt.count { it in b.tokens || b.stems.contains(stem(it)) }
            if (qt.size == 1) {
                val single = cov == 1 && (qn == b.shortNorm || b.tokens.contains(qn))
                covs.add(if (single) 1 else 0)
                continue
            }
            val need = maxOf(2, (qt.size * 3 + 4) / 5)   // ٦٠٪ من كلمات السؤال على الأقل
            covs.add(if (cov >= need) cov else 0)
        }
        var best = 0
        for (c in covs) if (c > best) best = c
        if (best == 0) return Pair(emptyList(), qt)
        val chosen = ArrayList<BookKey>()
        for (i in books.indices) if (covs[i] == best) chosen.add(books[i])
        val consumed = HashSet<String>()
        for (b in chosen) {
            for (t in qt) if (t in b.tokens || b.stems.contains(stem(t))) consumed.add(t)
        }
        return Pair(chosen.map { it.id }, qt.filter { !consumed.contains(it) })
    }

    data class Hit(
        val book: String,
        val author: String?,
        val heading: String?,
        val passageOrd: Int,
        val headingOrd: Int?,
        val chunkStart: Int,
        val chunkEnd: Int,
        val text: String,
        val score: Double
    )

    /** kind = "search" عادي، أو "browse" أي أن السؤال سمّى كتاباً فتُعرض مقاطعه. */
    data class SearchResult(val kind: String, val hits: List<Hit>)

    private const val COLUMNS =
        "SELECT b.short_title, b.author, p.heading, p.ord, p.heading_ord, " +
            "p.chunk_start, p.chunk_end, p.text "

    private fun queryRows(db: SQLiteDatabase, sql: String, args: Array<String>): List<Hit> {
        val out = ArrayList<Hit>()
        db.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                out.add(
                    Hit(
                        book = c.getString(0),
                        author = if (c.isNull(1)) null else c.getString(1),
                        heading = if (c.isNull(2)) null else c.getString(2),
                        passageOrd = c.getInt(3),
                        headingOrd = if (c.isNull(4)) null else c.getInt(4),
                        chunkStart = c.getInt(5),
                        chunkEnd = c.getInt(6),
                        text = c.getString(7),
                        score = if (c.columnCount > 8) c.getDouble(8) else 0.0
                    )
                )
            }
        }
        return out
    }

    fun search(
        db: SQLiteDatabase,
        query: String,
        limit: Int = 5,
        phrase: Boolean = false,
        bookFilter: String? = null
    ): SearchResult {
        val (ids, remaining) = resolveBooks(db, query)

        // اسم كتاب بلا كلمة موضوع: اعرض مقاطع الكتاب نفسه بدل نتيجة فارغة.
        // الترتيب بـ id لأن الباني يُدخل المقاطع كتاباً بعد كتاب، فترتيب id هو
        // ترتيب المقاطع نفسه، وهو أسرع من فرز (book_id, ord).
        if (ids.isNotEmpty() && remaining.isEmpty()) {
            val sql = COLUMNS + ", 0.0 AS score " +
                "FROM passages p JOIN books b ON b.id = p.book_id " +
                "WHERE p.book_id IN (" + ids.joinToString(",") + ") " +
                "ORDER BY p.id LIMIT ?"
            return SearchResult("browse", queryRows(db, sql, arrayOf(limit.toString())))
        }

        val effective = if (ids.isNotEmpty()) remaining.joinToString(" ") else query
        val match = matchQuery(effective, phrase) ?: return SearchResult("search", emptyList())
        var sql = COLUMNS +
            ", bm25(passages_fts, 1.0, 1.5, 2.0, 0.4) AS score " +
            "FROM passages_fts f JOIN passages p ON p.id = f.rowid " +
            "JOIN books b ON b.id = p.book_id WHERE passages_fts MATCH ?"
        if (ids.isNotEmpty()) sql += " AND p.book_id IN (" + ids.joinToString(",") + ")"
        if (bookFilter != null && bookFilter.isNotEmpty()) {
            sql += " AND b.short_title LIKE '%" + bookFilter.replace("'", "''") + "%'"
        }
        sql += " ORDER BY score LIMIT ?"
        return SearchResult("search", queryRows(db, sql, arrayOf(match, limit.toString())))
    }

    /** سطر الاقتباس كما يُعرض للقارئ: بلا رقم صفحة، فالملفات لا تحمله. */
    fun citation(hit: Hit): String {
        val author = hit.author ?: "مؤلف غير محدد"
        val head = hit.heading?.let { " | العنوان: $it" } ?: ""
        return "${hit.book} — $author$head — المقطع ${hit.chunkStart}-${hit.chunkEnd} " +
            "(رقم ${hit.passageOrd} في الكتاب)"
    }
}
