package com.builder.htmlapp.engine

/**
 * بوابة الموافقة على الأفعال. الفكرة من رفيق (Agent Flow Harness)، مكتوبة من الأول لنوفا.
 *
 * السؤال اللي بتجاوب عليه مش «مين بينادي» — ده شغل TrustedCaller قبلها — لكن «هل صاحب الجهاز
 * وافق على نوع الفعل ده؟». عشان كده التصنيف مش اسم أداة: إرسال، حذف، فلوس، ملفات، أوامر، ويب،
 * تطبيقات، كمبيوترات. كل تصنيف ليه حالة واحدة من تلاتة: مسموح، بيسأل، ممنوع.
 *
 * القواعد بشكل (تصنيف، مورد، حالة)، وآخر قاعدة مطابقة هي اللي تحكم. المورد إما "*" (أي مورد)،
 * أو اسم بالظبط، أو بادئة تنتهي بـ"*" زي "com.whatsapp*". جواب «دايماً» على سؤال بيتحول لقاعدة
 * دايمة بتتخزن (GateLoad/GateSave) وبتفضل بعد ما التطبيق يقفل.
 *
 * حاجتين فوق القواعد كلها:
 *  1. الفلوس ممنوعة نهائي. مفيش قاعدة تقدر تسمح بيها، ومفيش سؤال بيطلع عنها. ده مش استثناء على
 *     «آخر قاعدة تحكم» بالهوا: نوفا مبنية على إن الفلوس خط أحمر (README + MoneyRefusalE2ETest)،
 *     وقاعدة «دايماً» لو قدرت تسمح بالفلوس تبقى باب خلفي.
 *  2. قراءة ملف فيه أسرار بتسأل دايماً، مهما كانت القاعدة أو حالة التصنيف. لو القاعدة ممنوعة
 *     بتفضل ممنوعة (الممنوع أقوى من السؤال)، ولو مسموحة بترتفع لسؤال.
 *
 * الترتيب (بوابة → سؤال → تنفيذ) مش مكتوب هنا: مكتوب مرة واحدة في [NovaActions.invoke].
 */
enum class GateCategory(val ar: String) {
    SEND("إرسال"),
    DELETE("حذف"),
    MONEY("فلوس"),
    FILES("ملفات"),
    COMMANDS("أوامر"),
    WEB("ويب"),
    APPS("تطبيقات"),
    COMPUTERS("كمبيوترات"),
    /* إنشاء أداة/مهارة جديدة. دي كانت الثغرة (٢٤ ديسمبر): make_tool بتنشئ أداة من غير كارت إذن،
       والأداة بعد كده بتشتغل لوحدها — فالبوابة لازم تسأل قبل الإنشاء نفسه. */
    TOOLS("أدوات")
}

/** حالة التصنيف، ونتيجة القاعدة. تلات حالات بس، زي ما الاتفاق. */
enum class GateState(val ar: String) {
    ALLOWED("مسموح"),
    ASK("بيسأل"),
    BLOCKED("ممنوع")
}

/** نوع الفعل على المورد: قراءة، كتابة، تنفيذ. */
enum class GateEffect { READ, WRITE, EXECUTE }

/**
 * قاعدة واحدة. آخر قاعدة مطابقة في القايمة هي اللي تحكم.
 *
 * [args] بيخلي القاعدة ضيقة زي موافقة «مرة واحدة» بالظبط: قاعدة بوسايط معناها إنها تحكم على فعل
 * بنفس الوسايط دي بس، وأي تغيير في أي وسيط بيرجّع السؤال. قاعدة من غير وسايط هي قاعدة على
 * التصنيف/المورد كله (زي اللي بتتكتب من شاشة الإعدادات).
 */
data class GateRule(
    val category: GateCategory,
    val resource: String,
    val state: GateState,
    val args: Map<String, String> = emptyMap()
)

