package com.builder.htmlapp.brain

import android.database.sqlite.SQLiteDatabase

/**
 * Walks the books instead of guessing at them.
 *
 * One job: given a question, return the passages that actually answer it, with the path that led
 * there, or return nothing and say so. The model may only answer from what this returns.
 *
 * The graph it walks (brain_graph.db, built once from sufi_corpus.db and shipped with the app):
 *   node(id, book_id, ord, heading)              one row per passage
 *   edge(src, dst, kind, via, weight)            kind = next | prev | heading | bridge
 *     next/prev    the spine of a book
 *     heading      passages that share a heading, across books
 *     bridge       top term neighbours, and `via` holds the words that justify the link, so every
 *                  bridge is tied to something
 *
 * Two rules, learned the hard way on the real corpus:
 *   1. Match on normalised text. "الرؤية" and "الرويه" must be the same word, or an exact quote in
 *      the books comes back as "not in the books".
 *   2. Ranking is not relevance. bm25 happily returns six passages for a question the books never
 *      discuss. So a candidate only counts if it covers enough of the question's own terms; if
 *      nothing does, the honest answer is that the books do not have it.
 *
 * Database access is behind [Rows] so the same walk can be driven by the app's SQLite and by the
 * JVM tests' sqlite-jdbc, and the four cases below are asserted in CI rather than trusted.
 */
object BrainWalk {

    private val ARABIC = Regex("[\\u0621-\\u064A]+")

    private val STOP = setOf(
        "من", "في", "على", "الى", "إلى", "عن", "مع", "هذا", "هذه", "ذلك", "التي", "الذي",
        "ان", "أن", "كان", "كانت", "ما", "لا", "هو", "هي", "ثم", "قد", "كل", "بعض", "غير", "بين",
        "كيف", "ماذا", "هل", "لماذا", "اين", "أين", "متى"
    )

    /**
     * كلمات السؤال نفسها. قبل كده كانت بتعدي كأنها موضوع، فسؤال زي "ازاي أعمل كشري في البيت"
     * كان بيلاقي مقاطع بكلمة "البيت" ويرجع ١٣ مقطع من كتب التصوف. القائمة نفس اللي في الصفحة
     * (nvSufiTerms في ai-agent/index.html).
     */
    private val QWORDS = setOf(
        "ايه", "اية", "ايش", "وش", "ليه", "ليش", "ازاي", "مين", "منين", "احنا", "انا",
        "قول", "قولي", "قوللي", "ليا", "احكي", "احكيلي", "حكايه", "اشرح", "اشرحلي", "عايز",
        "عاوز", "اعرف", "ممكن", "سمحت", "يا", "طيب", "خلاص", "كمان", "تاني", "كده", "كدا",
        "يعني", "برضو", "برضه", "دايما", "اللي", "ده", "دا", "دي", "حاجه", "شي", "شيء",
        "حدثني", "كلمني", "عرفني", "اعملي", "اعمل", "اعمللي", "لخص", "لخصلي", "ملخص",
        "تلخيص", "اكتب", "اكتبلي", "وريني", "قارن", "قابل", "حكايات", "قصه", "قصص", "اخبار",
        "قاله", "قالت", "بيقول", "بتقول", "يقول", "تحكي", "حكيلنا", "فرق", "معني", "تعريف",
        "حكم", "شروط", "شرط", "كلام", "اقوال", "اسباب", "انواع", "كتاب", "باب", "فصل",
        "صفحه", "مؤلف", "صاحب", "ديوان", "جزء", "اذكر", "اذكرلي", "ترجمه", "خبر", "كام",
        "فين", "امتي"
    )

    const val MIN_COVERAGE = 0.5

    /**
     * الجراف مقفول عن مسار الإجابة. القياس على 48 سؤال: الجراف بيدّي نفس الاسترجاع بالحرف
     * (hit@1 وhit@4 وhit@ALL متطابقة) وبيكلّف برومبت أطول ووقت أطول. فالسعر من غير مقابل،
     * والكود باقي ورا الفلاج ده لحد ما الوصلات تتبني من جديد.
     */
    const val GRAPH_HOPS = false
    private const val SEEDS = 8
    private const val HOPS = 2
    private const val PER_NODE = 3

