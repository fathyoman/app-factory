package com.builder.htmlapp.engine

import java.io.File

/**
 * الوعود: نوفا قالت إنها هتعمل حاجة في وقت معيّن، والمستخدم مش المفروض يفتكرها بدلها.
 *
 * الفكرة (٢٤ ديسمبر، طلب فتحي): «تفتكر وعد قالته وتعمله من غير ما تفكّره». الوعد بيتطلع من الكلام
 * العادي — مش من جملة محفوظة — وبيتخزن على القرص، فبيفضل بعد إغلاق التطبيق وبعد إعادة تحميل الصفحة،
 * وبيتنفّذ في وقته.
 *
 * القواعد:
 *  - الوعد بيتعمل بس لما يكون فيه **فعل مستقبلي** (هبعتلك، هفكرك، هكلمك…) و**وقت مفهوم** (بعد ساعة،
 *    بكرة، الصبح). واحد من الاتنين لوحده = مفيش وعد، ومفيش تخمين.
 *  - النص بيتخزن زي ما اتقال، من غير ما نضيف عليه. مفيش أسرار ولا فلوس: أي نص فيه رقم بطاقة أو كلمة
 *    سر أو مبلغ بيتشال (نفس قاعدة الذاكرة).
 *  - محدود: [MAX] وعد، وأقدم واحد بيتشال. الملف بيتكتب atomic (tmp + rename)، فانقطاع في النص مابيسيبش
 *    ملف ناقص.
 *  - [due] بترجّع اللي وقته جه، و[mark] هي اللي بتحوّله DONE/MISSED — الملف مش بيعمل تنفيذ بنفسه.
 */
