package com.builder.htmlapp.see

/**
 * Model-free control vocabulary for the live agent.
 *
 * This parser is deliberately pure: it makes no network/model calls and can be tested on the JVM.
 * The service must execute these commands before routing ordinary speech to an agent/model.
 */
object ImmediateVoiceCommands {
    enum class Kind {
        STOP, WAIT, RESUME, SILENCE, CLOSE_APP, STOP_ALL, STATUS, SPLIT_SCREEN, NONE
    }

    data class Command(val kind: Kind, val original: String)

    private val folds = mapOf(
        'أ' to 'ا', 'إ' to 'ا', 'آ' to 'ا', 'ٱ' to 'ا',
        'ة' to 'ه', 'ى' to 'ي', 'ئ' to 'ي', 'ؤ' to 'و'
    )

    fun normalize(value: String): String = buildString(value.length) {
        value.trim().lowercase().forEach { append(folds[it] ?: it) }
    }.replace(Regex("[ًٌٍَُِّْـ؟?!،,.؛:]+"), "")
        .replace(Regex("\\s+"), " ")

    fun parse(value: String): Command {
        val n = normalize(value)
        val kind = when {
            n.isEmpty() -> Kind.NONE
            n in setOf("وقف", "وقفي", "اقف", "اقفي", "اقفلي", "وقف فوري", "الغاء", "إلغاء") ||
                n.startsWith("وقف نوفا") || n.startsWith("اقفلي نوفا") -> Kind.STOP
            n in setOf("استنى", "استني", "انتظر", "انتظري", "وقف مؤقت", "استنى شويه") -> Kind.WAIT
            n in setOf("كمل", "كملي", "تابع", "تابعي", "استانف", "استانفي", "ارجع كمل") -> Kind.RESUME
            n in setOf("اسكت", "اسكتي", "اسكتي يا نوفا", "اسكت يا نوفا", "اسكتي خالص") -> Kind.SILENCE
            n in setOf("اقفل التطبيق", "اقفلي التطبيق", "اخرج من التطبيق", "اخرجي من التطبيق") -> Kind.CLOSE_APP
            n in setOf("اقفل الكل", "اقفلي الكل", "وقف الكل", "الغاء الكل", "الغى الكل") -> Kind.STOP_ALL
            n in setOf("بتعمل ايه", "بتعملي ايه", "ايه اللي بتعمليه", "حالة التنفيذ", "قولي الحالة") -> Kind.STATUS
            n in setOf("شاشة مقسومة", "الشاشه مقسومه", "التطبيقين", "ايه في الشاشتين", "اقري الشاشتين") -> Kind.SPLIT_SCREEN
            else -> Kind.NONE
        }
        return Command(kind, value.trim())
    }
}
