package com.builder.htmlapp.engine

/** One-shot device snapshot used when Nova starts a local workload. No background monitoring. */
object DeviceCapabilityPlanner {
    data class Snapshot(
        val cores: Int,
        val availableRamMb: Int,
        val totalRamMb: Int,
        val thermalStatus: Int = 0,
        val lowRamDevice: Boolean = false,
    )

    enum class Tier { BASIC, BALANCED, HIGH }

    @JvmStatic fun tier(d: Snapshot): Tier = when {
        d.lowRamDevice || d.availableRamMb < 700 || d.cores < 4 -> Tier.BASIC
        d.availableRamMb >= 2200 && d.totalRamMb >= 6000 && d.cores >= 8 && d.thermalStatus < 3 -> Tier.HIGH
        else -> Tier.BALANCED
    }

    /** Conservative CPU thread count for offline TTS; thermal status 3+ backs off immediately. */
    @JvmStatic fun ttsThreads(d: Snapshot): Int = when {
        d.lowRamDevice || d.availableRamMb < 700 || d.thermalStatus >= 3 -> 1
        d.cores >= 8 && d.availableRamMb >= 1800 && d.thermalStatus < 2 -> 4
        d.cores >= 4 && d.availableRamMb >= 900 -> 2
        else -> 1
    }

    /** UI agents share one screen, so their safe parallelism stays one on every phone. */
    @JvmStatic fun uiAgentLimit(queued: Int, d: Snapshot): Int = if (queued <= 0) 0 else 1
}
