package com.builder.htmlapp.nativeui

/**
 * الأزرار اللي تظهر على سطر موديل — قرار واحد بيتقري في مكان واحد.
 *
 * ليه ده ملف لوحده: الغلط هنا مش غلط شكل، هو زر بيمسح ملف جيجابايت أو زر «نزّل» على موديل
 * مش من إدارة `BrainPins` (زي LiteRT-LM) فمابيعملش حاجة. القواعد:
 *  - اللي بينزل: «إلغاء» بس. مفيش «امسح» على ملف لسه بينزل.
 *  - اللي جاهز: «امسح»، و«اختار» لو مش هو المختار أصلًا.
 *  - اللي مش جاهز ومش بينزل: «نزّل» لو من إدارة التيّرز؛ وغيره ولا حاجة.
 */
enum class BrainAction { DOWNLOAD, CANCEL, DELETE, CHOOSE }

object BrainActions {

    /** الأزرار اللي ليها معنى على السطر ده، بالترتيب اللي بيتعرض بيه. */
    fun actions(row: NativeModels.Row): List<BrainAction> = when {
        /* السطر اللي مش من إدارة التيّرز (LiteRT-LM) مالوش أي زر: «امسح» عليه بيمسح ملف
           التيّرز اللي جنبه، و«اختار» بيغيّر حاجة مش بتتغيّر من هنا. */
        !row.managed -> emptyList()
        row.downloading -> listOf(BrainAction.CANCEL)
        row.ready -> buildList {
            if (!row.chosen) add(BrainAction.CHOOSE)
            add(BrainAction.DELETE)
        }
        else -> listOf(BrainAction.DOWNLOAD)
    }

    fun label(a: BrainAction): String = when (a) {
        BrainAction.DOWNLOAD -> "نزّل"
        BrainAction.CANCEL -> "إلغاء"
        BrainAction.DELETE -> "امسح"
        BrainAction.CHOOSE -> "اختار"
    }

    /** المسح بدوستين: دوسة واحدة مايمسحش ملف جيجابايت. */
    fun needsConfirm(a: BrainAction): Boolean = a == BrainAction.DELETE

    /** سطر الموديل: الاسم، الحجم، الرام، والحالة — الحالة من الرد مش من تخمين. */
    fun rowLine(row: NativeModels.Row): String {
        val parts = ArrayList<String>(4)
        if (row.sizeText.isNotBlank()) parts.add(row.sizeText)
        if (row.ramText.isNotBlank()) parts.add("رام " + row.ramText)
        if (row.stateText.isNotBlank()) parts.add(row.stateText)
        if (row.downloading && row.percent in 1..99) parts.add(row.percent.toString() + "%")
        return parts.joinToString(" · ")
    }

    /** «شغال دلوقتي»: التير المحمّل فعلًا، وإلا السطر بيقول إن مفيش محرك محمّل. */
    fun runningLine(runningTier: String, why: String): String = when {
        runningTier.isNotBlank() -> "شغال دلوقتي: " + runningTier
        why.isNotBlank() -> "مفيش محرك محمّل — " + why
        else -> "مفيش محرك محمّل"
    }

    fun engineLine(engine: String): String = "المحرك: " + when (engine) {
        "LITERTLM" -> "LiteRT-LM"
        "GGUF" -> "llama.cpp"
        else -> engine
    }

    fun ramLine(freeRamText: String): String =
        if (freeRamText.isBlank()) "" else "الرام الفاضي على الموبايل: " + freeRamText
}
