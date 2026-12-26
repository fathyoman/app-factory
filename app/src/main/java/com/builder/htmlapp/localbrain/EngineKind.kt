package com.builder.htmlapp.localbrain

import android.content.Context

/**
 * أي محرك بيشغّل الرد المحلي.
 *
 * كان في التطبيق مسارين كاملين: `GgufBrain` (llama.cpp على ملف .gguf) و`LocalBrain` (LiteRT-LM على
 * ملف .litertlm)، والاتنين بيرجّعوا نفس النوع [LocalBrainManager]. بس مسار الرد
 * (`NovaBrain.askNow` والجوب) كان بيروح على `GgufBrain` بس، فموديل LiteRT-LM المثبّت (Qwen3-1.7B
 * قبل كده، وGemma 4 E2B دلوقت) عمره ما اتسأل — وده اللي كان بيبان كـ«مش محمّل».
 *
 * الاختيار بيتحفظ في نفس prefs التطبيق، والافتراضي **llama.cpp** لأنه اللي شغال فعلًا على أجهزة
 * الناس: القاعدة «أهم حاجة ما تبوظش اللي شغال».
 */
enum class EngineKind(val id: String, val label: String) {
    GGUF("gguf", "llama.cpp (ملفات .gguf)"),
    LITERTLM("litertlm", "LiteRT-LM (ملفات .litertlm)");

    companion object {
        /** القيمة المخزّنة → نوع معروف؛ أي حاجة تانية (فاضية أو مخترعة) ترجع للافتراضي. */
        fun of(id: String?): EngineKind = entries.firstOrNull { it.id == id?.trim() } ?: GGUF
    }
}

object EngineChoice {
    const val PREFS = "nova_parts"
    const val KEY = "engineKind"

    fun get(ctx: Context): EngineKind = try {
        EngineKind.of(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null))
    } catch (t: Throwable) { EngineKind.GGUF }

    fun set(ctx: Context, kind: EngineKind): Boolean = try {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, kind.id).commit()
    } catch (t: Throwable) { false }
}
