package com.builder.htmlapp.localbrain

import android.app.ActivityManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Debug
import android.os.StatFs

/** Real memory numbers from the OS (Debug.MemoryInfo). */
class AndroidMemoryProbe : MemoryProbe {
    override fun snapshot(): MemorySnapshot {
        val mi = Debug.MemoryInfo()
        Debug.getMemoryInfo(mi)
        val rt = Runtime.getRuntime()
        return MemorySnapshot(
            pssKb = mi.totalPss.toLong(),
            javaHeapUsedKb = (rt.totalMemory() - rt.freeMemory()) / 1024,
            nativeHeapKb = Debug.getNativeHeapAllocatedSize() / 1024
        )
    }
}

object AndroidProbes {
    fun freeBytes(dir: java.io.File): Long = try {
        dir.mkdirs()
        StatFs(dir.absolutePath).availableBytes
    } catch (e: Throwable) { -1L }

    /** RAM the phone can hand to a new process right now. This is what picks the model tier. */
    fun availRamBytes(ctx: Context): Long = try {
        val mi = ActivityManager.MemoryInfo()
        (ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi)
        mi.availMem
    } catch (e: Throwable) { -1L }

    /** Total device RAM in bytes, for the developer screen. */
    fun totalRamBytes(ctx: Context): Long = try {
        val mi = ActivityManager.MemoryInfo()
        (ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi)
        mi.totalMem
    } catch (e: Throwable) { -1L }
}


/** One shared manager per process, created lazily. Creating it does not load the model. */
object LocalBrain {
    const val MODEL_NAME = BrainModelPin.FILE
    @Volatile private var mgr: LocalBrainManager? = null

    fun modelFile(ctx: Context): java.io.File =
        java.io.File(java.io.File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "models"), MODEL_NAME)

    /** Stops the LiteRT-LM engine and drops its manager, so a switch can start clean. */
    fun unload() {
        synchronized(this) {
            try { mgr?.unload() } catch (_: Throwable) {}
            mgr = null
        }
    }

    /** The manager that is running right now, or null. Never builds one: reading must not change state. */
    fun current(): LocalBrainManager? = mgr

    fun manager(ctx: Context): LocalBrainManager {
        val app = ctx.applicationContext
        return mgr ?: synchronized(this) {
            mgr ?: LocalBrainManager(
                engineFactory = { LiteRtLmEngine() },
                modelFile = { modelFile(app) },
                cacheDir = { java.io.File(app.cacheDir, "litertlm").also { it.mkdirs() } },
                freeSpaceBytes = { BrainStorage.freeBytesFor(modelFile(app)) },
                freeRamBytes = { AndroidProbes.availRamBytes(app) },
                memoryProbe = AndroidMemoryProbe(),
                log = BrainLog(200) { android.util.Log.i("NovaLocalBrain", it) }
            ).also { mgr = it }
        }
    }
}
