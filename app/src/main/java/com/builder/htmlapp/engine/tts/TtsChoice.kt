package com.builder.htmlapp.engine.tts

/**
 * Which offline voice speaks, and what happens when the chosen one is not installed.
 *
 * The rule the owner set: the model is chosen in one place (TtsPins), a model that is not installed
 * does not silently speak with something else, and the app says which voice it used. KemeTone stays
 * the working path until the Egyptian model's files and front end are actually on the phone, so this
 * answers with the fallback and the reason instead of pretending the new voice is ready.
 */
object TtsChoice {

    /** The backend names the app can report. Plain strings so the panel can show them as they are. */
    const val TINY_VOCA = "tiny-voca"
    const val KEMETONE = "kemetone"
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
     * [tinyVocaReady] is true only when the model files are on disk, verified, and the runtime loaded;
     * [kemetoneReady] is the working voice that is already in the app.
     */
    fun select(storedId: String?, tinyVocaReady: Boolean, kemetoneReady: Boolean): Selection {
        val asked = (storedId ?: "").trim()
        val model = TtsPins.byId(asked)
        val fellBack = asked.isNotEmpty() && model == null
        val chosen = model ?: TtsPins.default()

        /* A stale setting is said out loud even when the voice that ends up speaking is ready. */
        val stale = if (fellBack) {
            "الإعداد كان على «" + asked + "» ومش موجود في السجل، فرجعت للافتراضي. "
        } else ""
        if (chosen.id == TtsPins.EGYPTIAN.id && tinyVocaReady) {
            return Selection(chosen.id, TINY_VOCA, fellBack, stale + "الصوت المصري الجديد جاهز.")
        }
        if (kemetoneReady) {
            val why = if (fellBack) {
                stale.trim()
            } else if (chosen.id == TtsPins.EGYPTIAN.id) {
                "الصوت المصري الجديد مش منزّل ولا متحقق منه."
            } else {
                "الموديل «" + chosen.id + "» مش جاهز."
            }
            return Selection(chosen.id, KEMETONE, fellBack, why + " هتكلم بصوت KemeTone الشغال.")
        }
        return Selection(
            chosen.id, NONE, fellBack,
            "مفيش صوت أوفلاين جاهز: الصوت المصري مش منزّل، وKemeTone مش جاهز."
        )
    }

    /** True when the answer is a real offline voice, not a fallback that has to be said out loud. */
    fun isRequestedVoice(sel: Selection): Boolean =
        sel.backend == TINY_VOCA && sel.modelId == TtsPins.default().id && !sel.fellBackToDefault
}