class PromiseLedger(
    private val dir: File,
    private val now: () -> Long = { System.currentTimeMillis() }
) {

    enum class State { PENDING, DONE, MISSED, CANCELED }

    data class Promise(
        val id: Int,
        val text: String,
        val dueAt: Long,
        val createdAt: Long,
        val state: State
    )

    /** نتيجة استخراج وعد من الكلام: الفعل والوقت اللي اتفقوا عليه. */
    data class Due(val text: String, val dueAt: Long)

    private val file: File get() = File(dir, "promises.json")
    private val items = ArrayList<Promise>()
    private var nextId = 1

    init {
        load()
    }

    /* ---------------------------------------------------------------- الاستخراج */

    /**
     * بيطلّع وعد من الكلام العادي، أو null لو مفيش وعد حقيقي.
     * شرط الاتنين: فعل مستقبلي + وقت. «هبعتلك» لوحدها مش وعد، و«بكرة» لوحدها مش وعد.
     */
    fun extract(text: String, at: Long = now()): Due? {
        val t = text.trim()
        if (t.isEmpty()) return null
        if (looksSecret(t)) return null
        val action = FUTURE.firstOrNull { t.contains(it) } ?: return null
        val when_ = dueFrom(t, at) ?: return null
        /* الفعل لازم يكون هو اللي بيتكلم عن نفسه: «هبعتلك» مش «ابعتلي». */
        if (!hasFutureForm(t, action)) return null
        return Due(t, when_)
    }

    private fun hasFutureForm(t: String, action: String): Boolean {
        val at = t.indexOf(action)
        if (at <= 0) return true
        val before = t[at - 1]
        /* «هبعتلك» فعل متكلم. «وابعتها» أمر — مش وعد من نوفا. */
        return before == 'ه' || before == ' ' || before == 'و'
    }

    /** الأرقام العربي (٠-٩ والفارسي ۰-۹) بتتحوّل لاتيني، عشان الكلام العادي بيتكتب بالاتنين. */
    private fun digits(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) sb.append(
            when (c) {
                in '\u0660'..'\u0669' -> '0' + (c - '\u0660')
                in '\u06F0'..'\u06F9' -> '0' + (c - '\u06F0')
                else -> c
            }
        )
        return sb.toString()
    }

    /** الوقت من الكلام. بيرجّع null لو مش مفهوم — ومفيش تخمين. */
    private fun dueFrom(raw: String, at: Long): Long? {
        val t = digits(raw)
        /* ساعة/ساعتين/نص ساعة من غير رقم: لازم قبل الرقم العادي «بعد ساعة». */
        if (Regex("بعد\\s+ساعة\\s+ونص").containsMatchIn(t)) return at + 90 * 60_000L
        if (Regex("بعد\\s+ساعتين").containsMatchIn(t)) return at + 2 * 3_600_000L
        if (Regex("بعد\\s+ساعة(?!\\s*ونص)").containsMatchIn(t)) return at + 3_600_000L
        if (Regex("بعد\\s+دقيقة(?!\\s)").containsMatchIn(t)) return at + 60_000L
        Regex("بعد\\s+(\\d{1,3})\\s*(دقيقة|دقايق|دقائق)").find(t)?.let {
            return at + it.groupValues[1].toLong() * 60_000L
        }
        Regex("بعد\\s+(\\d{1,2})\\s*(ساعة|ساعات)").find(t)?.let {
            return at + it.groupValues[1].toLong() * 3_600_000L
        }
        Regex("بعد\\s+(\\d{1,2})\\s*(يوم|أيام)").find(t)?.let {
            return at + it.groupValues[1].toLong() * 86_400_000L
        }
        if (Regex("بعد\\s+(نص|تلات|ثلاث)\\s*ساعة").containsMatchIn(t)) {
            val mult = if (t.contains("نص")) 30L else 180L
            return at + mult * 60_000L
        }
        if (t.contains("بكرة") || t.contains("غدا") || t.contains("غدًا")) {
            return startOfDay(at) + 86_400_000L + 9 * 3_600_000L
        }
        if (t.contains("الصبح") || t.contains("الفجر")) return nextHour(at, 8)
        if (t.contains("بالليل") || t.contains("الليل")) return nextHour(at, 21)
        if (t.contains("الأسبوع الجاي") || t.contains("الاسبوع الجاي")) return at + 7 * 86_400_000L
        return null
    }

    private fun startOfDay(at: Long): Long = at - (at % 86_400_000L)

    private fun nextHour(at: Long, hour: Int): Long {
        val base = startOfDay(at) + hour * 3_600_000L
        return if (base > at) base else base + 86_400_000L
    }

    private fun looksSecret(t: String): Boolean =
        Regex("\\d{12,19}").containsMatchIn(t) ||
            Regex("(كلمة السر|الباسورد|password|pin|otp|كود التحقق)", RegexOption.IGNORE_CASE).containsMatchIn(t)

    /* ---------------------------------------------------------------- التخزين */

    @Synchronized
    fun add(due: Due, at: Long = now()): Promise? {
        val text = due.text.trim()
        if (text.isEmpty()) return null
        if (looksSecret(text)) return null
        val p = Promise(nextId++, text.take(MAX_TEXT), due.dueAt, at, State.PENDING)
        items.add(p)
        while (items.size > MAX) {
            val oldest = items.filter { it.state != State.PENDING }.minByOrNull { it.createdAt }
                ?: items.minByOrNull { it.createdAt }
                ?: break
            items.remove(oldest)
        }
        save()
        return p
    }

    @Synchronized
    fun all(): List<Promise> = items.toList()

    @Synchronized
    fun due(at: Long = now()): List<Promise> =
        items.filter { it.state == State.PENDING && it.dueAt <= at }

    @Synchronized
    fun mark(id: Int, state: State): Boolean {
        val i = items.indexOfFirst { it.id == id }
        if (i < 0) return false
        items[i] = items[i].copy(state = state)
        save()
        return true
    }

    @Synchronized
    fun cancel(id: Int): Boolean = mark(id, State.CANCELED)

    /** الوعود اللي لسه مستنية — دول بس اللي بيتعمّلهم منبه. */
    fun pending(): List<Promise> = items.filter { it.state == State.PENDING }

    /**
     * اللي وقته عدّى ومحدش أكّده بيتحوّل MISSED بعد فترة سماح.
     * ليه سماح؟ عشان الوعد اللي ضرب دلوقتي لسه المستخدم ماشافهوش؛ من غير السماح
     * كان أي فتح للتطبيق بعد دقيقة هيحوّله «فايت» قبل ما حد يشوفه.
     */
    @Synchronized
    fun sweepMissed(at: Long = now(), grace: Long = 15 * 60_000L): Int {
        var n = 0
        for (i in items.indices) {
            val p = items[i]
            if (p.state == State.PENDING && at > p.dueAt + grace) {
                items[i] = p.copy(state = State.MISSED)
                n++
            }
        }
        if (n > 0) save()
        return n
    }

    /* ---------------------------------------------------------------- الملف */

    private fun load() {
        val f = file
        if (!f.exists()) return
        val raw = try { f.readText() } catch (_: Throwable) { return }
        var max = 0
        Regex("\\{\"id\":(\\d+),\"text\":\"((?:[^\"\\\\]|\\\\.)*)\",\"dueAt\":(\\d+),\"createdAt\":(\\d+),\"state\":\"(\\w+)\"}")
            .findAll(raw)
            .forEach { m ->
                val text = m.groupValues[2]
                    .replace("\\n", "\n").replace("\\\"", "\"").replace("\\\\", "\\")
                val st = runCatching { State.valueOf(m.groupValues[5]) }.getOrDefault(State.PENDING)
                val id = m.groupValues[1].toInt()
                items.add(Promise(id, text, m.groupValues[3].toLong(), m.groupValues[4].toLong(), st))
                if (id > max) max = id
            }
        nextId = max + 1
    }

    private fun save() {
        try {
            if (!dir.exists()) dir.mkdirs()
            val sb = StringBuilder("{\"v\":1,\"items\":[")
            items.forEachIndexed { i, p ->
                if (i > 0) sb.append(',')
                sb.append("{\"id\":").append(p.id)
                    .append(",\"text\":\"").append(esc(p.text)).append('"')
                    .append(",\"dueAt\":").append(p.dueAt)
                    .append(",\"createdAt\":").append(p.createdAt)
                    .append(",\"state\":\"").append(p.state.name).append('"')
                    .append('}')
            }
            sb.append("]}")
            /* atomic: الملف النصي بيتكتب في tmp وبيتنقل فوق الأصلي، فانقطاع مابيسيبش ملف ناقص. */
            val tmp = File(dir, "promises.json.tmp")
            tmp.writeText(sb.toString())
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        } catch (_: Throwable) {
            /* مفيش رمي من هنا: الفشل في الحفظ مابيوقّعش التطبيق. */
        }
    }

    private fun esc(s: String): String = s
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", "\\n")

    companion object {
        const val MAX = 200
        const val MAX_TEXT = 400

        /**
         * المدخل الوحيد من برّه (زي NovaMemory.handle): أوامر نصية بسيطة على السجل.
         *
         *   promise add <كلام>   يسجّل وعد لو الكلام فيه فعل مستقبلي + وقت
         *   promise due          الوعود اللي وقتها جه
         *   promise list         كل الوعود المفتوحة
         *   promise done <id>    الوعد اتنفّذ
         *   promise cancel <id>  الوعد اتلغى
         *
         * بيرجّع نص جاهز للعرض. مفيش استثناءات بتطلع منه: أي غلط بيبقى رسالة.
         */
        fun handle(dir: File, arg: String, now: Long = System.currentTimeMillis()): String {
            val text = arg.trim()
            if (text.isEmpty()) return "اكتب: promise add|due|list|done|cancel"
            val verb = text.substringBefore(' ').lowercase()
            val rest = text.substringAfter(' ', "").trim()
            val ledger = PromiseLedger(dir, { now })
            return when (verb) {
                "add", "remember" -> {
                    if (rest.isEmpty()) return "اكتب الوعد بعد الكلمة."
                    val due = ledger.extract(rest, now) ?: return "الكلام ده مش وعد: محتاج فعل مستقبلي ووقت معروف."
                    val saved = ledger.add(due, now) ?: return "السجل مليان. لازم يتشال وعد قديم الأول."
                    "تمام، سجّلت وعد رقم ${saved.id}: ${saved.text}"
                }
                "due" -> {
                    val list = ledger.due(now)
                    if (list.isEmpty()) "مفيش وعد وقته جه."
                    else list.joinToString("\n") { "#${it.id} ${it.text}" }
                }
                "list" -> {
                    val list = ledger.all().filter { it.state == State.PENDING }
                    if (list.isEmpty()) "مفيش وعود مفتوحة."
                    else list.joinToString("\n") { "#${it.id} ${it.text}" }
                }
                "done", "cancel" -> {
                    val id = rest.toIntOrNull() ?: return "اكتب رقم الوعد."
                    val state = if (verb == "done") State.DONE else State.CANCELED
                    if (ledger.mark(id, state)) "اتظبط." else "مفيش وعد بالرقم ده."
                }
                else -> "أمر مش معروف: $verb. المتاح: add, due, list, done, cancel"
            }
        }

        /** الأفعال اللي بتتحوّل لوعد لما معاها وقت. */
        val FUTURE = listOf(
            "هبعتلك", "هبعت", "هكلمك", "هفكرك", "هعملك", "هجهزلك", "هراجع", "هرد عليك",
            "هتابع", "هسأل", "هجيبلك", "هخلص", "هبدأ", "هوافيك"
        )
    }
}
