package com.builder.htmlapp.localbrain

import android.app.ActivityManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import java.io.File

/**
 * The one place the device's numbers are read, and the one place the last device is remembered.
 *
 * Reading is cheap and repeatable: [read] is called on every status ask and before a model load, so
 * the level follows the phone instead of being frozen at install time. What is remembered is only the
 * *settled* part - the fingerprint from [DeviceFacts.fingerprint] - so "this is a different phone"
 * and "this phone is short of memory right now" stay two different answers.
 */
object DeviceProbe {

    const val PREFS = "nova_device_profile"
    private const val KEY_FINGERPRINT = "fingerprint"
    private const val KEY_LAST_PIN = "last_pin"

    /**
     * The phone as it is right now.
     *
     * Total RAM comes from the OS. The advertised number is not it: a phone sold as 8 GB reports about
     * 7.4 GB, because the kernel and the firmware keep their share. That is the number the ladder has
     * to be built on, and the one that makes an 8 GB phone a 7 GB phone in [DeviceFacts.ramGib].
     */
    fun read(ctx: Context): DeviceFacts {
        val app = ctx.applicationContext ?: ctx
        var total = 0L
        var avail = -1L
        var lowRam = false
        try {
            val am = app.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (am != null) {
                val mi = ActivityManager.MemoryInfo()
                am.getMemoryInfo(mi)
                total = mi.totalMem
                avail = mi.availMem
                lowRam = am.isLowRamDevice
            }
        } catch (t: Throwable) {
            /* A failed read is a fact of its own: DeviceTier treats it as unknown, not as zero. */
        }
        var totalStore = 0L
        var freeStore = -1L
        try {
            val dir: File = app.filesDir ?: app.cacheDir
            val st = StatFs(dir.absolutePath)
            totalStore = st.totalBytes
            freeStore = st.availableBytes
        } catch (t: Throwable) {
        }
        val abi = try {
            Build.SUPPORTED_ABIS?.firstOrNull().orEmpty()
        } catch (t: Throwable) { "" }
        val cores = try { Runtime.getRuntime().availableProcessors() } catch (t: Throwable) { 0 }
        return DeviceFacts(
            totalRamBytes = total,
            availRamBytes = avail,
            cores = cores,
            sdkInt = try { Build.VERSION.SDK_INT } catch (t: Throwable) { 0 },
            abi = abi,
            totalStorageBytes = totalStore,
            freeStorageBytes = freeStore,
            lowRamDevice = lowRam,
            model = try { Build.MODEL.orEmpty() } catch (t: Throwable) { "" },
            thermalStatus = thermal(app)
        )
    }

    /**
     * The phone's thermal status right now, or -1 when it cannot be read.
     *
     * The call arrived in API 29, and minSdk here is 24, so the older phones answer "unknown" instead
     * of a zero that would read as "cool". Nothing is registered and nothing is polled in the
     * background: this is a reading of the moment, taken where the plan is worked out.
     */
    fun thermal(ctx: Context): Int {
        val app = ctx.applicationContext ?: ctx
        return try {
            if (Build.VERSION.SDK_INT < 29) -1
            else (app.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.currentThermalStatus ?: -1
        } catch (t: Throwable) {
            -1
        }
    }

    /* Null when this phone will not hand out its preferences: a restricted profile, a work
       container, or a storage failure. That is a fact about the phone, not a reason for the
       diagnostics to disappear, so every caller below treats null as "nothing stored". */
    private fun prefs(ctx: Context): SharedPreferences? =
        try { (ctx.applicationContext ?: ctx).getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
        catch (t: Throwable) { null }

    /* getString throws ClassCastException when the key holds another type - an older build, or
       anything else that wrote it. A diagnostics read must not die on that either. */
    private fun storedString(p: SharedPreferences?, key: String): String? =
        if (p == null) null else try { p.getString(key, null) } catch (t: Throwable) { null }

    /**
     * The plan for this phone, right now, plus whether the phone itself is not the one we saw last.
     *
     * [installed] is the cheap on-disk check the brain already has; it is what lets a short-of-RAM
     * phone still run the model it has instead of dropping to a tier with no file behind it.
     */
    fun planNow(
        ctx: Context,
        pressure: DeviceTier.Pressure = DeviceTier.Pressure.NORMAL,
        override: String? = null,
        installed: (GgufPin) -> Boolean = { false }
    ): TierPlan {
        val facts = read(ctx)
        val p = prefs(ctx)
        val plan = DeviceTier.plan(
            facts = facts,
            pressure = pressure,
            override = override,
            installed = installed,
            previousPin = storedString(p, KEY_LAST_PIN)
        )
        return if (DeviceTier.deviceChanged(storedString(p, KEY_FINGERPRINT), facts)) {
            plan.copy(notes = plan.notes + "الجهاز اتغيّر عن آخر مرة، والمستوى اتحسب من جديد.")
        } else {
            plan
        }
    }

    /** Records what this launch decided: the device class, and the tier that is running. */
    fun remember(ctx: Context, facts: DeviceFacts, plan: TierPlan) {
        val p = prefs(ctx) ?: return
        try {
            p.edit()
                .putString(KEY_FINGERPRINT, facts.fingerprint())
                .putString(KEY_LAST_PIN, plan.pin.tier)
                .apply()
        } catch (t: Throwable) { }
    }

    /** What was stored at the last launch, for the diagnostics line. Null when this is a first run. */
    fun storedFingerprint(ctx: Context): String? = storedString(prefs(ctx), KEY_FINGERPRINT)

    /** The whole picture as one JSON object the page can read: the facts and the plan beside them. */
    fun json(
        ctx: Context,
        pressure: DeviceTier.Pressure = DeviceTier.Pressure.NORMAL,
        override: String? = null
    ): String {
        val facts = read(ctx)
        /* The owner's own pin goes in: a report that shows the automatic recommendation beside
           tierAuto=false would describe a phone that is not this one. */
        val plan = planNow(ctx, pressure, override = override)
        return "{\"facts\":" + facts.json() + ",\"plan\":" + plan.json() + "}"
    }
}
