package com.builder.htmlapp.localbrain

/**
 * The pinned local brain model: Qwen3-1.7B, 4-bit weights, the LiteRT-LM build of it.
 *
 * Read from the Hugging Face API on 2026-12-10 (repo revision 3e71fdc616e563401dead2e0992fbf39c79390f6):
 *   file  Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm
 *   bytes 977_184_032
 *   sha256 2a72330b504a6596d53a2c00923c57173b10f1b83e6a541213ffec08d1fc5de8
 * The repo is NOT gated and its licence is apache-2.0, so the file downloads without a token and the
 * LFS hash is public. Verification in the app is size plus the LITERTLM header today; the sha256 above
 * is recorded so a later build can check it too.
 *
 * Runtime requirement: this file needs LiteRT-LM 0.18.0 or newer (the model card says so), which is
 * why the app pins litertlm-android 0.18.1. On the CPU path it decodes slowly; the GPU path is the one
 * the card recommends. The card says thinking is on unless enable_thinking is false, and the reply
 * arrives on the thought channel otherwise.
 */
object BrainModelPin {
    const val REPO = "litert-community/Qwen3-1.7B"
    const val REVISION = "3e71fdc616e563401dead2e0992fbf39c79390f6"
    const val FILE = "Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm"
    const val BYTES = 977_184_032L
    const val SHA256 = "2a72330b504a6596d53a2c00923c57173b10f1b83e6a541213ffec08d1fc5de8"
    const val HOST = "huggingface.co"

    fun url(): String = "https://$HOST/$REPO/resolve/$REVISION/$FILE"

    fun sizeMatches(bytes: Long): Boolean = bytes == BYTES
}
