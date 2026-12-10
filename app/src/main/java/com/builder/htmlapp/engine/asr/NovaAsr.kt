package com.builder.htmlapp.engine.asr

/**
 * Nova's one offline speech-to-text entry point.
 *
 * Nothing here knows what called it: the floating share button is one caller, Nova's own voice
 * input is another. A caller hands over samples and gets text + confidence back; the model pin,
 * the per-file verify/resume and the send policy all live behind this door.
 *
 * The two moving parts are injected once at startup ([init]): a recogniser (ONNX Runtime on the
 * phone) and a model installer (downloads on first use). Both are optional: with nothing
 * injected the engine answers "not configured" instead of guessing.
 *
 * [transcribe] never hands a whole recording to the model. It cuts it into windows of at most
 * [AsrFiles.MAX_WINDOW_SECONDS] and stitches the texts, because the measured memory cost of one
 * long pass is what kills the app on a 2 GB phone. That rule lives here, not in the callers.
 */
object NovaAsr {

    @Volatile private var installer: AsrModelInstaller? = null
    @Volatile private var recognizer: AsrRecognizer? = null

    fun init(installer: AsrModelInstaller?, recognizer: AsrRecognizer?) {
        this.installer = installer
        this.recognizer = recognizer
    }

    fun isConfigured(): Boolean = installer != null || recognizer != null

    /** Where the model stands right now, for a progress line in any caller's UI. */
    fun state(): AsrInstall = installer?.state() ?: AsrInstaller.inspect(false, AsrFiles.files, emptyMap(), emptySet(), false)

    /** Downloads whatever is missing. Safe to call from any caller, any thread. */
    fun ensureModel(onProgress: (Int) -> Unit = {}, onDone: (AsrInstall) -> Unit = {}) {
        val i = installer
        if (i == null) {
            onDone(state())
            return
        }
        i.install(onProgress, onDone)
    }

    fun ready(): Boolean = recognizer?.isReady() == true

    /**
     * Null means "no transcript": every caller then keeps the audio instead of inventing text.
     *
     * The recording is split into windows of at most [AsrFiles.MAX_WINDOW_SECONDS] and each
     * window is transcribed separately; the texts are stitched with the overlap's duplicate
     * words dropped. Confidence is the weakest window, so one bad stretch keeps the audio.
     */
    fun transcribe(samples: ShortArray, sampleRate: Int = AsrFiles.MODEL_SAMPLE_RATE): Transcript? {
        val r = recognizer ?: return null
        if (!r.isReady()) return null
        if (samples.isEmpty()) return null
        // The caller's rate is its own business (the mic gives 48 kHz); the model's is not.
        val audio = AsrChunker.resample(samples, sampleRate, AsrFiles.MODEL_SAMPLE_RATE)
        if (audio.isEmpty()) return null
        val windows = AsrChunker.windows(audio.size, AsrFiles.MODEL_SAMPLE_RATE)
        if (windows.isEmpty()) return null
        return try {
            val parts = ArrayList<Transcript>(windows.size)
            for (w in windows) {
                val slice = if (w.startSample == 0 && w.endSample == audio.size) {
                    audio
                } else {
                    audio.copyOfRange(w.startSample, w.endSample)
                }
                parts.add(r.transcribe(slice, AsrFiles.MODEL_SAMPLE_RATE) ?: return null)
            }
            Transcript(
                text = AsrChunker.stitch(parts.map { it.text }),
                confidence = parts.minOf { it.confidence },
                modelId = parts.first().modelId,
                tookMs = parts.sumOf { it.tookMs },
                parts = parts.map { it.text }
            )
        } catch (_: Throwable) {
            null
        }
    }

    /** How many passes a recording will take, for a progress line: 0 when it cannot run. */
    fun passesFor(sampleCount: Int, sampleRate: Int = AsrFiles.MODEL_SAMPLE_RATE): Int {
        if (sampleCount <= 0) return 0
        val modelSamples = if (sampleRate == AsrFiles.MODEL_SAMPLE_RATE) {
            sampleCount
        } else {
            (sampleCount.toLong() * AsrFiles.MODEL_SAMPLE_RATE / sampleRate).toInt()
        }
        return AsrChunker.windows(modelSamples, AsrFiles.MODEL_SAMPLE_RATE).size
    }

    /** The send decision, so a caller does not have to know the confidence rule. */
    fun planForSending(transcript: Transcript?): AsrPlan = AsrGate.plan(transcript)

    fun modelId(): String = recognizer?.modelId() ?: ""
}

/** Downloads the pinned model. Implemented on the phone; the engine only sees this shape. */
interface AsrModelInstaller {
    fun state(): AsrInstall
    fun install(onProgress: (Int) -> Unit, onDone: (AsrInstall) -> Unit)
}

/** Runs the model. Implemented on the phone (ONNX Runtime); the engine only sees this shape. */
interface AsrRecognizer {
    fun isReady(): Boolean
    fun modelId(): String
    fun transcribe(samples: ShortArray, sampleRate: Int): Transcript?
}