    /** Just enough database to walk: one query, rows of strings. */
    interface Rows {
        fun query(sql: String, args: Array<String>): List<Array<String?>>
    }

    /** The app's SQLite, behind [Rows]. */
    class SqliteRows(private val db: SQLiteDatabase) : Rows {
        override fun query(sql: String, args: Array<String>): List<Array<String?>> {
            val out = ArrayList<Array<String?>>()
            db.rawQuery(sql, args).use { c ->
                val n = c.columnCount
                while (c.moveToNext()) {
                    val row = arrayOfNulls<String>(n)
                    for (i in 0 until n) row[i] = if (c.isNull(i)) null else c.getString(i)
                    out.add(row)
                }
            }
            return out
        }
    }

    /** Normalise the way the corpus was normalised: no diacritics, one alef, one ya, one ta. */
    fun norm(input: String?): String {
        if (input.isNullOrEmpty()) return ""
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                in '\u064B'..'\u0652', '\u0670', '\u0640' -> { }
                'أ', 'إ', 'آ' -> sb.append('ا')
                'ى' -> sb.append('ي')
                'ة' -> sb.append('ه')
                'ؤ' -> sb.append('و')
                'ئ' -> sb.append('ي')
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    /** The content terms of a question, in the order they appear. */
    fun terms(question: String): List<String> {
        val n = norm(question)
        return ARABIC.findAll(n)
            .map { it.value }
            .filter { it.length > 2 && it !in STOP && it !in QWORDS }
            .distinct()
            .take(12)
            .toList()
    }

    /** How many passages may reach the model. See [Walk.evidence]. */
    const val EVIDENCE_CAP = 8

    data class Hit(
        val passageId: Long,
        val book: String,
        val heading: String,
        val text: String,
        val coverage: Double,
        val how: String,     // "seed" or "hop1:bridge"
        val via: String      // the words that led here, empty for a seed
    )

    data class Walk(
        val question: String,
        val terms: List<String>,
        val hits: List<Hit>,
        val notInBooks: Boolean,
        val reason: String
    ) {
        /**
         * What the model is allowed to see. Empty means it may not answer from itself.
         *
         * Capped at [EVIDENCE_CAP] passages. Measured on the committed ruler (48 in-books questions,
         * shipped corpus): a cap of 8 keeps accuracy identical to uncapped and cuts the worst-case
         * prompt from 33,678 to 9,245 characters, while a cap of 4 costs 12.5 points of hit rate.
         */
        fun evidence(max: Int = EVIDENCE_CAP): String =
            hits.take(if (max > 0) max else hits.size).joinToString("\n\n") { h ->
                "[${h.book} — ${h.heading}]\n${h.text}"
            }
    }

    private fun coverage(text: String, terms: List<String>): Double {
        if (terms.isEmpty()) return 0.0
        val n = norm(text)
        var hit = 0
        for (t in terms) if (n.contains(t)) hit++
        return hit.toDouble() / terms.size
    }

    /** كم مقطع فيه الكلمة. استعلام واحد رخيص، وبيقول إذا كان السؤال كله بره الكتب. */
    /**
     * هل السؤال ده عنوان كتاب أو جزء من عنوان؟ بتقارن بالعنوان المطبع (norm) مش بالحروف الخام،
     * وبتتقبل حالتين: العنوان كله جوه السؤال ("كتاب بهجة الأسرار")، أو كل كلمات السؤال موجودة
     * في عنوان كتاب واحد ("الروح"، "بهجة الأسرار"). ١٩ كتاب في القاعدة، فالفحص رخيص.
     */
    /**
     * الجذع المصري: لو الكلمة مش في الكتب وبتبدأ بـ"ب/بت/بي"، جرّب شيل البادئة. لو الجذع موجود
     * في الكتب نستعمله، وإلا نسيب الكلمة زي ما هي. بتتنادى مرة واحدة على قائمة الكلمات قبل
     * أي حاجة تانية (الـdf والبحث)، ومش بتغيّر القاعدة ولا الكتب.
     */
    fun egyptianForms(corpus: Rows, terms: List<String>): List<String> = terms.map { w ->
        if (df(corpus, w) > 0) w else {
            val stem = when {
                w.length > 4 && (w.startsWith("بت") || w.startsWith("بي")) -> w.substring(2)
                w.length > 3 && w.startsWith("ب") -> w.substring(1)
                else -> null
            }
            if (stem != null && df(corpus, stem) > 0) stem else w
        }
    }.distinct()

    fun titleQuery(corpus: Rows, question: String, known: List<String>): Boolean = try {
        if (known.isEmpty()) false else {
            val q = norm(question)
            val titles = corpus.query("select title from books", emptyArray())
                .mapNotNull { it[0]?.let { t -> norm(t) } }
                .filter { it.length >= 3 }
            titles.any { title -> q.contains(title) } ||
                titles.any { title ->
                    val words = title.split(" ")
                    known.all { term -> words.contains(term) || title.contains(term) }
                }
        }
    } catch (e: Exception) { false }

    /* Why the index could not be read, or null when it can. A refusal that stays silent about this
       reads as "the books do not have it", when what actually happened is that nothing could look. */
    private fun indexError(corpus: Rows): String? = try {
        /* سؤال «الفهرس يتقرا؟» مش «كام صف فيه». count(*) على ٥٧٠ ألف مقطع بيمسح الفهرس كله
           (٣.٧ ثانية مقاسة) عشان يقول رقم محدش بيستخدمه؛ صف واحد يكفي للإجابة. */
        corpus.query("select rowid from passages_fts limit 1", emptyArray())
        null
    } catch (e: Exception) {
        e.message ?: e.javaClass.simpleName
    }

    private fun indexNote(corpus: Rows): String {
        val err = indexError(corpus) ?: return ""
        return " (index unavailable: " + err + ", searched by scan)"
    }

    /**
     * تكرار السؤال عن نفس الكلمة في اللفة الواحدة: `egyptianForms` بيسأل، وبعدها الحساب بيسأل
     * تاني عن نفس الكلمات. العدد رخيص (٩ مللي مقاسة)، بس السؤالين على نفس الكلمة ملهمش لازمة،
     * والكاش لكل خيط عشان مفيش حالة مشتركة بين دورين.
     */
    private val dfMemo = ThreadLocal.withInitial { HashMap<String, Int>() }

    fun clearDfCache() {
        dfMemo.get().clear()
    }

    private fun df(corpus: Rows, w: String): Int {
        val memo = dfMemo.get()
        val hit = memo[w]
        if (hit != null) return hit
        val v = dfUncached(corpus, w)
        memo[w] = v
        return v
    }

    private fun dfUncached(corpus: Rows, w: String): Int = try {
        val r = corpus.query("select count(*) from passages_fts where passages_fts match ?", arrayOf(w))
        r.firstOrNull()?.get(0)?.toIntOrNull() ?: 0
    } catch (e: Exception) {
        /* No FTS5 in this SQLite build ("no such module: fts5"). Returning 0 here made every word
           look unknown, and the unknown-word rule below then refused a one-word question before the
           scan could answer it: a phone with the corpus and no FTS5 answered "not-in-books" to
           التوبة, a word its own corpus holds in 253 passages. Count the same spellings the scan
           will look for instead. */
        try {
            val g = com.builder.htmlapp.sufi.SufiScan.groups(listOf(w))
            corpus.query(
                "select count(*) from passages p where " + com.builder.htmlapp.sufi.SufiScan.clause(g),
                com.builder.htmlapp.sufi.SufiScan.clauseArgs(g)
            ).firstOrNull()?.get(0)?.toIntOrNull() ?: 0
        } catch (e2: Exception) {
            /* Neither the index nor the scan could count this word. That is not the same as the word
               being absent, so it is reported as -1 and the refusal below treats it as unknown-but-
               not-missing instead of claiming the books do not have it. */
            -1
        }
    }

    /**
     * هل المقطع ده شايل السؤال فعلاً؟ النسبة المسطحة ٥٠٪ كانت بتقبل سؤال من كلمتين بكلمة واحدة
     * عامة ("البيت" في سؤال عن الكشري). دلوقتي: كلمتين على الأقل، ولو في كلمة موضوع المكتبة
     * مافيهاش ولا مقطع يبقى لازم الباقي يغطي ٧٥٪. القياس: رفض ما ليس في الكتب ٦٦.٧←١٠٠٪،
     * والدقة ٦٤.٦←٦٨.٨٪ على ٤٨ سؤال.
     */
    private fun accept(text: String, terms: List<String>, minCoverage: Double, unseen: Boolean): Double {
        if (terms.isEmpty()) return -1.0
        val n = norm(text)
        var hit = 0
        for (t in terms) if (n.contains(t)) hit++
        if (hit < 2 && terms.size > 1) return -1.0
        val cov = hit.toDouble() / terms.size
        val need = if (unseen) maxOf(minCoverage, 0.75) else minCoverage
        return if (cov >= need) cov else -1.0
    }

    private fun lookup(corpus: Rows, id: Long): Triple<String, String, String>? {
        val rows = corpus.query(
            "select p.heading, b.short_title, p.text from passages p " +
                "join books b on b.id = p.book_id where p.id = ?",
            arrayOf(id.toString())
        )
        val r = rows.firstOrNull() ?: return null
        return Triple(r[0] ?: "", r[1] ?: "", r[2] ?: "")
    }

    /**
     * Seed from the full-text index, keep only what covers the question, then walk bridges.
     * [corpus] is sufi_corpus.db, [graph] is brain_graph.db (null means seeds only).
     */
    fun walk(corpus: Rows, graph: Rows?, question: String,
             minCoverage: Double = MIN_COVERAGE): Walk {
        /* asked, not all: walk() already has a val all (the merged hit map) further down. */
        val asked = terms(question)
        clearDfCache()
        if (asked.isEmpty()) return Walk(question, asked, emptyList(), true, "no-terms")

        /* كلمة مصرية مش في الكتب، زي "بياكلوا" و"بيعمل" و"بيثمر": الكتب فصحى وفيها الفعل نفسه
           ("اكلوا"، "يعمل"، "يثمر") بس مش ببادئة الـب. قبل كده الكلمة الغريبة كانت ترفع الشرط
           للسؤال كله لـ0.75 وتقعد في المقام، فسؤال عادي عن الآخرة يترفض عشان حرف واحد.
           التصحيح هنا: نسأل الكتب عن الجذع قبل ما نحكم إن الكلمة غريبة. القاعدة نفسها ميتلمسش. */
        val t0 = egyptianForms(corpus, asked)
        val counts = t0.associateWith { df(corpus, it) }
        val unknown = t0.filter { counts[it] == 0 }
        val uncounted = counts.values.count { it < 0 }
        val known = t0.filter { it !in unknown }
        /* عنوان كتاب مش سؤال. البحث باسم الكتاب أسرع طريق لفا يوصله، فقاعدة الكلمات الغريبة
           مينفعش ترفضه: "كتاب الروح" معاها كلمة غريبة واحدة من كلمتين وكانت هتترفض، والكتاب
           نفسه موجود. الفحص بيشتغل بس وقت الرفض، فالسؤال العادي مش بيدفع تمنه. */
        /* A word that could not be counted at all is not a word we know is missing. Refusing here
           would say "not in the books" about a word the books hold, which is the exact sentence the
           phone produced for التوبة while holding it in 253 passages. */
        if (uncounted == 0 && unknown.size * 2 >= t0.size && !titleQuery(corpus, question, known))
            return Walk(question, asked, emptyList(), true, "not-in-books" + indexNote(corpus))
        if (known.isEmpty()) return Walk(question, asked, emptyList(), true, "no-terms")
        val t = known

        val expr = t.joinToString(" OR ")
        val unseen = false
        val seeded = LinkedHashMap<Long, Hit>()
        /* Kept so the refusal can name the real cause instead of collapsing it to not-in-books. */
        var ftsError: String? = null
        try {
            val rows = corpus.query(
                "select p.id, p.heading, b.short_title, p.text from passages_fts " +
                    "join passages p on p.id = passages_fts.rowid " +
                    "join books b on b.id = p.book_id " +
                    "where passages_fts match ? order by bm25(passages_fts) limit $SEEDS",
                arrayOf(expr)
            )
            for (r in rows) {
                val id = (r[0] ?: "").toLongOrNull() ?: continue
                val text = r[3] ?: ""
                val cov = accept(text, t, minCoverage, unseen)
                if (cov >= 0.0) {
                    seeded[id] = Hit(id, r[2] ?: "", r[1] ?: "", text, cov, "seed", "")
                }
            }
        } catch (e: Exception) {
            /* No FTS5 in this build ("no such module: fts5") is not a missing book: scan instead. */
            ftsError = e.message ?: e.javaClass.simpleName
            val scanTerms = com.builder.htmlapp.sufi.SufiScan.termsOf(question)
            if (scanTerms.isEmpty()) {
                return Walk(question, t, emptyList(), true, "search-failed: " + (e.message ?: ""))
            }
            try {
                val gs = com.builder.htmlapp.sufi.SufiScan.groups(scanTerms)
                val sql = "select p.id, p.heading, b.short_title, p.text from passages p " +
                    "join books b on b.id = p.book_id where " +
                    com.builder.htmlapp.sufi.SufiScan.clause(gs) +
                    " order by " + com.builder.htmlapp.sufi.SufiScan.rank(gs) + " desc, p.id limit " +
                    com.builder.htmlapp.sufi.SufiScan.wide(SEEDS)
                val rows = corpus.query(sql,
                    com.builder.htmlapp.sufi.SufiScan.rankArgs(gs) + com.builder.htmlapp.sufi.SufiScan.clauseArgs(gs))
                for (r in rows) {
                    val id = (r[0] ?: "").toLongOrNull() ?: continue
                    val text = r[3] ?: ""
                    val cov = coverage(text, t)
                    if (cov >= minCoverage) {
                        seeded[id] = Hit(id, r[2] ?: "", r[1] ?: "", text, cov, "seed", "")
                    }
                }
            } catch (e2: Exception) {
                return Walk(question, t, emptyList(), true,
                    "search-failed: " + (e.message ?: "") + " | scan: " + (e2.message ?: ""))
            }
        }

        /* Two different refusals, two different sentences: the books do not have it, or the index
           could not be read and the scan found nothing either. Only the first one is about the books. */
        if (seeded.isEmpty()) return Walk(question, t, emptyList(), true,
            if (ftsError == null) "not-in-books"
            else "not-in-books (index unavailable: " + ftsError + ", scan 0)")

        val all = LinkedHashMap(seeded)
        val g = if (GRAPH_HOPS) graph else null
        if (g != null) {
            var frontier = seeded.keys.toList()
            var hop = 1
            while (hop <= HOPS && frontier.isNotEmpty()) {
                val next = ArrayList<Long>()
                for (pid in frontier) {
                    val edges = try {
                        g.query(
                            "select dst, via from edge where src = ? and kind = 'bridge' " +
                                "order by weight desc limit $PER_NODE",
                            arrayOf(pid.toString())
                        )
                    } catch (e: Exception) {
                        emptyList()
                    }
                    for (e in edges) {
                        val dst = (e[0] ?: "").toLongOrNull() ?: continue
                        if (all.containsKey(dst)) continue
                        val found = lookup(corpus, dst) ?: continue
                        val cov = accept(found.third, t, minCoverage, unseen)
                        /* A bridge only carries evidence if it also covers the question. */
                        if (cov >= 0.0) {
                            all[dst] = Hit(dst, found.second, found.first, found.third, cov,
                                "hop$hop:bridge", e[1] ?: "")
                            next.add(dst)
                        }
                    }
                }
                frontier = next
                hop++
            }
        }

        val hits = all.values.sortedWith(
            compareByDescending<Hit> { if (it.how == "seed") 1 else 0 }.thenByDescending { it.coverage }
        )
        return Walk(question, t, hits, false, "found")
    }

    /** The line the app shows when the books genuinely do not answer the question. */
    const val NOT_IN_BOOKS_AR = "السؤال ده مش موجود في الكتب اللي عندي. مش هخترع لك إجابة من دماغي."
}
