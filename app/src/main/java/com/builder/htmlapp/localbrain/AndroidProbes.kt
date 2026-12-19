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

/** Stores the AI mode. Default GEMINI. AUTO is only honoured when the developer flag is switched on. */
class AiSettings(private val prefs: SharedPreferences) {
    companion object {
        const val PREFS = "nova_local_brain_settings"
        fun from(ctx: Context) = AiSettings(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE))
    }
    var mode: AiMode
        get() = AiMode.parse(prefs.getString("ai_mode", null))
        set(v) { prefs.edit().putString("ai_mode", v.name).apply() }
    var autoEnabled: Boolean
        get() = prefs.getBoolean("auto_enabled", false)
        set(v) { prefs.edit().putBoolean("auto_enabled", v).apply() }
}

/** One shared manager per process, created lazily. Creating it does not load the model. */
object LocalBrain {
    const val MODEL_NAME = BrainModelPin.FILE
    @Volatile private var mgr: LocalBrainManager? = null

    fun modelFile(ctx: Context): java.io.File =
        java.io.File(java.io.File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "models"), MODEL_NAME)

    fun manager(ctx: Context): LocalBrainManager {
        val app = ctx.applicationContext
        return mgr ?: synchronized(this) {
            mgr ?: LocalBrainManager(
                engineFactory = { LiteRtLmEngine() },
                modelFile = { modelFile(app) },
                cacheDir = { java.io.File(app.cacheDir, "litertlm").also { it.mkdirs() } },
                freeSpaceBytes = { BrainStorage.freeBytesFor(modelFile(app)) },
                memoryProbe = AndroidMemoryProbe(),
                log = BrainLog(200) { android.util.Log.i("NovaLocalBrain", it) }
            ).also { mgr = it }
        }
    }
}
