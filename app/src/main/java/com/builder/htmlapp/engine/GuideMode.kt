package com.builder.htmlapp.engine

/**
 * The third answer to "should Nova press this?".
 *
 * Until now a press was run or refused. MuseDive's guide mode (Jusvoq, MIT) adds the answer that fits
 * a phone you do not trust yet: Nova finds the control, marks it, and the person presses it. The same
 * switch also carries a preview that marks without teaching.
 *
 * Pure: the mode arrives as a string from settings, and the decision is a function of it.
 */
object GuideMode {

    /** [EXECUTE]: as before. [GUIDE]: mark the control and wait for the person. [PREVIEW]: mark only. */
    enum class Mode { EXECUTE, GUIDE, PREVIEW }

    const val KEY = "nova_guide"

    @JvmStatic
    fun from(raw: String?): Mode = when (raw?.trim()?.lowercase()) {
        "guide" -> Mode.GUIDE
        "preview" -> Mode.PREVIEW
        else -> Mode.EXECUTE
    }

    /** True when Nova is allowed to press by itself. */
    @JvmStatic
    fun presses(mode: Mode): Boolean = mode == Mode.EXECUTE

    /** True when the control should be marked on the screen for the person. */
    @JvmStatic
    fun marks(mode: Mode): Boolean = mode == Mode.GUIDE || mode == Mode.PREVIEW

    /** The line shown next to the mark: what to do with it. */
    @JvmStatic
    fun hint(mode: Mode, label: String): String = when (mode) {
        Mode.GUIDE -> "دوس هنا" + if (label.isBlank()) "" else ": " + label
        Mode.PREVIEW -> "هنا كان هيدوس" + if (label.isBlank()) "" else ": " + label
        Mode.EXECUTE -> ""
    }
}
