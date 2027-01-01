package com.builder.htmlapp.nativeui

/** الأدوات اللي الشات الأصلي بينفّذها بنفسه قبل أي رد. كلها قراءة: مابتغيّرش حاجة على الموبايل. */
enum class NativeTool {
    /* الستة دول بيفتحهم الطلب الحتمي (NativeIntent) وكمان الموديل. */
    STATUS, TIME, BATTERY, STORAGE, RAM, MEMORY,
    /* دول للموديل بس: محتاجة وسايط، والطلب العادي مش بيوصفها. */
    CALC, STATS, MONTE_CARLO, REDACT, SECRET_SCAN, COMPARE, LINK_CHECK, DEVICE_INFO,
    CAPABILITIES, CHECK_ENGINE, DAY_DIGEST, STORAGE_SCAN, LIST_APPS,
    /* تنزيل حزمة من السجل: بيتنادى من الأمر الحتمي («نزّل مهارة كذا»)، مش من الموديل. */
    INSTALL_PACK
}

/**
 * هل الرسالة دي بتطلب حقيقة من الجهاز؟
 *
 * الفكرة مش إن الموديل يختار أداة: الطلب الواضح بيتنفّذ من غير موديل أصلًا (زي ما المشروع
 * بيعمل في المسار الحتمي)، والرد بيتبني على نتيجة الأداة الحقيقية. السبب: رد بيدّعي إنه عمل
 * حاجة وهو ما عملهاش أسوأ من «مش عارف».
 *
 * الملف ده من غير أندرويد بقصد: كل حالات الكلام المصري بتتقاس على الكمبيوتر.
 */
object NativeIntent {

    /** فوق الطول ده الكلام محادثة مش أمر. */
    const val MAX_COMMAND_CHARS = 80

    private val status = listOf(
        "الصوت شغال", "الصوت واقف", "الموديل نازل", "الموديل موجود", "حالتك", "الحاله",
        "الميك شغال", "الميك مسموح", "انت شغال", "شغال ولا", "status"
    )
    private val time = listOf(
        "الساعه", "الوقت", "التاريخ", "تاريخ اليوم", "النهارده كام", "اليوم كام",
        "what time", "the time", "today's date", "date today"
    )
    private val battery = listOf("البطاريه", "بطاريه", "الشحن", "بتشحن", "battery")
    private val storage = listOf("المساحه", "مساحه", "التخزين", "فاضل جيجا", "storage", "disk")
    private val ram = listOf("الرام", "رام", "ram", "ذاكره عشوائيه")
    private val memory = listOf(
        "فاكر", "افتكر", "فاكره", "قلتلك", "قولتلي", "اتكلمنا", "كلمتك", "قبل كده", "امبارح"
    )

    /* تنزيل حزمة: فعل تنزيل + كلمة حزمة، والاتنين لازم يكونوا كلمات. «حمّل» لوحدها مش كفاية
       (حمّل الصفحة)، و«مهارة» لوحدها مش كفاية (عايز أتعلم مهارة). */
    private val installVerbs = listOf("نزل", "نزللي", "نزلي", "حمل", "حمللي", "ثبت", "ثبتلي", "install")
    private val packWords = listOf("مهاره", "مهارات", "حزمه", "حزم", "ثيم", "ثيمات", "باكدج", "pack")

