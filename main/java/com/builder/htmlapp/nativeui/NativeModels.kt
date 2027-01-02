package com.builder.htmlapp.nativeui

import android.content.Context
import com.builder.htmlapp.localbrain.AndroidProbes
import com.builder.htmlapp.localbrain.BrainInstall
import com.builder.htmlapp.localbrain.BrainPins
import com.builder.htmlapp.localbrain.EngineChoice
import com.builder.htmlapp.localbrain.EngineKind
import com.builder.htmlapp.localbrain.GgufBrain
import com.builder.htmlapp.localbrain.GgufBrainInstall
import com.builder.htmlapp.localbrain.GgufPin
import com.builder.htmlapp.localbrain.LocalBrain
import com.builder.htmlapp.localbrain.ModelDownloadService

/**
 * كل اللي شاشة الإعدادات بتقراه أو بتعمله في الموديلات، في مكان واحد.
 *
 * مفيش منطق جديد هنا: نفس المسارات اللي الصفحة بتستخدمها — GgufBrain للتير، GgufBrainInstall
 * للحالة، وModelDownloadService للتنزيل (خدمة أمامية بتكمّل والشاشة مقفولة). الشاشة بترسم بس.
 */
object NativeModels {

    data class Row(
        val tier: String,
        val label: String,
        val sizeText: String,
        val ramText: String,
        val stateText: String,
        val percent: Int,
        val ready: Boolean,
        val downloading: Boolean,
        val chosen: Boolean,
        val running: Boolean,
        val fitsRam: Boolean,
        /**
         * false = السطر مش تير في `BrainPins` (زي LiteRT-LM): بيتعرض بحالته بس، ومفيش عليه
         * «اختار»/«نزّل»/«امسح» بتاع التيّرز.
         */
        val managed: Boolean = true
    )

    data class Snapshot(
        val rows: List<Row>,
        val engine: EngineKind,
        val runningTier: String,
        val runningWhy: String,
        val freeRamText: String,
        val anyDownloading: Boolean
    )

    fun snapshot(ctx: Context): Snapshot {
        val app = ctx.applicationContext
        val engine = try { EngineChoice.get(app) } catch (_: Throwable) { EngineKind.GGUF }
        val choice = try { GgufBrain.pick(app) } catch (_: Throwable) { null }
        /* «شغال دلوقتي» = المحرك المحمّل، مش خطة الرام. pick() بتقول التير اللي **ممكن** يشتغل؛
           liveTier() بتقول اللي شغال فعلًا، و"" لو مفيش محرك محمّل. ومع LiteRT مفيش تير gguf شغال. */
        val runningTier = if (engine == EngineKind.LITERTLM) "" else try {
            GgufBrain.liveTier()
        } catch (_: Throwable) {
            ""
        }
        val runningWhy = choice?.reason ?: ""
        val freeRam = try { AndroidProbes.availRamBytes(app) } catch (_: Throwable) { 0L }
        val override = try { GgufBrain.tierOverride(app) } catch (_: Throwable) { null }
        val rows = ArrayList<Row>()
        var downloading = false
        for (pin in BrainPins.ALL) {
            val install: BrainInstall? = try { GgufBrainInstall(app, pin).state() } catch (_: Throwable) { null }
            val state = install?.state
            val percent = install?.percent ?: 0
            val isDownloading = state == com.builder.htmlapp.localbrain.BrainModelState.DOWNLOADING
            if (isDownloading) downloading = true
            val fits = try {
                BrainPins.ramFits(pin, freeRam, GgufBrain.modelFile(app, pin))
            } catch (_: Throwable) {
                false
            }
            rows.add(
                Row(
                    tier = pin.tier,
                    label = pin.label,
                    sizeText = BrainPins.sizeLabel(pin.bytes),
                    ramText = BrainPins.sizeLabel(pin.needFreeRamBytes),
                    stateText = if (install == null) "مش معروف" else ModelRowText.state(install.state, percent, install.reason),
                    percent = percent,
                    ready = install?.ready == true,
                    downloading = isDownloading,
                    chosen = override != null && override == pin.tier,
                    running = pin.tier == runningTier,
                    fitsRam = fits
                )
            )
        }
        /* سطر محرك LiteRT-LM: كان غايب خالص، فالمحرك المختار مالوش أي عرض على الشاشة. */
        val litert = try {
            com.builder.htmlapp.localbrain.BrainModelInstall(app).state()
        } catch (_: Throwable) {
            null
        }
        rows.add(
            ModelsRows.litert(
                engine = engine,
                state = litert?.state,
                percent = litert?.percent ?: 0,
                reason = litert?.reason ?: "",
                sizeText = try {
                    BrainPins.sizeLabel(com.builder.htmlapp.localbrain.BrainModelPin.BYTES)
                } catch (_: Throwable) {
                    "—"
                }
            )
        )
        return Snapshot(
            rows = rows,
            engine = engine,
            runningTier = runningTier,
            runningWhy = runningWhy,
            freeRamText = BrainPins.sizeLabel(freeRam),
            anyDownloading = downloading
        )
    }

