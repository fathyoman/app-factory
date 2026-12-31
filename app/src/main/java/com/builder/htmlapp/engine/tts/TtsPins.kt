package com.builder.htmlapp.engine.tts

/**
 * One offline voice: the model files, their exact size and hash, and which voice is the default.
 *
 * This is the single definition of "which voice does Nova use offline", the same way BrainPins is the
 * single definition of the local brain. The TTS backend reads it; nothing else names a model file.
 *
 * Sizes and hashes were read from the Hugging Face API on 2026-12-20, not from memory:
 *   oddadmix/tiny-voca-neural-egyptian-code-switching @ 608ae27657690b44f18559a44f68b743e7c5604e
 *     tiny-voca-neural-egyptian-fp32.onnx   27_285_164 B  f3099dc0…6a64  (lfs sha256)
 *     espeak-ng-arz.tar.gz                  54_125_348 B  d6d1c644…030f  (lfs sha256)
 *     config.json                                1_086 B  size only
 * The card reports apache-2.0 for the model. config.json carries no sha256: Hugging Face returns a
 * git blob id for it, not a sha256, so it is pinned by size here and verified by size on download.
 * Writing a 40-hex blob id into a sha256 field would be a false claim, which is why it is empty.
 *
 * The phonemiser that turns Egyptian Arabic text into the tokens this model expects is an espeak-ng
 * fork under GPL-3.0 (espeak-ng-arz.tar.gz above). Nova already ships espeak-ng inside the Piper
 * voice, so this is not a new licence obligation, but NOTICES has to say it is a modified fork.
 */
object TtsPins {

    const val HOST = "huggingface.co"

    /** A file the voice needs, with the size it must have and, when known, its sha256. */
    data class TtsFile(val name: String, val bytes: Long, val sha256: String) {
        fun url(model: TtsModel): String = "https://${TtsPins.HOST}/${model.repo}/resolve/${model.revision}/$name"

        /** True when this file can be checked by hash and not only by size. */
        fun hasHash(): Boolean = sha256.length == 64

        fun shortHash(): String = if (hasHash()) sha256.take(8) else "size-only"
    }

    /** A voice inside the model. [voice] is the integer the graph takes as its `voice` input. */
    data class TtsVoice(val id: String, val voice: Int, val label: String)

    data class TtsModel(
        val id: String,
        val label: String,
        val repo: String,
        val revision: String,
        val license: String,
        val sampleRate: Int,
        val files: List<TtsFile>,
        val voices: List<TtsVoice>,
        val defaultVoice: String,
        /** Folder under the app's private files dir; the backend reads nothing outside it. */
        val dir: String,
        /** What this voice is, and what is wrong with it, in one line for the report. */
        val note: String,
        /** Pronunciation rate the owner picked for this voice; 1.0 is the model's own pace. */
        val speed: Float = 1.0f,
        /** Pitch spread the graph is asked for; above 1.0 the intonation moves more. */
        val pitchRange: Float = 1.0f
    ) {
        fun file(name: String): TtsFile? = files.firstOrNull { it.name == name }

        fun onnx(): TtsFile? = files.firstOrNull { it.name.endsWith(".onnx") }

        fun voiceValue(id: String): Int = voices.firstOrNull { it.id == id }?.voice ?: -1

        fun defaultVoiceValue(): Int = voiceValue(defaultVoice)

        /** Every file the voice needs, so the backend never invents a name. */
        fun names(): List<String> = files.map { it.name }
    }

    /**
     * Egyptian Arabic, female by default. The male voice is kept as a choice, with its known defect
     * written down: the sample the research agent ran turned «يا فتحي» into «يفتحي».
     */
    @JvmField
    val EGYPTIAN = TtsModel(
        id = "tiny-voca-arz",
        label = "مصري (tiny-voca)",
        repo = "oddadmix/tiny-voca-neural-egyptian-code-switching",
        revision = "608ae27657690b44f18559a44f68b743e7c5604e",
        license = "apache-2.0",
        sampleRate = 24000,
        files = listOf(
            TtsFile(
                name = "tiny-voca-neural-egyptian-fp32.onnx",
                bytes = 27_285_164L,
                sha256 = "f3099dc042bfb9c66d0f61802c23e11c0f601102c618a751deb3dee4e8716a64"
            ),
            /* The phonemiser is not a download: libarzphon.so is built into the APK from the pinned
               fork, and the espeak-ng-data it reads ships as the arz-esp.zip asset built from the same
               tar. That tar is pinned once, in scripts/fetch-arz-espeak.sh, because that is what
               builds the library and the data -- listing it here made the voice look half-installed
               forever, waiting for a file no runtime path reads. */
            TtsFile(name = "config.json", bytes = 1_086L, sha256 = "")
        ),
        voices = listOf(
            TtsVoice("arzcs_female", 1, "أنثوي (افتراضي)"),
            /* config.json lists speakers as ["arzcs_male", "arzcs_female"], and the measured default
               is female = 1: the voice number is the 0-based index in that list, so male is 0. The
               earlier "2" was a guess and would have spoken the wrong voice. */
            TtsVoice("arzcs_male", 0, "مذكر (فيه عيب: «يا فتحي» بتطلع «يفتحي»)")
        ),
        defaultVoice = "arzcs_female",
        dir = "tts/tiny-voca",
        note = "المسار الفعلي NativeArz يستخدم libarzphon.so مع arz-esp.zip، ويطبق قاموس التشكيل المصري وتقسيم الوقفات 140/280ms قبل tiny-voca. 24 kHz mono، opset 17، 38 عملية قياسية بدون custom ops — الناتج deterministic فينفع كاش للجمل. " +
            "من config.json عند نفس الكوميت: vocab 84، أقصى 512 توكن و3000 فريم (حوالي 32 ثانية)، " +
            "والأصوات بترتيب [arzcs_male, arzcs_female] فالصوت رقمه index في القايمة."
    )


