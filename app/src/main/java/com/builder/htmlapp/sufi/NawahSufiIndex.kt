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

    /** The words that carry no question on their own; the scan needs them gone before it ranks. */
    @JvmStatic
    fun isStop(t: String): Boolean = t in STOPWORDS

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
        return allQuery(norm.split(" ").filter { it.isNotEmpty() })
    }

    /**
     * تعبير كلمة واحدة في MATCH: الجذر في النص المجذَّع والعنوان، والكلمة نفسها في النص.
     *
     * النجمة اتشالت (١١ ديسمبر ٢٠٢٦) بعد قياس على ٥٤ سؤال من كتب فتحي: بحث السابقة في FTS5
     * بيفتح مدى كلمات لكل جذر، والاستعلام بقى أسرع (الوسيط ٢.١←١.١ مللي، وأطول سؤال ٥٧←١٧ مللي)
     * والدقة زي ما هي (سؤالين اتلقطوا، واحد ضاع، الصافي +١ من ٤٨). القياس في
     * docs/MEASURED-DATA-PATH.md وأداة القياس في qa/nova-ruler/.
     */
    fun termExpr(w: String): String =
        if (w in STOPWORDS || w.length <= 2) {
            "(body_norm : \"$w\" OR heading_norm : \"$w\")"
        } else {
            val st = stem(w)
            "(stem_norm : \"$st\" OR heading_norm : \"$st\" OR body_norm : \"$w\")"
        }

    /** كم مقطع فيه الكلمة، من الفهرس نفسه. بيحدد مين أندر كلمة في السؤال. */
    fun df(db: SQLiteDatabase, w: String): Int {
        try {
            db.rawQuery(
                "SELECT count(*) FROM passages_fts WHERE passages_fts MATCH ?",
                arrayOf(termExpr(w))
            ).use { c -> return if (c.moveToNext()) c.getInt(0) else 0 }
        } catch (t: Throwable) {
            /* No FTS5 in this SQLite build. Returning 0 here made every word look equally rare, so
               "the rarest word in the question" was whatever came first. Count the same spellings the
               scan looks for instead, so the ranking means what it says. */
            return try {
                val g = SufiScan.groups(listOf(normalize(w)))
                db.rawQuery(
                    "SELECT count(*) FROM passages p WHERE " + SufiScan.clause(g),
                    SufiScan.clauseArgs(g)
                ).use { c -> if (c.moveToNext()) c.getInt(0) else 0 }
            } catch (t2: Throwable) {
                0
            }
        }
    }

    /**
     * أندر كلمات السؤال. التوسيع بـ"أي كلمة" على كل الكلمات كان بيجيب كل حاجة في المكتبة
     * (٣٦ مللي في سؤال من ٧ كلمات)، وعلى ٣ كلمات نادرة بقى ٣-٩ مللي بنفس النتيجة.
     */
    fun rarest(db: SQLiteDatabase, terms: List<String>, k: Int = 3): List<String> =
        if (terms.size <= k) terms else terms.sortedBy { df(db, it) }.take(k)

    /** كل كلمات السؤال مع بعض: أعلى دقة، وأول حاجة بتتجرّب. */
    fun allQuery(terms: List<String>): String? =
        if (terms.isEmpty()) null else terms.joinToString(" AND ") { termExpr(it) }

    /** أي كلمة من السؤال: أوسع، وما ينفعش تترجع نتيجتها من غير فلتر التغطية. */
    fun anyQuery(terms: List<String>): String? =
        if (terms.isEmpty()) null else terms.joinToString(" OR ") { termExpr(it) }

    /**
     * عدد كلمات السؤال اللي موجودة فعلاً في المقطع (نصه أو عنوانه). المقارنة على الجذور في
     * الاتجاهين، لأن النص في القاعدة مشكول ومطبَّع والكلمة في السؤال غالباً بشكل تاني (الصبر/صبر).
     */
    fun coverage(terms: List<String>, text: String?, heading: String?): Int {
        val stems = HashSet<String>()
        for (t in (normalize(text ?: "") + " " + normalize(heading ?: "")).split(" ")) {
            if (t.isNotEmpty()) stems.add(stem(t))
        }
        if (stems.isEmpty()) return 0
        var n = 0
        for (w in terms) if (stems.contains(stem(w))) n++
        return n
    }

    /** ٢ من ٢، ٢ من ٣، ٣ من ٤، ٣ من ٥، ٤ من ٦ — يعني ٦٠٪ بحد أدنى كلمتين. */
    fun needFor(terms: Int): Int = if (terms <= 1) 1 else maxOf(2, (6 * terms + 9) / 10)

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
        val passageId: Long,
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
        "SELECT p.id, b.short_title, b.author, p.heading, p.ord, p.heading_ord, " +
            "p.chunk_start, p.chunk_end, p.text "

    private fun queryRows(db: SQLiteDatabase, sql: String, args: Array<String>): List<Hit> {
        val out = ArrayList<Hit>()
        db.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                out.add(
                    Hit(
                        passageId = c.getLong(0),
                        book = c.getString(1),
                        author = if (c.isNull(2)) null else c.getString(2),
                        heading = if (c.isNull(3)) null else c.getString(3),
                        passageOrd = c.getInt(4),
                        headingOrd = if (c.isNull(5)) null else c.getInt(5),
                        chunkStart = c.getInt(6),
                        chunkEnd = c.getInt(7),
                        text = c.getString(8),
                        score = if (c.columnCount > 9) c.getDouble(9) else 0.0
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
        return try {
            SearchResult("search", queryRows(db, sql, arrayOf(match, limit.toString())))
        } catch (t: Throwable) {
            SearchResult("search", scanRows(db, SufiScan.termsOf(effective), ids, limit, bookFilter))
        }
    }

    /**
     * الاستدعاء بسؤال واحد من الواجهة: استعلام أو استعلامين على الأكثر، والقاعدة مفتوحة مرة واحدة
     * من الخارج (SufiStore.recallJson). قبل كده كانت الواجهة بتنادي searchJson لحد تماني مرات، وكل
     * نداء بيفتح الـ121 ميجا ويقفلها.
     *
     * ١) السؤال سمّى كتاباً ومفيش كلمة موضوع باقية → مقاطع الكتاب نفسه (browse).
     * ٢) كل الكلمات مع بعض → لو رجعت حاجة، هي دي.
     * ٣) أي كلمة، وبعدين بنرفض أي مقطع ما فيهوش ٦٠٪ من كلمات السؤال (needFor/coverage).
     *
     * ما بترجعش "أقرب حاجة" لما مفيش: السؤال اللي الكتب مش واخداه لازم يرجع فاضي، عشان الرد يقول
     * لفتحي إن الإجابة مش من الكتب بدل ما يقرا مقطع مالوش علاقة.
     */
    fun recall(db: SQLiteDatabase, query: String, limit: Int = 4): SearchResult {
        val terms = normalize(query).split(" ").filter { it.isNotEmpty() }
        if (terms.isEmpty()) return SearchResult("none", emptyList())
        val (ids, remaining) = resolveBooks(db, query)
        val target = if (ids.isNotEmpty()) remaining else terms
        if (ids.isNotEmpty() && remaining.isEmpty()) {
            val sql = COLUMNS + ", 0.0 AS score " +
                "FROM passages p JOIN books b ON b.id = p.book_id " +
                "WHERE p.book_id IN (" + ids.joinToString(",") + ") ORDER BY p.id LIMIT ?"
            return SearchResult("browse", queryRows(db, sql, arrayOf(limit.toString())))
        }
        if (target.isEmpty()) return SearchResult("none", emptyList())
        val all = allQuery(target)
        if (all != null) {
            val rows = try {
                queryRows(db, rowsSql(ids), arrayOf(all, limit.toString()))
            } catch (t: Throwable) {
                scanRows(db, target, ids, limit, null)
            }
            if (rows.isNotEmpty()) return SearchResult("books", rows)
        }
        if (target.size < 2) return SearchResult("none", emptyList())
        /* The ranking reads the index to find the rarest word. When the index cannot be read at all,
           rank by the question as written instead of letting the whole recall throw. */
        val ranked = try { rarest(db, target) } catch (t: Throwable) { target }
        val any = anyQuery(ranked) ?: return SearchResult("none", emptyList())
        val need = needFor(target.size)
        val wide = (limit * 5).coerceAtMost(60)
        val cand = try {
            queryRows(db, rowsSql(ids), arrayOf(any, wide.toString()))
        } catch (t: Throwable) {
            scanRows(db, target, ids, wide, null)
        }
        val kept = cand.map { it to coverage(target, it.text, it.heading) }
            .filter { it.second >= need }
            .sortedWith(compareByDescending<Pair<Hit, Int>> { it.second }.thenBy { it.first.score })
            .map { it.first }
            .take(limit)
        return if (kept.isEmpty()) SearchResult("none", emptyList()) else SearchResult("books", kept)
    }

    /**
     * The same passages, found by scanning, for SQLite builds without FTS5.
     *
     * Unranked on purpose: coverage decides order, and [SufiScan.wide] asks for more rows than a
     * match would so the filter has something to choose from.
     */
    private fun scanRows(
        db: SQLiteDatabase,
        terms: List<String>,
        ids: List<Long>,
        limit: Int,
        bookFilter: String?
    ): List<Hit> {
        if (terms.isEmpty()) return emptyList()
        val gs = SufiScan.groups(terms)
        var sql = COLUMNS + ", " + SufiScan.rank(gs) + " AS score " +
            "FROM passages p JOIN books b ON b.id = p.book_id WHERE " + SufiScan.clause(gs)
        if (ids.isNotEmpty()) sql += " AND p.book_id IN (" + ids.joinToString(",") + ")"
        if (bookFilter != null && bookFilter.isNotEmpty()) {
            sql += " AND b.short_title LIKE '%" + bookFilter.replace("'", "''") + "%'"
        }
        sql += " ORDER BY score DESC, p.id LIMIT ?"
        val args = SufiScan.rankArgs(gs) + SufiScan.clauseArgs(gs) + SufiScan.wide(limit).toString()
        return queryRows(db, sql, args)
    }

    /** نفس استعلام search() بالظبط من غير فلتر اسم الكتاب، مستخدم في recall(). */
    private fun rowsSql(ids: List<Long>): String {
        var sql = COLUMNS + ", bm25(passages_fts, 1.0, 1.5, 2.0, 0.4) AS score " +
            "FROM passages_fts f JOIN passages p ON p.id = f.rowid " +
            "JOIN books b ON b.id = p.book_id WHERE passages_fts MATCH ?"
        if (ids.isNotEmpty()) sql += " AND p.book_id IN (" + ids.joinToString(",") + ")"
        return sql + " ORDER BY score LIMIT ?"
    }

    /** سطر الاقتباس كما يُعرض للقارئ: بلا رقم صفحة، فالملفات لا تحمله. */
    fun citation(hit: Hit): String {
        val author = hit.author ?: "مؤلف غير محدد"
        val head = hit.heading?.let { " | العنوان: $it" } ?: ""
        return "${hit.book} — $author$head — المقطع ${hit.chunkStart}-${hit.chunkEnd} " +
            "(رقم ${hit.passageOrd} في الكتاب)"
    }
}
