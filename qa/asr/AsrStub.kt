// JVM-only stand-ins for the types NawahAsr gets from files that import Android
// (NovaAsr.kt holds the interface, AsrGate.kt holds Transcript, AsrModelInstall holds the folder).
// Same packages and shapes as the app's copies, so the recogniser compiles and runs unchanged.
package com.builder.htmlapp.engine.asr

interface AsrRecognizer {
    fun isReady(): Boolean
    fun modelId(): String
    fun transcribe(samples: ShortArray, sampleRate: Int): Transcript?
}

data class Transcript(
    val text: String,
    val confidence: Double,
    val modelId: String = "",
    val tookMs: Long = 0L,
    val parts: List<String> = emptyList()
)