    /**
     * Levantine Arabic, female, and the owner's chosen default: he heard it on 2026-12-30 and asked
     * for it ("حط البناني وخليه حماسي ودود"), with the lively-and-friendly tone below.
     *
     * Pinned from the Hugging Face API on 2026-12-30:
     *   oddadmix/tiny-voca-neural-levantine-code-switching @ 93f7e81a68d6e23e170ef2da92b5568778fd2e09
     *     onnx/model.onnx   27_496_361 B  bb1be0bd…410f
     *     onnx/model.json        1_498 B  dd69e43a…2d7e
     * The card reports apache-2.0. The graph takes five inputs (tokens, stress, voice, speed,
     * pitch_range) and returns audio at 24 kHz plus durations.
     *
     * The front end is the model's own (tiny_voca.arabic_frontend, Levantine layer), ported to
     * TinyVocaText/TinyVocaRules/TinyVocaFrontend, and it matches the Python reference token for
     * token on five sentences. It is not the espeak-arz path: that one is Egyptian.
     */
    @JvmField
    val LEVANTINE = TtsModel(
        id = "tiny-voca-lv",
        label = "لبناني (tiny-voca)",
        repo = "oddadmix/tiny-voca-neural-levantine-code-switching",
        revision = "93f7e81a68d6e23e170ef2da92b5568778fd2e09",
        license = "apache-2.0",
        sampleRate = 24000,
        files = listOf(
            TtsFile(name = "onnx/model.onnx", bytes = 27_496_361L,
                sha256 = "bb1be0bd7bac8fc0ad43a1d3cf7b55886640c618e9b0dea6bfa20a1444fc410f"),
            TtsFile(name = "onnx/model.json", bytes = 1_498L,
                sha256 = "dd69e43a7a28c2e1ec52ad60902f26311fcffd0615ad3889990d6d1a28ac2d7e")
        ),
        voices = listOf(
            TtsVoice("lv_female", 1, "أنثوي (افتراضي)"),
            TtsVoice("lv_male", 0, "مذكر")
        ),
        defaultVoice = "lv_female",
        dir = "tts/tiny-voca-lv",
        note = "الشامي اللي فا اختاره. طابع حماسي ودود: speed 1.06 وpitch_range 1.15. " +
            "ق → ʔ (ما عدا الكلمات الفصحى)، ج → ʒ، ث/ذ/ظ → s/z/zˤ، تاء مربوطة آخر الكلمة → e. " +
            "الواجهة الأمامية بورت جافا مطابق لبايثون (٥/٥ جمل، ونفس الصوت corr 1.000000).",
        speed = 1.06f,
        pitchRange = 1.15f
    )

    /**
     * Saudi Arabic, female. The owner picked this voice first ("حلو سعودى") and it stays as a choice
     * next to the Levantine one.
     *
     * Pinned from the Hugging Face API on 2026-12-30:
     *   oddadmix/tiny-voca-neural-saudi-code-switching @ e43cdcacff35b1bbd5a64b87d29523e10277d963
     *     onnx/model.onnx   27_486_351 B  0993f251…41ea
     *     onnx/model.json        1_296 B  44b79c33…72b2
     * The card reports apache-2.0.
     */
    @JvmField
    val SAUDI = TtsModel(
        id = "tiny-voca-sa",
        label = "سعودي (tiny-voca)",
        repo = "oddadmix/tiny-voca-neural-saudi-code-switching",
        revision = "e43cdcacff35b1bbd5a64b87d29523e10277d963",
        license = "apache-2.0",
        sampleRate = 24000,
        files = listOf(
            TtsFile(name = "onnx/model.onnx", bytes = 27_486_351L,
                sha256 = "0993f2510f8c240756be01c91b878cf691fa54021571e05b4677e4f2918841ea"),
            TtsFile(name = "onnx/model.json", bytes = 1_296L,
                sha256 = "44b79c33e19408bb47cfd6b6fe81b9d1ee9439386bb695ed78c8337c795172b2")
        ),
        voices = listOf(
            TtsVoice("sacs_female", 1, "أنثوي (افتراضي)"),
            TtsVoice("sacs_male", 0, "مذكر")
        ),
        defaultVoice = "sacs_female",
        dir = "tts/tiny-voca-sa",
        note = "الخليجي اللي فا اختاره الأول. ق → g في الكلام اليومي، ج → dʒ، ضمير الغائب -ah. " +
            "نفس الواجهة الأمامية ببارامتر لهجة، والقاموس السعودي ١٥٢ مدخل.",
        speed = 1.06f,
        pitchRange = 1.15f
    )

    val MODELS: List<TtsModel> = listOf(LEVANTINE, SAUDI, EGYPTIAN)

    /** The id the settings screen stores; one name, one reader. */
    @JvmField
    val DEFAULT_ID: String = LEVANTINE.id

    /**
     * The same model [default] returns, under a name Java can call.
     *
     * `default` is a Java keyword, so `TtsPins.default()` compiles to a method no Java caller can
     * write. The phone-side bridge is Java, and this is the one name it uses.
     */
    fun current(): TtsModel = default()

    fun byId(id: String): TtsModel? = MODELS.firstOrNull { it.id == id }

    fun default(): TtsModel = byId(DEFAULT_ID) ?: EGYPTIAN
}
