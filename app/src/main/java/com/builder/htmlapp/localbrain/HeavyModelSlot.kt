package com.builder.htmlapp.localbrain

/**
 * One heavy on-device model at a time, for the whole process.
 *
 * The two big models (the GGUF brain and the command router's llama.cpp) are each around a gigabyte
 * of native memory. A phone that loads both is not "slower": it runs out of memory, and the failure
 * arrives as a crash or as an engine that answers nothing. This slot is the one place that decides,
 * so the second loader is refused with a sentence the screen can show instead of an OOM.
 *
 * Pure on purpose: a JVM test holds the rule to real calls, and the manager tests pass their own
 * instance so one test's loaded model does not refuse the next test's.
 */
class HeavyModelSlot {
    private val lock = Any()
    private var owner: String? = null
    private var label: String = ""

    /** Reserves the slot for [owner]. True when it was free or already this owner's. */
    fun tryReserve(owner: String, label: String = owner): Boolean = synchronized(lock) {
        val held = this.owner
        if (held != null && held != owner) return@synchronized false
        this.owner = owner
        this.label = label
        true
    }

    /** Frees the slot. Only the owner that holds it can free it. */
    fun release(owner: String) = synchronized(lock) {
        if (this.owner == owner) {
            this.owner = null
            label = ""
        }
    }

    fun isHeld(): Boolean = synchronized(lock) { owner != null }

    /** What to call the model holding the slot, for the refusal message. Null when it is free. */
    fun holderLabel(): String? = synchronized(lock) { if (owner == null) null else label }

    companion object {
        /** The process-wide slot every heavy loader reserves from. */
        val process = HeavyModelSlot()

        /** The sentence a refused load carries: what holds the memory, and what the owner can do. */
        fun busyMessage(other: String): String =
            "فيه موديل تقيل شغال على الموبايل دلوقتي ($other). مش بشغّل اتنين مع بعض عشان الذاكرة متكفيش: " +
                "اقفل اللي شغال الأول وبعدين جرّب تاني."
    }
}