    /** تشكيل بيتشال، الهمزات والياء والتاء بتتوحّد، والأرقام العربية بتتحوّل لأرقام عادية. */
    fun norm(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text) {
            when (ch) {
                in '\u0660'..'\u0669' -> sb.append(('0' + (ch - '\u0660')))
                in '\u06F0'..'\u06F9' -> sb.append(('0' + (ch - '\u06F0')))
                '\u0623', '\u0625', '\u0622', '\u0671' -> sb.append('\u0627')
                '\u0649' -> sb.append('\u064A')
                '\u0629' -> sb.append('\u0647')
                '\u0624' -> sb.append('\u0648')
                '\u0626' -> sb.append('\u064A')
                /* التشكيل بيتشال مش بيتحوّل لمسافة: «السَّاعَة» لازم تبقى «الساعه» كلمة واحدة. */
                in '\u064B'..'\u065F' -> {}
                '\u0670', '\u0640' -> {}
                in '\u0610'..'\u061A' -> {}
                else -> sb.append(ch)
            }
        }
        return sb.toString().lowercase().replace(Regex("\\s+"), " ").trim()
    }

    /**
     * الأداة المطلوبة، أو null لو دي محادثة عادية.
     *
     * شرطين مع بعض، مش واحد:
     *  1. الكلمة تكون **كلمة** في النص مش جزء من كلمة (قبل كده «فاكر» جوه «انت فاكر إننا…» كانت
     *     بتحوّل الدور لتفريغ ذاكرة).
     *  2. الرسالة تكون **سؤال** فعلاً: فيها علامة سؤال أو أداة استفهام. «الوقت ضايع» مش طلب وقت.
     */
    fun match(text: String): NativeTool? {
        val raw = text.trim()
        if (raw.isEmpty() || raw.length > MAX_COMMAND_CHARS) return null
        val t = norm(raw)
        if (t.isEmpty()) return null
        /* التنزيل أمر مش سؤال، فبيتفحص قبل شرط السؤال. */
        if (installRequest(t) != null) return NativeTool.INSTALL_PACK
        if (!questionish(t)) return null
        /* مش كل سؤال فيه كلمة جهاز بيبقى طلب جهاز. «البطارية بتنزل بسرعة، أعمل إيه؟» سؤال
           محتاج رد، مش قراءة نسبة — الأداة كانت بتخطفه وترد «٤٢٪» وتسيب السؤال. */
        if (!pureDeviceQuestion(t)) return null

        fun hit(words: List<String>) = words.any { hasWord(t, it) }

        if (hit(status)) return NativeTool.STATUS
        if (hit(time)) return NativeTool.TIME
        if (hit(battery)) return NativeTool.BATTERY
        if (hit(storage)) return NativeTool.STORAGE
        if (hit(ram)) return NativeTool.RAM
        if (hit(memory)) return NativeTool.MEMORY
        return null
    }

    /**
     * اسم الحزمة المطلوب تنزيلها من كلام عادي، أو null لو الكلام مش طلب تنزيل.
     *
     * «نزّل مهارة أوراد» → «اوراد» · «نزّل الحزمة بتاعة الأوراد» → «اوراد» · «نزّل مهارة» →
     * "" (طلب تنزيل من غير اسم، والرد بيسأل عن الاسم). النص بيرجع **مُنظَّم** (بعد [norm])،
     * عشان البحث في السجل يبقى على نفس الشكل.
     */
    fun installRequest(text: String): String? {
        val t = norm(text)
        if (t.isEmpty()) return null
        /* «ال» بتلزق في الكلمة العربية، فـ«الحزمة» لازم تتقري كلمة «حزمة». */
        fun hit(words: List<String>) = words.any { hasWord(t, it) || hasWord(t, "ال" + it) }
        val verb = installVerbs.firstOrNull { hasWord(t, it) || hasWord(t, "ال" + it) } ?: return null
        val packWord = packWords.firstOrNull { hasWord(t, it) || hasWord(t, "ال" + it) } ?: return null
        val at = t.indexOf(packWord)
        if (at < 0) return null
        /* الاسم هو اللي بعد كلمة الحزمة، ولو مفيش بعدها يبقى اللي قبلها. */
        val afterWord = t.substring(at + packWord.length)
        val beforeWord = t.substring(0, at)
        var name = afterWord.ifBlank { beforeWord }
        for (noise in listOf("من", "بتاع", "بتاعه", "بتاعت", "الجديده", "الجديد", "دلوقتي", "لو سمحت")) {
            name = name.replace(Regex("(^|\\s)" + Regex.escape(noise) + "($|\\s)"), " ")
        }
        name = name.replace(verb, " ")
        name = name.replace(Regex("(^|\\s)ال"), " ")
        return name.replace(Regex("\\s+"), " ").trim()
    }

    private val questionWords = listOf(
        "كام", "قد ايه", "قدايه", "ايه", "هل", "فين", "امتي", "ازاي"
    )

    /** كلمات معناها «انصحني/إيه أعمل» — معاها الأداة مابتخطفش الكلام. */
    private val adviceWords = listOf(
        "اعمل ايه", "ازاي", "ليه", "تنصحني", "انصحني",
        "بتنزل", "بيسخن", "بتخلص", "بتهنج", "مش عارف", "افضل", "ايه الحل"
    )

    /** عدد كلمات الرسالة بعد التطبيع. */
    fun wordCount(t: String): Int = t.split(" ").count { it.isNotBlank() }

    /**
     * سؤال جهاز «خالص»: مفيش كلمة نصيحة، وقصير (٥ كلمات أو أقل). أطول من كده = فيه كلام تاني،
     * والموديل هو اللي يرد.
     */
    fun pureDeviceQuestion(t: String): Boolean {
        if (adviceWords.any { t.contains(norm(it)) }) return false
        return wordCount(t) <= 5
    }

    /** سؤال فعلي: علامة سؤال، أو أداة استفهام كلمة. */
    fun questionish(t: String): Boolean {
        if (t.contains("?") || t.contains("؟")) return true
        return questionWords.any { hasWord(t, it) }
    }

    /** الكلمة موجودة ككلمة: قبلها بداية أو مش حرف، وبعدها نهاية أو مش حرف. */
    fun hasWord(text: String, word: String): Boolean {
        var from = 0
        while (true) {
            val i = text.indexOf(word, from)
            if (i < 0) return false
            val before = if (i == 0) ' ' else text[i - 1]
            val afterIdx = i + word.length
            val after = if (afterIdx >= text.length) ' ' else text[afterIdx]
            if (!before.isLetter() && !after.isLetter()) return true
            from = i + 1
        }
    }
}