/** السؤال اللي بيتعرض على صاحب الجهاز. */
class GateQuestion(
    val action: String,
    val category: GateCategory,
    val resource: String,
    val effect: GateEffect,
    /** وسايط الفعل زي ما جت، عشان الصفحة تعيد نفس النداء بعد الموافقة. */
    val args: Map<String, String> = emptyMap(),
    /** ليه بيتسأل، لو السبب مش التصنيف: وسيط مش من كلام صاحب الجهاز مثلًا. */
    val note: String = ""
) {
    /** نص السؤال. بيعرض الوسايط اللي المستخدم بيوافق عليها، مش اسم الأداة بس. */
    fun text(): String {
        val what = when (effect) {
            GateEffect.READ -> "يقرا"
            GateEffect.WRITE -> "يكتب في"
            GateEffect.EXECUTE -> "ينفّذ على"
        }
        val head = "نوفا عايزة $what «$resource» (${category.ar})."
        val tail = if (note.isBlank()) "" else "\n" + note
        if (args.isEmpty()) return "$head$tail أوافق؟"
        val detail = args.entries
            .sortedBy { it.key }
            .joinToString("، ") { (k, v) ->
                val t = if (v.length > 120) v.take(120) + "…" else v
                "$k = $t"
            }
        return "$head$tail\nالتفاصيل: $detail\nأوافق؟"
    }
}

/** جواب صاحب الجهاز: مرة واحدة، دايماً، أو رفض. */
enum class GateAnswer { ONCE, ALWAYS, REJECT }

/** نتيجة القرار. [rule] فهرس القاعدة اللي حكمت، أو -1 لو الحكم جه من حالة التصنيف. */
class GateDecision(val state: GateState, val rule: Int, val why: String)

/** مخزن القواعد الدايمة. على التليفون: SharedPreferences. في التست: ذاكرة. */
fun interface GateLoad {
    fun read(): String
}

fun interface GateSave {
    fun write(text: String)
}

/** ملفات الأسرار: قراءتها بتسأل دايماً. */
object SecretFiles {
    private val patterns = listOf(
        Regex("(^|/)\\.env(\\.[^/]*)?$", RegexOption.IGNORE_CASE),
        Regex("(^|/)\\.ssh(/|$)", RegexOption.IGNORE_CASE),
        Regex("(^|/)(id_rsa|id_dsa|id_ecdsa|id_ed25519)(\\.pub)?$", RegexOption.IGNORE_CASE),
        Regex("(^|/)(credentials|secrets?|passwords?|tokens?)(\\.[^/]*)?$", RegexOption.IGNORE_CASE),
        Regex("\\.(pem|p12|pfx|jks|keystore|key|kdbx)$", RegexOption.IGNORE_CASE),
        Regex("(^|/)nova-memory\\.enc$", RegexOption.IGNORE_CASE),
        Regex("(^|/)nova_memkey(\\.[^/]*)?$", RegexOption.IGNORE_CASE),
        Regex("(^|/)shared_prefs(/|$)", RegexOption.IGNORE_CASE)
    )

    /** True لو المسار شكله ملف أسرار (مفاتيح، .env، كلمات سر، ملف ذاكرة نوفا المشفّر). */
    fun isSecret(resource: String): Boolean {
        val r = resource.trim().replace('\\', '/')
        if (r.isEmpty()) return false
        return patterns.any { it.containsMatchIn(r) }
    }
}

