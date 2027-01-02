package com.builder.htmlapp.nativeui

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import com.builder.htmlapp.localbrain.AndroidProbes
import com.builder.htmlapp.localbrain.BrainPins
import com.builder.htmlapp.localbrain.GgufBrain
import com.builder.htmlapp.localbrain.SqliteMemoryStore
import java.util.Calendar
import java.util.concurrent.Executors

/**
 * تنفيذ أدوات القراءة قبل أي رد.
 *
 * كل جواب هنا مبني على قراءة حقيقية من الجهاز أو من الذاكرة المحفوظة، ومفيش موديل بيدّعي حاجة:
 * الوقت من ساعة الموبايل، البطارية من البطارية، والمساحة والرام من نفس اللي شاشة الحالة بتقراه.
 * البحث في الكلام بيرجع اللي اتقال فعلًا، ولو مفيش يقول مفيش.
 */
object NativeToolRunner {

    data class Answer(val text: String, val ok: Boolean)

    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "nova-native-tool").apply { isDaemon = true }
    }

    fun run(ctx: android.content.Context, tool: NativeTool, said: String, done: (Answer) -> Unit) {
        worker.execute { done(execute(ctx, tool, emptyMap(), said)) }
    }

    /** نفس التنفيذ بس على الخيط اللي بيناديه: الحلقة بتاعت الأدوات بتشتغل في خيطها هي. */
    fun runBlocking(ctx: android.content.Context, tool: NativeTool, args: Map<String, String>, said: String): Answer =
        execute(ctx, tool, args, said)

    private fun execute(ctx: android.content.Context, tool: NativeTool, args: Map<String, String>, said: String): Answer {
        val app = ctx.applicationContext
        return try {
            when (tool) {
                NativeTool.TIME -> Answer(timeSentence(), true)
                NativeTool.BATTERY -> battery(app)
                NativeTool.STORAGE -> Answer(
                    "المساحة الفاضية على الموبايل: " + BrainPins.sizeLabel(AndroidProbes.freeBytes(app.filesDir)) + ".",
                    true
                )
                NativeTool.RAM -> Answer(
                    "الرام الفاضية: " + BrainPins.sizeLabel(AndroidProbes.availRamBytes(app)) +
                        " من " + BrainPins.sizeLabel(AndroidProbes.totalRamBytes(app)) + ".",
                    true
                )
                NativeTool.STATUS -> status(app)
                NativeTool.MEMORY -> memory(app, arg(args, "query").ifBlank { said })
                NativeTool.CALC -> fromMath(ToolMath.calc(arg(args, "expr")))
                NativeTool.STATS -> fromMath(ToolMath.stats(arg(args, "numbers")))
                NativeTool.MONTE_CARLO -> {
                    val lo = arg(args, "min").toDoubleOrNull()
                    val mid = arg(args, "likely").toDoubleOrNull()
                    val hi = arg(args, "max").toDoubleOrNull()
                    if (lo == null || mid == null || hi == null) {
                        Answer("محتاج تلات أرقام: min و likely و max.", false)
                    } else {
                        fromMath(ToolMath.monteCarlo(lo, mid, hi))
                    }
                }
                NativeTool.REDACT -> fromText(ToolText.redact(arg(args, "text").ifBlank { said }))
                NativeTool.SECRET_SCAN -> fromText(ToolText.secretScan(arg(args, "text").ifBlank { said }))
                NativeTool.COMPARE -> fromText(ToolText.compare(arg(args, "a"), arg(args, "b")))
                NativeTool.LINK_CHECK -> fromText(ToolText.linkCheck(arg(args, "url").ifBlank { said }))
                NativeTool.DEVICE_INFO -> deviceInfo(app)
                NativeTool.CAPABILITIES -> capabilities(app)
                NativeTool.CHECK_ENGINE -> checkEngine(app)
                NativeTool.DAY_DIGEST -> dayDigest(app)
                NativeTool.STORAGE_SCAN -> storageScan(app)
                NativeTool.LIST_APPS -> listApps(app)
                NativeTool.INSTALL_PACK -> installPack(app, said)
            }
        } catch (t: Throwable) {
            Answer("مقدرتش أقرا دي: " + (t.message ?: t.javaClass.simpleName), false)
        }
    }

    /**
     * «نزّل مهارة أوراد»: الاسم من الكلام، والحزمة من السجل، والتنزيل **بعد كارت موافقة**.
     *
     * كان بينادي `PackStore.installNow` على طول: تنزيل وتسطيب على الموبايل من غير موافقة، بينما
     * فتح تطبيق أو تشغيل فلاشة بياخدوا كارت. دلوقتي الطلب بيتحط في [PendingActions] والرد بيقول
     * «مستني موافقتك» — مفيش كتابة على الجهاز قبل الدوسة. الاختيار والكلام في [PackPick].
     */
    private fun installPack(app: android.content.Context, said: String): Answer {
        val want = NativeIntent.installRequest(said) ?: return Answer("مش فاهم أنزّل إيه.", false)
        val packs = com.builder.htmlapp.pkg.PackStore
        val known = packs.items(packs.registryJson(app), emptySet())
            .map { PackPick.Item(it.id, it.titleAr, it.ready) }
        val pick = PackPick.resolve(want, known) { NativeIntent.norm(it) }
        val text = PackPick.message(pick)
        if (text != null) return Answer(text, false)
        val one = (pick as PackPick.Result.One).item
        PendingActions.create(PackPick.cardTitle(one), PackPick.cardBody(one), System.currentTimeMillis()) {
            val outcome = packs.installNow(app, one.id)
            outcome.ok to outcome.text
        }
        return Answer(PackPick.waiting(one), false)
    }

    private fun arg(args: Map<String, String>, key: String): String = args[key]?.trim().orEmpty()

    private fun fromMath(o: ToolMath.Out): Answer = Answer(o.text, o.ok)

    private fun fromText(o: ToolText.Out): Answer = Answer(o.text, o.ok)

    /**
     * اللي نوفا بتعمله فعلًا في الشات الأصلي — من التركيب المسجّل نفسه.
     *
     * كان بيسرد `NativeSkills` + أدوات المخزن بس، ويقول إن «تحكم في التطبيقات، الشاشة، الشبكة،
     * والملفات» لسه في الواجهة القديمة. وده غلط: `NativeAgent.storeSkills` بيسجّل الشاشة والملفات
     * والتليفون والنظام… في الشات الأصلي. القايمة بقت من نفس اللي الحلقة بتاخده.
     */
    private fun capabilities(app: android.content.Context): Answer {
        val ids = try { NativeAgent.registeredIds(app) } catch (t: Throwable) { emptyList() }
        if (ids.isEmpty()) {
            return Answer("مقدرتش أقرا قايمة الأدوات المتسجلة: " + "مفيش أداة متسجلة في النسخة دي.", false)
        }
        val sb = StringBuilder()
        sb.append("الشات الأصلي بيعمل: كلام كتابة وصوت، حفظ المحادثة، وإعدادات وموديلات وحالة.\n")
        sb.append("الأدوات المتسجلة دلوقتي (").append(ids.size).append("): ")
        sb.append(ids.joinToString("، "))
        if (!NativeUiFlag.storeEnabled(app)) {
            sb.append("\n\nأدوات المخزن والشاشة والتطبيقات والملفات مش متسجلة: مفتاح «أدوات الموديل والمخزن» مقفول في الإعدادات.")
        } else {
            sb.append("\n\nدي القايمة اللي الحلقة بتشوفها فعلًا — أي أداة مش فيها مش متسجلة دلوقتي.")
        }
        return Answer(sb.toString(), true)
    }

    private fun checkEngine(ctx: android.content.Context): Answer {
        val s = try { NativeModels.snapshot(ctx) } catch (t: Throwable) {
            return Answer("مقدرتش أقرا المحرك: " + (t.message ?: t.javaClass.simpleName), false)
        }
        val sb = StringBuilder()
        sb.append("المحرك: ").append(if (s.engine.name == "LITERTLM") "LiteRT-LM" else "llama.cpp")
        sb.append("\nالتير الشغال: ").append(if (s.runningTier.isBlank()) "مفيش" else s.runningTier)
        sb.append("\nالرام الفاضية: ").append(s.freeRamText)
        for (r in s.rows) {
            sb.append("\n• ").append(r.label).append(" (").append(r.sizeText).append("): ").append(r.stateText)
            if (r.running) sb.append(" — شغال")
        }
        return Answer(sb.toString(), true)
    }

    /** ملخص النهاردة من الشات الأصلي بس — والصفحة القديمة ليها ذاكرتها، وده بيقول كده. */
    private fun dayDigest(ctx: android.content.Context): Answer {
        val store = try { SqliteMemoryStore(ctx) } catch (_: Throwable) { null }
            ?: return Answer("الذاكرة مش متاحة في النسخة دي.", false)
        return try {
            val cal = java.util.Calendar.getInstance()
            cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
            cal.set(java.util.Calendar.MINUTE, 0)
            cal.set(java.util.Calendar.SECOND, 0)
            cal.set(java.util.Calendar.MILLISECOND, 0)
            val from = cal.timeInMillis
            val rows = store.last(NativeChatSession.CONV, 400).filter { it.ts >= from }
            if (rows.isEmpty()) {
                Answer("مفيش كلام النهاردة في الشات الأصلي. (المحادثات اللي في الواجهة القديمة ليها ذاكرة تانية.)", true)
            } else {
                val sb = StringBuilder("النهاردة في الشات الأصلي:\n")
                for (r in rows) {
                    val who = if (r.role == NativeChatSession.USER) "إنت" else "أنا"
                    sb.append("• ").append(who).append(": ").append(oneLine(r.content)).append("\n")
                }
                Answer(sb.toString().trimEnd(), true)
            }
        } catch (t: Throwable) {
            Answer("مقدرتش أقرا النهاردة: " + (t.message ?: t.javaClass.simpleName), false)
        } finally {
            try { store.close() } catch (_: Throwable) {}
        }
    }

    /** المساحة: الفاضي، وحجم الموديلات اللي على الموبايل. أرقام من الجهاز. */
    private fun storageScan(ctx: android.content.Context): Answer {
        val free = try { BrainPins.sizeLabel(AndroidProbes.freeBytes(ctx.filesDir)) } catch (_: Throwable) { "؟" }
        var models = 0L
        val sb = StringBuilder()
        sb.append("الفاضي على الموبايل: ").append(free)
        try {
            for (pin in BrainPins.ALL) {
                val f = GgufBrain.modelFile(ctx, pin)
                if (f.isFile) {
                    models += f.length()
                    sb.append("\n• ").append(pin.label).append(": ").append(BrainPins.sizeLabel(f.length()))
                }
            }
        } catch (_: Throwable) {}
        if (models == 0L) sb.append("\nمفيش موديلات منزّلة.")
        return Answer(sb.toString(), true)
    }

    private fun listApps(ctx: android.content.Context): Answer {
        return try {
            val pm = ctx.packageManager
            val intent = android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER)
            val infos = pm.queryIntentActivities(intent, 0)
            val names = infos.mapNotNull { it.loadLabel(pm)?.toString() }.distinct().sorted()
            if (names.isEmpty()) {
                Answer("مش قادر أقرا التطبيقات من الموبايل دلوقتي.", false)
            } else {
                Answer("التطبيقات على الموبايل (" + names.size + "):\n" + names.joinToString("\n") { "- $it" }, true)
            }
        } catch (t: Throwable) {
            Answer("قراءة التطبيقات وقعت: " + (t.message ?: t.javaClass.simpleName), false)
        }
    }

    private fun deviceInfo(ctx: android.content.Context): Answer {
        val sb = StringBuilder()
        sb.append("الموبايل: ").append(android.os.Build.MANUFACTURER).append(' ').append(android.os.Build.MODEL)
        sb.append("\nأندرويد: ").append(android.os.Build.VERSION.RELEASE)
        sb.append(" (API ").append(android.os.Build.VERSION.SDK_INT).append(')')
        return Answer(sb.toString(), true)
    }

    private fun timeSentence(): String {
        val now = Calendar.getInstance()
        val days = arrayOf("الأحد", "الاثنين", "الثلاثاء", "الأربعاء", "الخميس", "الجمعة", "السبت")
        val months = arrayOf(
            "يناير", "فبراير", "مارس", "أبريل", "مايو", "يونيو",
            "يوليو", "أغسطس", "سبتمبر", "أكتوبر", "نوفمبر", "ديسمبر"
        )
        val h24 = now.get(Calendar.HOUR_OF_DAY)
        val minute = now.get(Calendar.MINUTE)
        val h12 = if (h24 % 12 == 0) 12 else h24 % 12
        val part = when {
            h24 < 5 -> "بالليل"
            h24 < 12 -> "الصبح"
            h24 < 17 -> "بعد الظهر"
            h24 < 20 -> "بالليل"
            else -> "بالليل"
        }
        val mm = if (minute < 10) "0$minute" else "" + minute
        return "دلوقتي " + days[now.get(Calendar.DAY_OF_WEEK) - 1] + " " +
            now.get(Calendar.DAY_OF_MONTH) + " " + months[now.get(Calendar.MONTH)] + " " +
            now.get(Calendar.YEAR) + "، الساعة " + h12 + ":" + mm + " " + part + "."
    }

    private fun battery(ctx: Context): Answer {
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val i: Intent? = try { ctx.registerReceiver(null, filter) } catch (_: Throwable) { null }
        val level = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        if (level < 0 || scale <= 0) return Answer("البطارية مش معروفة دلوقتي.", false)
        val pct = Math.round(level * 100f / scale)
        val status = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        return Answer("البطارية " + pct + "٪" + (if (charging) " وبتشحن." else "."), true)
    }

    private fun status(ctx: Context): Answer {
        val s = try {
            NativeStatus.snapshot(ctx)
        } catch (t: Throwable) {
            return Answer("مقدرتش أقرا الحالة: " + (t.message ?: t.javaClass.simpleName), false)
        }
        val sb = StringBuilder()
        sb.append("المحرك: ").append(s.engine).append(".\n")
        sb.append("الموديل: ").append(s.modelTier)
        sb.append(if (s.modelReady) " وجاهز." else " ومش جاهز.").append("\n")
        sb.append("السمع: ").append(s.asr).append(".\n")
        sb.append("المايك: ").append(s.mic).append(".")
        return Answer(sb.toString(), true)
    }

    private fun memory(ctx: Context, said: String): Answer {
        val store = try { SqliteMemoryStore(ctx) } catch (_: Throwable) { null }
        if (store == null) return Answer("الذاكرة مش متاحة في النسخة دي.", false)
        return try {
            val hits = store.search(said, 5)
            if (hits.isEmpty()) {
                Answer("دورت في اللي محفوظ على الموبايل ومفيش حاجة عن ده.", true)
            } else {
                val sb = StringBuilder("اللي محفوظ عندي عن ده:\n")
                for (h in hits) {
                    val who = if (h.role == NativeChatSession.USER) "إنت" else "أنا"
                    sb.append("• ").append(who).append(": ").append(oneLine(h.content)).append("\n")
                }
                Answer(sb.toString().trimEnd(), true)
            }
        } catch (t: Throwable) {
            Answer("البحث في الذاكرة وقع: " + (t.message ?: t.javaClass.simpleName), false)
        } finally {
            try { store.close() } catch (_: Throwable) {}
        }
    }

    private fun oneLine(text: String): String {
        val t = text.replace('\n', ' ').trim()
        return if (t.length > 120) t.substring(0, 120) + "…" else t
    }
}
