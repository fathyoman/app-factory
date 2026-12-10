package com.builder.htmlapp.engine.asr

/**
 * What the on-device recogniser produced for one recording.
 * [confidence] is the model's own score in 0..1, not a word count.
 * [parts] holds the per-window texts when the recording had to be split; empty for one pass.
 */
data class Transcript(
    val text: String,
    val confidence: Double,
    val modelId: String = "",
    val tookMs: Long = 0L,
    val parts: List<String> = emptyList()
)

/**
 * What to send after transcription.
 *
 * Rule: a bad transcript never replaces the evidence. Above the threshold the text goes
 * alone and the audio stays on the phone; below it both go, so Fa can hear what the model
 * thought it heard. If the model is missing, the audio goes and the session log says why.
 */
sealed class AsrPlan {
    data class TextOnly(val text: String) : AsrPlan()
    data class TextAndAudio(val text: String, val reason: String) : AsrPlan()
    data class AudioOnly(val reason: String) : AsrPlan()
}

object AsrGate {
    /** Below this the text alone is not trustworthy enough to stand in for the audio. */
    const val MIN_CONFIDENCE = 0.55

    /** One or two letters is noise, not a sentence. */
    const val MIN_CHARS = 2

    fun plan(transcript: Transcript?): AsrPlan {
        if (transcript == null) return AsrPlan.AudioOnly("no transcript")
        val text = transcript.text.trim()
        if (text.length < MIN_CHARS) return AsrPlan.AudioOnly("empty transcript")
        if (transcript.confidence < MIN_CONFIDENCE) {
            return AsrPlan.TextAndAudio(text, "low confidence " + fmt(transcript.confidence))
        }
        return AsrPlan.TextOnly(text)
    }

    /** The model or its runtime is not on this phone: the recording still gets sent. */
    fun unavailable(reason: String): AsrPlan = AsrPlan.AudioOnly(reason)

    fun fmt(value: Double): String = String.format(java.util.Locale.US, "%.2f", value)
}

/** Runs on the phone. The real implementation wraps ONNX Runtime; see share/NawahAsr.kt. */
interface Transcriber {
    fun isReady(): Boolean
    fun modelId(): String
    /** Null means "could not transcribe": the caller must then send the audio. */
    fun transcribe(samples: ShortArray, sampleRate: Int): Transcript?
}

/**
 * Keeps the local copies of voice notes that were not uploaded, so the phone does not
 * fill up: newest first up to [maxBytes], and always keep at least [keepNewest].
 */
object VoiceRetention {

    fun toDelete(files: List<Pair<String, Long>>, maxBytes: Long = 200L * 1024 * 1024, keepNewest: Int = 20): List<String> {
        if (files.size <= keepNewest) return emptyList()
        // newest first: names carry a zero padded timestamp, so string order is time order
        val sorted = files.sortedByDescending { it.first }
        val out = ArrayList<String>()
        var used = 0L
        for ((i, f) in sorted.withIndex()) {
            used += f.second
            if (i >= keepNewest && used > maxBytes) out.add(f.first)
        }
        return out
    }
}