class PermissionGate(
    private val from: GateLoad = GateLoad { "" },
    private val to: GateSave = GateSave { }
) {

    companion object {
        const val MAX_RULES = 200
        const val HEADER = "nova-gate-1"

        /**
         * الحالة الافتراضية لكل تصنيف قبل أي قاعدة. مختارة إنها تحافظ على سلوك نوفا النهاردة:
         * الملفات والويب والتطبيقات والإرسال شغالين زي ما هم (الإرسال نفسه بيتحول لمسودة،
         * والمستخدم بيدوس إرسال)، الحذف والكمبيوترات بيسألوا، والفلوس ممنوعة.
         */
        /**
         * بصمة الوسايط: مفاتيح وقيم، مرتبة، وبأطوال صريحة عشان ما يحصلش لبس بين ("a","bc")
         * و("ab","c")، ولا بين وسيط فيه & ووسيطين.
         */
        fun fingerprint(args: Map<String, String>): String {
            val sb = StringBuilder()
            for ((k, v) in args.toSortedMap()) {
                sb.append(k.length).append(':').append(k).append(v.length).append(':').append(v)
            }
            return sb.toString()
        }

        fun defaultState(category: GateCategory): GateState = when (category) {
            GateCategory.MONEY -> GateState.BLOCKED
            GateCategory.DELETE -> GateState.ASK
            GateCategory.COMPUTERS -> GateState.ASK
            GateCategory.SEND -> GateState.ALLOWED
            // الملفات مسموحة: أخطر حاجة فيها (قراءة ملف أسرار) بتسأل فوق القواعد أصلاً،
            // فمش محتاجين سؤال على كل حفظ ملف وكل تنزيل موديل.
            GateCategory.FILES -> GateState.ALLOWED
            // تنفيذ شل بصلاحية 2000 يستاهل سؤال، حتى لو AccessPolicy سمحت بالأمر.
            GateCategory.COMMANDS -> GateState.ASK
            GateCategory.WEB -> GateState.ALLOWED
            GateCategory.APPS -> GateState.ALLOWED
            /* الإنشاء بيسأل دايماً: الأداة بتفضل تشتغل بعد كده من غير سؤال، فالسؤال مكانه هنا. */
            GateCategory.TOOLS -> GateState.ASK
        }
    }

    private val rules = ArrayList<GateRule>()

    init {
        load(from.read())
    }

    /** القواعد الحالية، الأقدم الأول. العرض في الواجهة بيقرا من هنا. */
    @Synchronized
    fun rules(): List<GateRule> = rules.toList()

    /**
     * الحكم على فعل. [resource] ممكن يكون مسار، اسم حزمة، رقم، أو اسم مورد.
     * آخر قاعدة مطابقة تحكم؛ لو مفيش قاعدة، حالة التصنيف.
     */
    @Synchronized
    fun decide(
        category: GateCategory,
        resource: String,
        effect: GateEffect,
        args: Map<String, String> = emptyMap()
    ): GateDecision {
        val r = resource.trim().ifEmpty { "*" }
        val fp = fingerprint(args)
        if (category == GateCategory.MONEY) {
            return GateDecision(GateState.BLOCKED, -1, "الفلوس خط أحمر: مفيش قاعدة بتسمح بيها")
        }
        /* إنشاء أداة بيسأل مهما كانت القواعد: قاعدة «دايماً» على TOOLS تبقى باب خلفي ينشئ أدوات
           من غير كارت. السؤال بيتخطى بس لما المستخدم نفسه يدوس «ثبّت». */
        if (category == GateCategory.TOOLS) {
            return GateDecision(GateState.ASK, -1, "إنشاء أداة بيسأل دايماً: الأداة بتشتغل بعد كده من غيرك")
        }
        val secretRead = category == GateCategory.FILES && effect == GateEffect.READ && SecretFiles.isSecret(r)
        var base: GateDecision? = null
        for (i in rules.indices.reversed()) {
            val rule = rules[i]
            if (rule.category != category) continue
            if (!matches(rule.resource, r)) continue
            /* قاعدة مربوطة بوسايط بتحكم على نفس الوسايط بس. */
            if (rule.args.isNotEmpty() && fingerprint(rule.args) != fp) continue
            base = GateDecision(rule.state, i, "قاعدة #${i + 1}: ${rule.category.ar} ${rule.resource} ${rule.state.ar}")
            break
        }
        val decided = base ?: GateDecision(defaultState(category), -1, "حالة ${category.ar}: ${defaultState(category).ar}")
        if (!secretRead) return decided
        // فوق كل حاجة: ملف فيه أسرار بيتسأل عنه دايماً. الممنوع بيفضل ممنوع، والمسموح بيترفع لسؤال.
        return when (decided.state) {
            GateState.ALLOWED -> GateDecision(GateState.ASK, decided.rule, "ملف أسرار: بيسأل دايماً")
            else -> decided
        }
    }

    /**
     * بيسجل قاعدة دايمة (جواب «دايماً»). الفلوس مش بتتسجل أبداً.
     * بيرجع false لو التصنيف فلوس أو لو التخزين فشل.
     */
    @Synchronized
    fun remember(
        category: GateCategory,
        resource: String,
        state: GateState,
        args: Map<String, String> = emptyMap()
    ): Boolean {
        if (category == GateCategory.MONEY) return false
        val r = resource.trim().ifEmpty { "*" }
        val scoped = if (args.isEmpty()) emptyMap() else args.toSortedMap().toMap()
        rules.add(GateRule(category, r, state, scoped))
        while (rules.size > MAX_RULES) rules.removeAt(0)
        to.write(serialize())
        return true
    }

    /** بيمسح قاعدة واحدة بالرقم (رقمها في [rules]، من 0). */
    @Synchronized
    fun revoke(index: Int): Boolean {
        if (index !in rules.indices) return false
        rules.removeAt(index)
        to.write(serialize())
        return true
    }

    @Synchronized
    fun clear() {
        rules.clear()
        to.write(serialize())
    }

    @Synchronized
    fun serialize(): String {
        val sb = StringBuilder(HEADER).append('\n')
        for (r in rules) {
            sb.append(r.category.name).append('\t').append(r.state.name).append('\t').append(r.resource)
            if (r.args.isNotEmpty()) sb.append('\t').append(encodeArgs(r.args))
            sb.append('\n')
        }
        return sb.toString().trimEnd('\n')
    }

    /** بيقرا القواعد. أي سطر مش مفهوم بيتشال، وأي قاعدة فلوس بتتشال، وما بترميش استثناء. */
    @Synchronized
    fun load(data: String) {
        rules.clear()
        for (line in data.lineSequence()) {
            val l = line.trim()
            if (l.isEmpty() || l == HEADER || l.startsWith("#")) continue
            val f = l.split('\t')
            if (f.size < 3) continue
            val category = GateCategory.values().firstOrNull { it.name == f[0] } ?: continue
            if (category == GateCategory.MONEY || category == GateCategory.TOOLS) continue
            val state = GateState.values().firstOrNull { it.name == f[1] } ?: continue
            val resource = f[2].trim()
            if (resource.isEmpty()) continue
            val args = if (f.size >= 4) decodeArgs(f[3]) else emptyMap()
            rules.add(GateRule(category, resource, state, args))
        }
        while (rules.size > MAX_RULES) rules.removeAt(0)
    }

    /** وسايط القاعدة في التخزين: (مفتاح، قيمة) بفواصل مش ممكن تظهر في الوسايط نفسها. */
    private fun encodeArgs(args: Map<String, String>): String =
        args.toSortedMap().entries.joinToString("\u0001") { it.key + "\u0002" + it.value }

    private fun decodeArgs(text: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (pair in text.split('\u0001')) {
            if (pair.isEmpty()) continue
            val cut = pair.indexOf('\u0002')
            if (cut <= 0) continue
            out[pair.substring(0, cut)] = pair.substring(cut + 1)
        }
        return out
    }

    private fun matches(pattern: String, resource: String): Boolean {
        if (pattern == "*") return true
        if (pattern.equals(resource, ignoreCase = true)) return true
        if (pattern.endsWith("*")) {
            val head = pattern.dropLast(1)
            return head.isNotEmpty() && resource.regionMatches(0, head, 0, head.length, ignoreCase = true)
        }
        return false
    }
}
