package com.builder.htmlapp.engine

import android.os.Build
import android.util.Log
import java.io.File

/**
 * Keeps the one fact a process cannot remember by itself: whether the last GPU reply finished.
 *
 * The flag file is written just before the first reply on the GPU and deleted when that reply
 * comes back. A driver crash takes the process down without running any cleanup, so the flag
 * survives; finding it on the next load means the previous run died mid-reply, and that load
 * stays on the CPU. It is a plain file, not SharedPreferences, so no Context has to be threaded
 * through the engine.
 */
internal class GpuGuard(private val flagFile: File) {

    /** True when a previous run left a GPU reply unfinished. */
    fun pending(): Boolean = flagFile.isFile

    fun mark() {
        try {
            flagFile.parentFile?.mkdirs()
            flagFile.writeText("gpu reply in flight")
        } catch (e: Exception) {
            // A read-only files dir only costs us the crash memory, never the reply.
            Log.i(TAG, "could not write the GPU flag: ${e.message}")
        }
    }

    fun clear() {
        try {
            if (flagFile.isFile) flagFile.delete()
        } catch (_: Exception) {
        }
    }

    /**
     * The cheap half of the GPU gate, before any driver is touched: Vulkan on Android below 12
     * is the driver generation that crashes llama.cpp, and Unisoc/Spreadtrum parts ship drivers
     * that cannot run it at all. The rest (Vulkan device present, driver blocklist, free RAM) is
     * decided natively in llama_jni.c, where the device can be asked.
     */
    fun allowedOnThisDevice(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            Log.i(TAG, "GPU offload not allowed below Android 12")
            return false
        }
        val maker = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MANUFACTURER.lowercase()
        } else {
            ""
        }
        if (maker.contains("unisoc") || maker.contains("spreadtrum")) {
            Log.i(TAG, "GPU offload not allowed on SoC $maker")
            return false
        }
        return true
    }

    companion object {
        private const val TAG = "NOVA_LLAMA"

        /** Sits next to the model file, in the app's private files dir. */
        fun forModel(modelFile: File): GpuGuard =
            GpuGuard(File(modelFile.absoluteFile.parentFile, ".gpu_pending"))
    }
}
