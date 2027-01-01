package com.builder.htmlapp.nativeui

/** الأدوات اللي الشات الأصلي بينفّذها بنفسه قبل أي رد. كلها قراءة: مابتغيّرش حاجة على الموبايل. */
enum class NativeTool {
    /* الستة دول بيفتحهم الطلب الحتمي (NativeIntent) وكمان الموديل. */
    STATUS, TIME, BATTERY, STORAGE, RAM, MEMORY,
    /* دول للموديل بس: محتاجة وسايط، والطلب العادي مش بيوصفها. */
    CALC, STATS, MONTE_CARLO, REDACT, SECRET_SCAN, COMPARE, LINK_CHECK, DEVICE_INFO,
    CAPABILITIES, CHECK_ENGINE, DAY_DIGEST, STORAGE_SCAN, LIST_APPS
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
        if (!questionish(t)) return null

        fun hit(words: List<String>) = words.any { hasWord(t, it) }

        if (hit(status)) return NativeTool.STATUS
        if (hit(time)) return NativeTool.TIME
        if (hit(battery)) return NativeTool.BATTERY
        if (hit(storage)) return NativeTool.STORAGE
        if (hit(ram)) return NativeTool.RAM
        if (hit(memory)) return NativeTool.MEMORY
        return null
    }

    private val questionWords = listOf(
        "كام", "قد ايه", "قدايه", "ايه", "هل", "فين", "امتي", "ازاي"
    )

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
