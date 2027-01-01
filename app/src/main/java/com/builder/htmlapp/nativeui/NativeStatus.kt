package com.builder.htmlapp.nativeui

import android.content.Context
import android.content.pm.PackageManager
import com.builder.htmlapp.engine.asr.AsrBridge
import com.builder.htmlapp.localbrain.AndroidProbes
import com.builder.htmlapp.localbrain.BrainPins
import com.builder.htmlapp.localbrain.EngineChoice
import com.builder.htmlapp.net.NovaNet
import org.json.JSONObject

/**
 * أرقام الحالة كلها من الجهاز، مش من تخمين: نفس الجسور اللي الصفحة بتقرا منها
 * (AsrBridge.statusJson، AndroidProbes، EngineChoice)، بس من غير صفحة في النص.
 *
 * القراءة هنا مابتغيّرش حاجة: مفيش تنزيل، مفيش تحميل موديل، مفيش تبديل تير.
 */
object NativeStatus {

    data class Snapshot(
        val engine: String,
        val asr: String,
        val asrReady: Boolean,
        val modelTier: String,
        val modelReady: Boolean,
        val freeRam: String,
        val totalRam: String,
        val freeDisk: String,
        val mic: String,
        val offline: String,
        val version: String
    )

    fun snapshot(ctx: Context): Snapshot {
        val app = ctx.applicationContext
        val engine = try { StatusText.engine(EngineChoice.get(app).name) } catch (_: Throwable) { "مش معروف" }

        var asrText = "مش معروف"
        var asrReady = false
        try {
            val o = JSONObject(AsrBridge.statusJson())
            asrReady = o.optBoolean("ready", false)
            asrText = StatusText.asr(
                o.optString("state", ""),
                o.optInt("percent", 0),
                asrReady,
                o.optString("reason", "")
            )
        } catch (_: Throwable) {}

        var tier = ""
        var modelReady = false
        try {
            val snap = NativeModels.snapshot(app)
            tier = snap.runningTier
            /* «جاهز» معناها التير اللي بيتكلم فعلًا جاهز — مش إن فيه تير تاني نازل على الموبايل. */
            modelReady = tier.isNotBlank() && snap.rows.firstOrNull { it.tier == tier }?.ready == true
        } catch (_: Throwable) {}

        val freeRam = try { BrainPins.sizeLabel(AndroidProbes.availRamBytes(app)) } catch (_: Throwable) { "؟" }
        val totalRam = try { BrainPins.sizeLabel(AndroidProbes.totalRamBytes(app)) } catch (_: Throwable) { "؟" }
        val freeDisk = try { BrainPins.sizeLabel(AndroidProbes.freeBytes(app.filesDir)) } catch (_: Throwable) { "؟" }

        val mic = try {
            StatusText.yesNo(
                app.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED
            )
        } catch (_: Throwable) {
            "مش معروف"
        }

        val offline = try { StatusText.yesNo(NovaNet.isOffline(app)) } catch (_: Throwable) { "مش معروف" }

        val version = try {
            val pm = app.packageManager
            val info = pm.getPackageInfo(app.packageName, 0)
            info.versionName + " (" + info.versionCode + ")"
        } catch (_: Throwable) {
            "مش معروف"
        }

        return Snapshot(
            engine = engine,
            asr = asrText,
            asrReady = asrReady,
            modelTier = if (tier.isBlank()) "مفيش" else tier,
            modelReady = modelReady,
            freeRam = freeRam,
            totalRam = totalRam,
            freeDisk = freeDisk,
            mic = mic,
            offline = offline,
            version = version
        )
    }
}
