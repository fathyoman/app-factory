package com.builder.htmlapp.localbrain

/**
 * One downloadable on-device brain: a single GGUF file on Hugging Face, pinned by repo revision,
 * byte size and sha256.
 *
 * Both pins were read from the Hugging Face API on 2026-12-10, not from memory:
 *   unsloth/Qwen3-1.7B-GGUF @ d7f544eead698dbd1f15126ef60b45a1e1933222
 *     Qwen3-1.7B-Q4_K_M.gguf  1_107_409_472 bytes  b139949c5bd74937ad8ed8c8cf3d9ffb1e99c866c823204dc42c0d91fa181897
 *   unsloth/Qwen3-0.6B-GGUF @ 50968a4468ef4233ed78cd7c3de230dd1d61a56b
 *     Qwen3-0.6B-Q4_K_M.gguf    396_705_472 bytes  ac2d97712095a558e31573f62f466a3f9d93990898b0ec79d7c974c1780d524a
 * Both repos are apache-2.0 and ungated, so the download needs no token. The official
 * Qwen/Qwen3-*-GGUF repos carry only Q8_0 (1.83 GB for the 1.7B), which is why the pin names
 * unsloth's repo: pointing at "Qwen's" repo would 404 for this quant.
 *
 * The revision is the commit, not "main", so the bytes behind the pin cannot change under it.
 */
data class GgufPin(
    val tier: String,
    val model: String,
    val repo: String,
    val revision: String,
    val file: String,
    val bytes: Long,
    val sha256: String,
    /** Below this total device RAM the 1.7B is not offered: about 2 GB of process memory at inference. */
    val minTotalRamBytes: Long
) {
    fun url(): String = "https://${BrainPins.HOST}/$repo/resolve/$revision/$file"

    fun sizeMatches(bytesOnDisk: Long): Boolean = bytesOnDisk == bytes

    /** The real size, from the byte count, for the button. Never a guess and never rounded up to sell it. */
    fun sizeLabel(): String = BrainPins.sizeLabel(bytes)

    fun shortHash(): String = sha256.take(8)
}

object BrainPins {
    const val HOST = "huggingface.co"
    const val TIER_SMALL = "0.6b"
    const val TIER_LARGE = "1.7b"

    private const val GIB = 1024L * 1024L * 1024L

    val LARGE = GgufPin(
        tier = TIER_LARGE,
        model = "Qwen3-1.7B",
        repo = "unsloth/Qwen3-1.7B-GGUF",
        revision = "d7f544eead698dbd1f15126ef60b45a1e1933222",
        file = "Qwen3-1.7B-Q4_K_M.gguf",
        bytes = 1_107_409_472L,
        sha256 = "b139949c5bd74937ad8ed8c8cf3d9ffb1e99c866c823204dc42c0d91fa181897",
        minTotalRamBytes = 5_500_000_000L
    )

    val SMALL = GgufPin(
        tier = TIER_SMALL,
        model = "Qwen3-0.6B",
        repo = "unsloth/Qwen3-0.6B-GGUF",
        revision = "50968a4468ef4233ed78cd7c3de230dd1d61a56b",
        file = "Qwen3-0.6B-Q4_K_M.gguf",
        bytes = 396_705_472L,
        sha256 = "ac2d97712095a558e31573f62f466a3f9d93990898b0ec79d7c974c1780d524a",
        minTotalRamBytes = 3L * GIB
    )

    val ALL: List<GgufPin> = listOf(LARGE, SMALL)

    fun byTier(tier: String?): GgufPin? {
        val t = tier?.trim()?.lowercase().orEmpty()
        if (t.isEmpty()) return null
        return ALL.firstOrNull { it.tier == t }
    }

    /**
     * The pin this phone gets. An explicit choice wins; otherwise the 1.7B only when the device really
     * reports enough RAM. A failed memory probe (0 or negative) gets the small tier: a phone that cannot
     * be measured is not handed a 1.1 GB download it may not be able to run.
     */
    fun choose(override: String?, totalRamBytes: Long): GgufPin {
        byTier(override)?.let { return it }
        return if (totalRamBytes >= LARGE.minTotalRamBytes) LARGE else SMALL
    }

    /** 1.11 GB / 397 MB, decimal units, two decimals only when the file is at least 1 GB. */
    fun sizeLabel(bytes: Long): String {
        if (bytes <= 0L) return "؟"
        return if (bytes >= 1_000_000_000L) {
            val gb = bytes / 1_000_000_000.0
            "%.2f جيجا".format(java.util.Locale.US, gb)
        } else {
            "${(bytes + 500_000L) / 1_000_000L} ميجا"
        }
    }
}
