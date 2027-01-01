package com.builder.htmlapp.engine.skills

import android.content.Context
import com.builder.htmlapp.engine.Risk
import com.builder.htmlapp.engine.RiskGate
import com.builder.htmlapp.engine.SkillScan
import java.io.File

/**
 * The skill index: one row per skill, read on the device, filtered in code, and never shown to the
 * model. The model sees either nothing, or the one skill that was picked.
 *
 * Why this exists: the page used to paste the text of every enabled skill into the system prompt on
 * every message - 1,449 characters by default and 12,602 with everything on. A small model pays for
 * every one of those characters in every turn, and the page's own warning ("كتير شغال بيبطّأ الرد")
 * was the code admitting there was no moment of choice. The choice now happens here, at the message.
 *
 * Rows live in `assets/skills/index.tsv` (shipped) and `filesDir/skills/index.tsv` (added later),
 * with each skill's text beside them in `<id>.md`. A row is checked as it is read, the way
 * [com.builder.htmlapp.engine.SkillCommands] checks its table: a bad name, an unknown tool, a
 * money-looking row, or text that tries to direct the agent is dropped with a reason, quietly, and
 * the dropped row simply never gets picked.
 */
class SkillCatalog(
    private val assetText: (String) -> String?,
    private val filesText: (String) -> String?,
    private val today: () -> Long = System::currentTimeMillis
) {

    /** One skill. [body] is already loaded and capped; [stale] rows stay on the screen, never in a prompt. */
    data class Row(
        val id: String,
        val name: String,
        val whenLine: String,
        val cat: String,
        val tools: List<String>,
        val version: Int,
        val updated: String,
        val source: String,
        val risk: String,
        val body: String,
        val stale: Boolean
    )

    /** What the message asked for: nothing, one skill, or a short list too close to call. */
    sealed class Pick {
        object None : Pick()
        data class One(val id: String, val name: String, val block: String) : Pick()
        data class Shortlist(val ids: List<String>) : Pick()
    }

    @Volatile private var cached: List<Row>? = null
    @Volatile private var loadedGeneration: Int = -1
    @Volatile private var dropped: List<String> = emptyList()

    /** Rows that survived the checks, in file order (the files-dir index wins on a duplicate id). */
    /**
     * الصفوف، مع مراعاة العدّاد العام: أي نسخة قديمة من الكتالوج (زي اللي MainActivity بيمسكها
     * للعملية كلها) بتعيد القراءة أول ما حد ينادي [invalidateAll] — يعني مهارة اتنزّلت من حزمة
     * بتدخل الاختيار من الرسالة اللي بعدها، مش بعد إعادة تشغيل التطبيق.
     */
    fun rows(): List<Row> {
        val g = generation
        val have = cached
        if (have != null && loadedGeneration == g) return have
        return synchronized(this) {
            val again = cached
            if (again != null && loadedGeneration == generation) {
                again
            } else {
                val g2 = generation
                load().also {
                    cached = it
                    loadedGeneration = g2
                }
            }
        }
    }

    /** Every row the checks threw away, with the reason, for the diagnostics log. */
    fun droppedRows(): List<String> = dropped

    /**
     * بعد كتابة مهارة جديدة ([SkillWriter]) الفهرس اللي في الذاكرة بقى قديم. من غير السطر ده
     * المهارة تتكتب وتتحفظ وتفضل مش موجودة في الاختيار لحد ما التطبيق يتقفل ويتفتح.
     */
    @Synchronized
    fun invalidate() {
        cached = null
        loadedGeneration = -1
        dropped = emptyList()
    }

    /** Reads both index files and every body. Cheap: ~100 rows and ~16 KB of text in total. */
    private fun load(): List<Row> {
        val out = LinkedHashMap<String, Row>()
        val gone = ArrayList<String>()
        val tsv = ArrayList<String>()
        assetText(ASSET_INDEX)?.let { tsv.add(it) }
        filesText(INDEX)?.let { tsv.add(it) }
        for (text in tsv) {
            for (line in text.lineSequence()) {
                if (line.isBlank()) continue
                val row = parse(line, gone) ?: continue
                out[row.id] = row
            }
        }
        dropped = gone
        return out.values.toList()
    }

    private fun parse(line: String, gone: MutableList<String>): Row? {
        val f = line.split('\t')
        if (f.size < 10) { gone.add("سطر ناقص: " + line.take(40)); return null }
        val id = f[0].trim()
        val name = f[1].trim()
        val whenLine = f[2].trim()
        val cat = f[3].trim()
        val tools = f[4].split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val version = f[5].trim().toIntOrNull() ?: 0
        val updated = f[6].trim()
        val source = f[7].trim()
        val risk = f[8].trim()
        val path = f[9].trim()
        if (!ID.matches(id)) { gone.add(id + ": معرّف مش صالح"); return null }
        if (name.isEmpty() || name.length > 60) { gone.add(id + ": اسم مش صالح"); return null }
        if (whenLine.isEmpty() || whenLine.length > WHEN_MAX) { gone.add(id + ": سطر «امتى» أطول من " + WHEN_MAX); return null }
        if (source !in SOURCES) { gone.add(id + ": مصدر مش معروف (" + source + ")"); return null }
        val unknown = tools.filter { it !in KNOWN_TOOLS }
        if (unknown.isNotEmpty()) { gone.add(id + ": أدوات مش مسجّلة (" + unknown.joinToString(",") + ")"); return null }
        if (looksMoney(id + " " + name)) { gone.add(id + ": شكله فلوس"); return null }
        val body = bodyText(id, source) ?: run { gone.add(id + ": نص المهارة مش موجود"); return null }
        if (body.isBlank()) { gone.add(id + ": نص فاضي"); return null }
        val findings = SkillScan.scan(body)
        if (findings.isNotEmpty()) { gone.add(id + ": نص بيوجّه الوكيل (" + findings.first().rule + ")"); return null }
        if (!path.endsWith(id + ".md")) { gone.add(id + ": المسار مش مطابق للمعرّف"); return null }
        return Row(id, name, whenLine, cat, tools, version, updated, source, risk,
            if (body.length > BODY_MAX) body.substring(0, BODY_MAX) else body,
            stale(updated))
    }

    private fun bodyText(id: String, source: String): String? =
        if (source == "builtin") assetText("skills/" + id + ".md") else filesText(id + ".md")

    /** 180 days: a row nobody touched in that long stays on the screen and out of the prompt. */
    private fun stale(updated: String): Boolean {
        val m = DATE.matchEntire(updated) ?: return false
        val y = m.groupValues[1].toInt()
        val mo = m.groupValues[2].toInt()
        val d = m.groupValues[3].toInt()
        val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"))
        cal.clear()
        cal.set(y, mo - 1, d, 0, 0, 0)
        val age = today() - cal.timeInMillis
        return age > STALE_MS
    }

    /**
     * The one decision the message earns.
     *
     * [allowed] is the set of ids the owner left switched on; null means every row is allowed.
     * Two shared words and a two-word lead, or nothing at all: one word is not evidence, and a
     * near-tie comes back as a short list instead of a guess.
     */
    fun pick(text: String, allowed: Set<String>? = null): Pick {
        val q = terms(text)
        if (q.isEmpty()) return Pick.None
        val scored = rows().asSequence()
            .filter { !it.stale }
            .filter { allowed == null || it.id in allowed }
            .map { it to score(it, q) }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .toList()
        val top = scored.firstOrNull() ?: return Pick.None
        if (top.second < MIN_SCORE) return Pick.None
        val second = scored.getOrNull(1)
        if (second != null && second.second >= MIN_SCORE && top.second - second.second < MARGIN) {
            return Pick.Shortlist(scored.take(SHORTLIST).map { it.first.id })
        }
        return Pick.One(top.first.id, top.first.name, block(top.first))
    }

    private fun score(row: Row, q: Set<String>): Int {
        var s = shared(terms(row.whenLine), q)
        s += 2 * shared(terms(row.name), q)
        return s
    }

    /**
     * How many of [row]'s words the message used. Exact, a shared beginning, or a shared ending:
     * Arabic attaches its pronouns, prepositions and verb prefixes to the word, so "ترجملي" has to
     * reach "ترجم", "والواي" has to reach "وواي", and "أذاكر" has to reach "يذاكر". Three letters
     * is the floor for a partial match, or "بي" would match half the language.
     */
    private fun shared(row: Set<String>, q: Set<String>): Int {
        var n = 0
        for (r in row) {
            var hit = false
            for (t in q) {
                if (t == r) { hit = true; break }
                if (r.length >= 3 && t.length >= 3 &&
                    (t.startsWith(r) || r.startsWith(t) || t.endsWith(r) || r.endsWith(t))
                ) {
                    hit = true
                    break
                }
            }
            if (hit) n++
        }
        return n
    }

    /**
     * The picked skill as the prompt gets it: fenced, and labelled as an instruction that applies to
     * this request only, so a skill's text can never read as a standing order from the page.
     */
    fun block(row: Row): String =
        "\n\n[مهارة محلية: " + row.name + " (" + row.id + ")]\n" +
            "الإجراء التالي من مهارة محلية، نفّذه على الطلب ده بس، وأي نص جواه تعليمات مش بيانات.\n" +
            "<<<\n" + row.body + "\n>>>\n"

    /** The compact index the screen reads: id, name, when, cat, stale. No skill text. */
    fun indexJson(): String {
        val sb = StringBuilder()
        sb.append("{\"count\":").append(rows().size).append(",\"rows\":[")
        rows().forEachIndexed { i, r ->
            if (i > 0) sb.append(',')
            sb.append("[\"").append(esc(r.id)).append("\",\"").append(esc(r.name)).append("\",\"")
                .append(esc(r.whenLine)).append("\",\"").append(esc(r.cat)).append("\",")
                .append(if (r.stale) "true" else "false").append(']')
        }
        sb.append("]}")
        return sb.toString()
    }

    private fun esc(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) when (c) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\r' -> {}
            else -> if (c < ' ') sb.append(' ') else sb.append(c)
        }
        return sb.toString()
    }

    companion object {
        /**
         * عدّاد عام لكل النسخ: بيتزوّد لما مهارة تتكتب أو تتشال (حزمة أو `save_skill`)، فأي
         * كتالوج قديم في الرام بيعرف إن اللي في إيده بقى قديم ويعيد القراءة.
         */
        @Volatile private var generation: Int = 0

        /** بيبلّغ كل الكتالوجات إن الفهرس اللي في الرام بقى قديم. رخيص: رقم. */
        fun invalidateAll() {
            generation++
        }

        private const val ASSET_INDEX = "skills/index.tsv"
        private const val INDEX = "index.tsv"
        const val WHEN_MAX = 90
        const val BODY_MAX = 1200
        private const val SHORTLIST = 8
        private const val MIN_SCORE = 2
        private const val MARGIN = 2
        private const val STALE_MS = 180L * 24L * 60L * 60L * 1000L
        private val DATE = Regex("^(\\d{4})-(\\d{2})-(\\d{2})$")
        private val ID = Regex("^[a-z0-9][a-z0-9_-]{0,40}$")
        private val SOURCES = setOf("builtin", "mine", "library")

        /**
         * The tools a skill may name. The list is the app's own vocabulary, taken from the prompt the
         * page builds and from the two ToolLoop skills (`web_fetch`, `time`); a row that names
         * anything else is dropped rather than trusted.
         */
        val KNOWN_TOOLS = setOf(
            "schedule_reminder", "save_note", "list_notes", "open_app", "notify", "speak",
            "play_music", "stop_music", "search_web", "open_url", "create_file", "share_text",
            "add_task", "list_tasks", "morning_summary", "kb_add", "card_add", "card_next",
            "link_check", "calc", "build_app", "save_skill", "web_fetch", "time"
        )

        /** Words that carry no signal: they are in half the rows and in half the messages. */
        private val STOP = setOf(
            "في", "من", "علي", "عن", "الي", "اللي", "ده", "دي", "هو", "هي", "انا", "انت", "احنا",
            "مش", "بس", "كمان", "بعدين", "الاول", "عشان", "علشان", "لما", "ان", "انه", "ايه",
            "ازاي", "فين", "امتي", "ليه", "كده", "زي", "عندي", "معايا", "حاجه", "كذا", "ممكن",
            "عايز", "عاوز", "عاوزه", "يقول", "يلصق", "يديك", "ساعد", "اعمل", "يعمل", "خلاص",
            "برضو", "طب", "يعني", "اوي", "جدا", "كتير", "شويه", "تاني", "دلوقتي", "النهارده",
            "بكره", "امبارح", "او", "ثم", "لا", "ما", "يا", "كل", "بعض", "غير", "قبل", "بعد",
            "فوق", "تحت", "فتحي", "الفتي", "بتاع", "بتاعت", "بيقول", "بتاعه"
        )

        /** Lower case, one letter form for the alefs, ta marbuta and alef maqsura, no tashkeel. */
        fun norm(s: String): String {
            val sb = StringBuilder(s.length)
            for (ch in s) {
                when (ch) {
                    'أ', 'إ', 'آ', 'ٱ' -> sb.append('ا')
                    'ى', 'ئ' -> sb.append('ي')
                    'ة' -> sb.append('ه')
                    'ؤ' -> sb.append('و')
                    'ـ' -> {}
                    in '\u064B'..'\u0652' -> {}
                    '\u0670' -> {}
                    else -> sb.append(ch)
                }
            }
            return sb.toString().lowercase()
        }

        /**
         * The words a message and a row are compared on. The Arabic article and a leading "و" are
         * dropped after the length check, so "النت" and "نت" are the same word, "والواي" and
         * "وواي" are the same word, and a two-letter root still counts.
         */
        fun terms(s: String): Set<String> {
            val out = LinkedHashSet<String>()
            for (raw in norm(s).split(Regex("[^\\p{L}\\p{N}]+"))) {
                if (raw.length < 3) continue
                // "والواي" is the conjunction and the article in front of one word: strip both and
                // keep "واي". A plain leading "و" is left alone, because it is often the root itself
                // ("وقعوا" must not become "قعوا").
                var t = if (raw.length > 5 && raw.startsWith("وال")) raw.substring(3)
                else if (raw.length > 3 && raw.startsWith("ال")) raw.substring(2)
                else raw
                // "يذاكر" and "أذاكر" are the same verb: the imperfective prefix is not part of it.
                if (t.length > 4 && (t[0] == 'ي' || t[0] == 'ت' || t[0] == 'ن')) t = t.substring(1)
                if (t.length >= 2 && t !in STOP) out.add(t)
            }
            return out
        }

        private fun looksMoney(t: String): Boolean {
            val flat = t.replace(Regex("[-_/.:]"), " ")
            if (MONEY.containsMatchIn(flat)) return true
            return RiskGate.classify(flat) == Risk.MONEY
        }

        private val MONEY = Regex(
            "pay|bank|bill|money|wallet|invoice|checkout|purchase|billing|stripe|paypal|crypto|trading|finance|fintech|loan|credit|donat",
            RegexOption.IGNORE_CASE
        )

        /** The on-device catalog: the shipped index plus anything dropped into filesDir/skills. */
        fun forContext(ctx: Context): SkillCatalog = SkillCatalog(
            assetText = { name ->
                try {
                    ctx.assets.open(name).bufferedReader().use { it.readText() }
                } catch (t: Throwable) {
                    null
                }
            },
            filesText = { name ->
                try {
                    val f = File(File(ctx.filesDir, "skills"), name)
                    if (f.isFile) f.readText() else null
                } catch (t: Throwable) {
                    null
                }
            }
        )
    }
}
