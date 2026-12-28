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

/**
 * The order a switch follows: stop what is running, then save the choice.
 *
 * Saving first left the running engine and its heavy-model slot in place, so the local replies died
 * after a switch until the app was restarted: the new choice was stored, the old manager kept the
 * slot, and nothing ever opened the other engine.
 */
object EngineSwitch {
    fun apply(kind: EngineKind, stop: () -> Unit, save: (EngineKind) -> Boolean): Boolean {
        /* The stop runs even when the save fails: an engine that is no longer the choice must not keep
           answering, and a failed save leaves the old value in the prefs, which is the one to reload. */
        try { stop() } catch (_: Throwable) { }
        return save(kind)
    }
}

/**
 * Runs expensive engine shutdown away from the WebView bridge thread.
 * A JavaScriptInterface method is synchronous from the page's point of view; closing a
 * memory-mapped/native model there freezes painting and input until JNI returns.
 */
class EngineSwitchTask {
    @Volatile var running: Boolean = false
        private set
    @Volatile var lastError: String? = null
        private set
    private val lock = Any()

    fun start(
        kind: EngineKind,
        executor: java.util.concurrent.Executor,
        stop: () -> Unit,
        save: (EngineKind) -> Boolean,
        onComplete: (Boolean, String?) -> Unit
    ): Boolean {
        synchronized(lock) {
            if (running) return false
            running = true
            lastError = null
        }
        try {
            executor.execute {
                var error: String? = null
                try { stop() } catch (t: Throwable) {
                    error = t.javaClass.simpleName + ": " + (t.message ?: "engine shutdown failed")
                }
                val saved = if (error == null) {
                    try { save(kind) } catch (t: Throwable) {
                        error = t.javaClass.simpleName + ": " + (t.message ?: "saving engine choice failed")
                        false
                    }
                } else false
                if (error == null && !saved) error = "تعذر حفظ اختيار المحرك."
                synchronized(lock) {
                    lastError = error
                    running = false
                }
                try { onComplete(saved && error == null, error) } catch (_: Throwable) { }
            }
        } catch (t: Throwable) {
            val reason = t.javaClass.simpleName + ": " + (t.message ?: "could not schedule engine switch")
            synchronized(lock) {
                lastError = reason
                running = false
            }
            try { onComplete(false, reason) } catch (_: Throwable) { }
            return false
        }
        return true
    }
}

object EngineReady {
    /**
     * Whether the chosen engine's own file is on the phone. The old check read the GGUF file whatever
     * engine was chosen, so with LiteRT-LM chosen and a Gemma file on disk the screen said "not
     * downloaded" and the local path was closed for a file that was there.
     */
    fun forKind(kind: EngineKind, ggufReady: () -> Boolean, litertlmReady: () -> Boolean): Boolean =
        when (kind) {
            EngineKind.GGUF -> ggufReady()
            EngineKind.LITERTLM -> litertlmReady()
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
