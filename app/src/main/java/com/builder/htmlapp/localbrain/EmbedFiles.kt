package com.builder.htmlapp.localbrain

import java.io.File

/**
 * The embedding model the memory layer uses, pinned by revision, size and sha256.
 *
 * Nothing here ships in the APK: the model is 118 MB and the tokenizer 17 MB, so both are
 * downloaded once on first use and verified against these hashes before the session opens.
 * ONNX Runtime itself is already in the app for speech, so the memory layer adds no native
 * library at all.
 */
object EmbedFiles {
    const val REPO = "Xenova/multilingual-e5-small"
    const val REVISION = "761b726dd34fb83930e26aab4e9ac3899aa1fa78"
    const val HOST = "huggingface.co"

    /** Measured 24 December 2026 on the quantised file itself, not estimated. */
    const val MODEL_NAME = "model_quantized.onnx"
    const val MODEL_BYTES = 118_308_185L
    const val MODEL_SHA256 = "f80102d3f2a1229f387d3c81909990d8945513e347b0eab049f7de3c6f98c193"

    const val TOKENIZER_NAME = "tokenizer.json"
    const val TOKENIZER_BYTES = 17_082_730L
    const val TOKENIZER_SHA256 = "0b44a9d7b51c3c62626640cda0e2c2f70fdacdc25bbbd68038369d14ebdf4c39"

    /** Where the pair lands: app-private, beside the speech model's own folder. */
    fun dir(ctx: android.content.Context): File = File(ctx.filesDir, "embed").apply { mkdirs() }

    fun model(ctx: android.content.Context): File = File(dir(ctx), MODEL_NAME)

    fun tokenizer(ctx: android.content.Context): File = File(dir(ctx), TOKENIZER_NAME)

    fun url(name: String): String = "https://$HOST/$REPO/resolve/$REVISION/$name"
}
