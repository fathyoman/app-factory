package com.builder.htmlapp.localbrain

/**
 * The phone's own numbers, as one value the tier picker can reason about.
 *
 * Two kinds of number live here and they must not be confused:
 *
 * - **Settled numbers** - total RAM, core count, SDK, ABI, total storage. These say what the phone
 *   *is*. They change only when the phone changes, so a class computed from them is stable across
 *   reboots, app restarts and long days.
 * - **Live numbers** - [availRamBytes] and [freeStorageBytes]. These say what the phone has *right
 *   now*. They move by the minute: another app takes 1.5 GB, a download eats 400 MB.
 *
 * The bug this file exists to stop: the tier used to be picked from the live free-RAM reading alone,
 * so the same phone chose the light model at 15:41 and the strong one at 19:55. A class is settled;
 * the live reading may only ever step *down* from it, never above it.
 *
 * [fingerprint] deliberately leaves the live numbers out. It is the identity of the device class, not
 * a snapshot of its mood, which is what makes "did the phone change?" answerable.
 */
data class DeviceFacts(
    /** Total physical RAM the OS reports, in bytes. Not the advertised number: see [DeviceProbe]. */
    val totalRamBytes: Long,
    /** RAM free for a new process right now, in bytes, or a negative number when unreadable. */
    val availRamBytes: Long,
    /** Logical cores, from the runtime. */
    val cores: Int,
    val sdkInt: Int,
    /** First entry of the supported ABIs, e.g. arm64-v8a. */
    val abi: String,
    val totalStorageBytes: Long,
    val freeStorageBytes: Long,
    /** Android's own low-RAM flag (ActivityManager.isLowRamDevice). */
    val lowRamDevice: Boolean,
    val model: String = "",
    /**
     * The system's thermal status at the moment of the read: 0 NONE, 1 LIGHT, 2 MODERATE,
     * 3 SEVERE, 4 CRITICAL, 5 EMERGENCY, 6 SHUTDOWN (PowerManager, API 29+).
     *
     * **-1 means unread, and it is not 0.** A failed read that looked like "cool" is the one answer
     * that would keep a throttled phone on the heavy model, so unknown has to be its own value.
     */
    val thermalStatus: Int = -1
) {

    /** True when the live RAM reading worked; a failed read is not zero free memory. */
    fun ramKnown(): Boolean = availRamBytes > 0L

    /** True when the thermal reading worked; a failed read is not "the phone is cool". */
    fun thermalKnown(): Boolean = thermalStatus >= 0

    /** SEVERE and above: the phone is throttling hard enough that the plan has to step down. */
    fun thermalSevere(): Boolean = thermalStatus >= 3

    /** CRITICAL and above: nothing heavy runs on this phone until it cools. */
    fun thermalCritical(): Boolean = thermalStatus >= 4

    /** Total RAM in whole GiB, rounded down: 7.4 GiB is a 7 GiB phone, not an 8. */
    fun ramGib(): Int = (totalRamBytes / GIB).toInt()

    /** Total storage in whole GiB, rounded to the nearest 8, so 256 GB and 250 GB are one class. */
    fun storageBucketGib(): Int {
        if (totalStorageBytes <= 0L) return 0
        val gib = (totalStorageBytes / GIB).toInt()
        return (gib + 4) / 8 * 8
    }

    /**
     * The identity of this device class: what the phone is, never what it has right now.
     *
     * A phone whose RAM was never readable gets "0g", which is its own class and never silently
     * compares equal to a phone that reported 8.
     */
    fun fingerprint(): String =
        "${ramGib()}g-${cores}c-${sdkInt}-${abi.ifBlank { "?" }}-${storageBucketGib()}g"

    /** The facts the screen and the diagnostics line read, as flat JSON. No org.json: testable. */
    fun json(): String {
        val sb = StringBuilder("{")
        sb.append("\"fingerprint\":\"").append(esc(fingerprint())).append("\",")
        sb.append("\"model\":\"").append(esc(model)).append("\",")
        sb.append("\"totalRamMb\":").append(totalRamBytes / MIB).append(',')
        sb.append("\"availRamMb\":").append(if (ramKnown()) availRamBytes / MIB else -1).append(',')
        sb.append("\"ramKnown\":").append(ramKnown()).append(',')
        sb.append("\"cores\":").append(cores).append(',')
        sb.append("\"sdk\":").append(sdkInt).append(',')
        sb.append("\"abi\":\"").append(esc(abi)).append("\",")
        sb.append("\"totalStorageGb\":").append(totalStorageBytes / GIB).append(',')
        sb.append("\"freeStorageMb\":").append(freeStorageBytes / MIB).append(',')
        sb.append("\"lowRam\":").append(lowRamDevice).append(',')
        sb.append("\"thermal\":").append(thermalStatus).append(',')
        sb.append("\"thermalKnown\":").append(thermalKnown())
        sb.append('}')
        return sb.toString()
    }

    companion object {
        const val GIB = 1024L * 1024L * 1024L
        const val MIB = 1024L * 1024L

        /** A reading that failed. Every field says "not known" instead of pretending to be zero. */
        fun unreadable(): DeviceFacts = DeviceFacts(
            totalRamBytes = 0L,
            availRamBytes = -1L,
            cores = 0,
            sdkInt = 0,
            abi = "",
            totalStorageBytes = 0L,
            freeStorageBytes = -1L,
            lowRamDevice = false,
            model = "",
            thermalStatus = -1
        )

        internal fun esc(s: String): String {
            val sb = StringBuilder(s.length + 8)
            for (c in s) when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (c < ' ') sb.append(' ') else sb.append(c)
            }
            return sb.toString()
        }
    }
}
