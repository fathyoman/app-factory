package com.builder.htmlapp.engine.tts

/**
 * Which offline voice speaks, and what happens when the chosen one is not installed.
 *
 * The owner's rule (2026-12-30): one voice path — tiny-voca — and three voices, Levantine by
 * default, then Saudi, then Egyptian. KemeTone/Piper is out of the app, and Gemini and the
 * MSA (Nabra) voice are out of the list, so there is no second engine to fall back to any more.
 *
 * That makes the rule simpler than it was: a voice that is not on the phone does not speak, and the
 * app says so in the owner's words. A silent switch to another engine would be the same lie as a
 * screen that says a voice is ready while a different voice is what he hears.
 */
object TtsChoice {

    /** The backend names the app can report. Plain strings so the panel can show them as they are. */
    const val TINY_VOCA = "tiny-voca"

    /** Nothing can speak: the chosen voice is not installed, and there is no fallback engine. */
    const val NONE = "none"

    data class Selection(
        /** The model the settings asked for, after checking it exists in the registry. */
        val modelId: String,
        /** Which backend will actually speak. */
        val backend: String,
        /** True when the stored id was not in the registry and the default was used instead. */
        val fellBackToDefault: Boolean,
        /** One line for the report: why this backend, in the owner's language. */
        val reason: String
    )

    /**
     * [storedId] is what the settings hold (may be null, empty, or an id from an older build).
     * [tinyVocaReady] is true only when the model files are on disk, verified, and the runtime loaded.
     */
    fun select(storedId: String?, tinyVocaReady: Boolean): Selection {
        val asked = (storedId ?: "").trim()
        val model = TtsPins.byId(asked)
        val fellBack = asked.isNotEmpty() && model == null
        val chosen = model ?: TtsPins.default()

        /* A stale setting is said out loud even when the voice that ends up speaking is ready. */
        val stale = if (fellBack) {
            "الإعداد كان على «" + asked + "» ومش موجود في السجل، فرجعت للافتراضي. "
        } else ""
        if (tinyVocaReady) {
            return Selection(chosen.id, TINY_VOCA, fellBack, stale + "الصوت «" + chosen.label + "» جاهز.")
        }
        return Selection(
            chosen.id, NONE, fellBack,
            stale + "الصوت «" + chosen.label + "» مش منزّل على الجهاز. مش هتكلم بصوت تاني — نزّله من الإعدادات."
        )
    }

    /** True when the answer is a real offline voice, not a fallback that has to be said out loud. */
    fun isRequestedVoice(sel: Selection): Boolean =
        sel.backend == TINY_VOCA && sel.modelId == TtsPins.default().id && !sel.fellBackToDefault
}
