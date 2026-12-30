package com.builder.htmlapp.engine.tts

/**
 * The Egyptian model, minus the two pieces that need the real files: the phonemiser and ONNX Runtime.
 *
 * The graph takes four inputs — `tokens` (int64), `stress` (int64, one per token), `voice` (int64) and
 * `speed` (float) — and returns `audio` as float32 at 24 kHz plus `durations`. What this class owns is
 * everything around that call: which voice number goes in, the speed, turning the float samples into
 * the 16-bit PCM the rest of the app speaks, and refusing to return silence as if it were speech.
 *
 * [Runner] is the graph. Its adapter to ONNX Runtime is one class with no decisions in it; the
 * decisions are here, where a JVM test can drive them with a fake runner and a fake phonemiser.
 */
class TinyVocaEngine(
    private val model: TtsPins.TtsModel = TtsPins.default(),
    private val phonemizer: Phonemizer,
    private val runner: Runner
) : TtsBackend {

    /** Text to the two integer sequences the graph wants. The espeak-arz fork implements this. */
    interface Phonemizer {
        /** Null when the text has nothing speakable in it. */
        fun phonemize(text: String): Phones?
    }

    /** One token and its stress, as the graph wants them. */
    data class Phones(val tokens: LongArray, val stress: LongArray) {
        fun sameLength(): Boolean = tokens.size == stress.size
    }

    /** The graph itself: tokens, stress, voice, speed in; float samples at [TtsPins.TtsModel.sampleRate] out. */
    fun interface Runner {
        fun run(tokens: LongArray, stress: LongArray, voice: Long, speed: Float, pitchRange: Float): FloatArray
    }

    override val modelId: String = model.id

    override val sampleRate: Int = model.sampleRate

    /** True only when the files are on disk at their pinned size. The runtime check is the adapter's. */
    var baseDir: java.io.File? = null

    override fun ready(): Boolean = baseDir?.let { TtsInstall.installed(it, model) } ?: false

    override fun synthesize(text: String, voiceId: String): ShortArray {
        val clean = TtsText.normalizeDigits(text).trim()
        if (!TtsText.speakable(clean)) { throw IllegalArgumentException("مفيش كلام يتقال في النص") }
        val voice = model.voiceValue(voiceId)
        if (voice < 0) { throw IllegalArgumentException("الصوت «" + voiceId + "» مش في الموديل " + model.id) }
        val phones = phonemizer.phonemize(clean) ?: throw IllegalStateException("النص مطلعش فونيمات")
        if (phones.tokens.isEmpty() || !phones.sameLength()) {
            throw IllegalStateException("فونيمات غلط: " + phones.tokens.size + " توكن و" + phones.stress.size + " نبرة")
        }
        val audio = runner.run(phones.tokens, phones.stress, voice.toLong(), speed, pitchRange)
        if (audio.isEmpty()) { throw IllegalStateException("الموديل رجّع صوت فاضي") }
        val pcm = toPcm(audio)
        /* Silence is not speech: the caller must not play it as a success. */
        if (pcm.all { it == 0.toShort() }) { throw IllegalStateException("الموديل رجّع صمت") }
        return pcm
    }

    /**
     * سرعة النطق. 1.0 = سرعة الموديل الأصلية، وأقل منها أهدى وأطول.
     *
     * فتحي قال إن سرعته عالية عنده، فالافتراضي بقى 0.9 (أهدى)، وهو إعداد بيتغير من الشاشة.
     * ملاحظة مهمة: السرعة الأبطأ بتطوّل الصوت، يعني التوليد والتشغيل بياخدوا وقت أطول — مش أقل حمل.
     */
    var speed: Float = if (model.speed != 1.0f) model.speed else DEFAULT_SPEED
        set(value) { field = value.coerceIn(MIN_SPEED, MAX_SPEED) }

    /** Spread of the intonation. 1.0 is the graph's own; the Levantine voice was picked at 1.15. */
    var pitchRange: Float = model.pitchRange
        set(value) { field = value.coerceIn(MIN_PITCH_RANGE, MAX_PITCH_RANGE) }

    companion object {
        /** أهدى من 1.0 شوية، ولسه مفهوم. */
        const val DEFAULT_SPEED = 0.9f
        const val MIN_SPEED = 0.6f
        const val MAX_SPEED = 1.4f
        const val MIN_PITCH_RANGE = 0.8f
        const val MAX_PITCH_RANGE = 1.5f

        /**
         * float samples in [-1, 1] to 16-bit PCM, clamped. A sample outside the range is a bug in the
         * graph or in the normalisation, and clamping is safer than letting it wrap into a loud click.
         */
        fun toPcm(audio: FloatArray): ShortArray {
            val out = ShortArray(audio.size)
            for (i in audio.indices) {
                val v = audio[i]
                val clamped = if (v > 1f) 1f else if (v < -1f) -1f else v
                out[i] = (clamped * 32767f).toInt().toShort()
            }
            return out
        }
    }
}