    /** اختيار تير بالإيد: بيتحفظ، والمحرك الشغال بيتفكّ عشان اللي بعده يفتح التير الجديد. */
    fun choose(ctx: Context, tier: String): String {
        val app = ctx.applicationContext
        if (tier == ModelsRows.LITERT_TIER) return "المحرك بيتغيّر من فوق (llama.cpp / LiteRT-LM)، مش من سطر الموديل."
        return try {
            GgufBrain.setTierOverride(app, tier)
            GgufBrain.unload()
            "اتظبط: " + tier + ". الرد الجاي هيفتح الموديل ده."
        } catch (t: Throwable) {
            "مقدرتش أظبط الموديل: " + (t.message ?: t.javaClass.simpleName)
        }
    }

    /**
     * تنزيل تير بعينه — التير بتاع الصف اللي المستخدم داس عليه.
     *
     * كان بينادي `start` من غير تير، والخدمة بتنزّل خطة الرام: الدوسة على صف مش هو اللي الخطة
     * اختارته كانت بتنزّل تير تاني، والصف يفضل «مش منزّل».
     */
    fun download(ctx: Context, tier: String): String = try {
        ModelDownloadService.start(ctx.applicationContext, userTap = true, tier = tier)
        "التنزيل بدأ لـ" + tier + ". بيكمّل حتى لو قفلت الشاشة."
    } catch (t: Throwable) {
        "التنزيل مابدأش: " + (t.message ?: t.javaClass.simpleName)
    }

    fun cancelDownload(ctx: Context): String = try {
        ModelDownloadService.cancel(ctx.applicationContext)
        "التنزيل وقف، والجزء اللي نزل محفوظ عشان يكمّل بعدين."
    } catch (t: Throwable) {
        "مقدرتش أوقف التنزيل: " + (t.message ?: t.javaClass.simpleName)
    }

    fun delete(ctx: Context, tier: String): String {
        val app = ctx.applicationContext
        if (tier == ModelsRows.LITERT_TIER) return "ملف LiteRT-LM بيتشال من مسار المحرك، مش من هنا."
        val pin: GgufPin? = BrainPins.byTier(tier)
        if (pin == null) return "تير مش معروف: " + tier
        return try {
            val after = GgufBrainInstall(app, pin).delete()
            "اتمسح. الحالة دلوقتي: " + ModelRowText.state(after.state, after.percent, after.reason)
        } catch (t: Throwable) {
            "مقدرتش أمسح: " + (t.message ?: t.javaClass.simpleName)
        }
    }

    /** تبديل المحرك: بيتحفظ، والاتنين بيتفكّوا عشان مفيش محركين في الرام. */
    fun setEngine(ctx: Context, kind: EngineKind): String {
        val app = ctx.applicationContext
        return try {
            EngineChoice.set(app, kind)
            try { GgufBrain.unload() } catch (_: Throwable) {}
            try { LocalBrain.unload() } catch (_: Throwable) {}
            if (kind == EngineKind.LITERTLM) "المحرك بقى LiteRT-LM." else "المحرك بقى llama.cpp (ملفات gguf)."
        } catch (t: Throwable) {
            "مقدرتش أبدّل المحرك: " + (t.message ?: t.javaClass.simpleName)
        }
    }
}
