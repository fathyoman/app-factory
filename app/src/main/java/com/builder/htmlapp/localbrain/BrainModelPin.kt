package com.builder.htmlapp.localbrain

/**
 * The pinned local brain model: **Gemma 4 E2B** (LiteRT-LM build, GPU variant).
 *
 * Read from the Hugging Face API on 2026-12-26 (repo `litert-community/gemma-4-E2B-it-litert-lm`,
 * revision `c6a1202a829ddd234650c1adaebfa7215c935c8b`, `gated: false`, `license: apache-2.0`):
 *   file  gemma-4-E2B-it-gpu.litertlm
 *   bytes 2_386_877_044
 *   sha256 3128b3d7ac7f261fce24d69fb25f1c6138be9abda54f54d6693c759564121396
 * The repo also carries `gemma-4-E2B-it-web.litertlm` (2_008_432_640 B) and a third variant; the GPU
 * file is the one pinned because [LiteRtLmEngine] asks for the GPU backend first and falls back to the
 * CPU when the device cannot bring it up, and the 2.37 GB the spike measured is this file.
 *
 * Why Gemma 4 E2B instead of Qwen3-1.7B (what shipped before): the spike measured Qwen3-1.7B
 * inventing names on informational questions while Gemma 4 E2B answered Egyptian Arabic correctly.
 * The old pin is kept below as [LEGACY_*] so a phone that still has it installed is recognised and
 * told what it has, instead of the app pretending the file is missing for no stated reason.
 */
object BrainModelPin {
    const val REPO = "litert-community/gemma-4-E2B-it-litert-lm"
    const val REVISION = "c6a1202a829ddd234650c1adaebfa7215c935c8b"
    const val FILE = "gemma-4-E2B-it-gpu.litertlm"
    const val BYTES = 2_386_877_044L
    const val SHA256 = "3128b3d7ac7f261fce24d69fb25f1c6138be9abda54f54d6693c759564121396"
    const val HOST = "huggingface.co"

    /** The model this app shipped before Gemma 4: recognised, never downloaded again by name. */
    const val LEGACY_REPO = "litert-community/Qwen3-1.7B"
    const val LEGACY_REVISION = "3e71fdc616e563401dead2e0992fbf39c79390f6"
    const val LEGACY_FILE = "Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm"
    const val LEGACY_BYTES = 977_184_032L
    const val LEGACY_SHA256 = "2a72330b504a6596d53a2c00923c57173b10f1b83e6a541213ffec08d1fc5de8"

    fun url(): String = "https://$HOST/$REPO/resolve/$REVISION/$FILE"

    fun sizeMatches(bytes: Long): Boolean = bytes == BYTES

    /** A file on disk that belongs to the previous pin: still a real model, just not the pinned one. */
    fun isLegacy(bytes: Long, name: String): Boolean =
        name == LEGACY_FILE && bytes == LEGACY_BYTES

    /** هل البصمة دي هي بصمة الموديل القديم الموثّقة؟ (مش بصمة الجديد — دي كانت الغلطة). */
    fun isLegacyHash(hex: String): Boolean =
        LEGACY_SHA256.isNotEmpty() && hex.equals(LEGACY_SHA256, ignoreCase = true)
}
