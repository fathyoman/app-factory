package com.builder.htmlapp.access

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.LinkedHashMap

/**
 * The Labs grid. One tile per tool, every tile says in one Arabic line what it does and what it
 * changes, and every tool that can leave the phone in a bad state has an undo on the same screen.
 *
 * All of it runs as the shell user through [Access], so [AccessPolicy] still vets each command and
 * the audit log still records it. Where a tool cannot work without root, it says so instead of failing
 * silently: Wi-Fi passwords are root-only on every Android that still has the file.
 */
internal object Labs {
    /** The one capability the tools grid is allowed: a fixed, allowlisted command. */
    private fun shellOut(ctx: android.content.Context, cmd: String): String {
        val r = Broker.run(Capability.SHELL, mapOf("cmd" to cmd))
        /* الفشل بيتسجل هنا، وقت ما يحصل — مش بيتقري من كلام النتيجة بعدين. */
        if (!r.ok) failedNow.set(true)
        return if (r.ok) r.out else r.why
    }


    data class Tool(
        val id: String,
        val title: String,
        val en: String,
        val desc: String,
        val undo: String,
        val argHint: String = "",
        val argRequired: Boolean = false
    )

    val ALL = listOf(
        Tool("appops", "صلاحيات التطبيقات", "App ops", "يعرض كل صلاحية خاصة لتطبيق: الظهور فوق التطبيقات، الملفات، الإشعارات، والمسموح والممنوع منها.", "مفيش تغيير: عرض بس.", "اسم الحزمة مثل com.whatsapp", true),
        Tool("installer", "مثبّت التطبيقات", "App installer", "يثبّت تطبيق كان متشال من غير ما تنزّل ملف التثبيت تاني.", "يشيله تاني، ومن غير ما تنزّل أي حاجة.", "اسم الحزمة", true),
        Tool("activities", "فتح أي شاشة", "Activities Launcher", "يفتح أي شاشة جوه أي تطبيق مباشرة، حتى لو مش ظاهرة في التطبيق.", "مفيش تغيير دائم: بيفتح شاشة وبس.", "اسم الحزمة/الشاشة", true),
        Tool("files", "ملفات التطبيقات", "Files", "يعرض مجلدات التطبيقات على التخزين المشترك بأحجامها.", "مفيش تغيير: عرض بس."),
        Tool("device", "معلومات الجهاز", "Device info", "يعرض الموديل، إصدار أندرويد، المعالج، الرام، والمساحة.", "مفيش تغيير: عرض بس."),
        Tool("theme", "مظهر نوفا", "Nova theme", "يعرض المظاهر المتاحة أو يغيّر ألوان واجهة نوفا ويحفظ الاختيار.", "ارجع للوضع الحالي باستخدام classic.", "معرّف الخلفية أو list", false),
        Tool("selflog", "سجل أخطاء نوفا", "Nova error log", "يعرض آخر تقرير فحص ذاتي محفوظ على الجهاز.", "مفيش تغيير: قراءة بس."),
        Tool("ram", "محلل الرام", "RAM analyzer", "يقرأ تقرير أندرويد الحقيقي ويرتب أعلى التطبيقات حسب PSS.", "مفيش تغيير: قراءة بس."),
        Tool("force_stop", "تحرير الرام", "Free memory", "يقفل تطبيقًا عاديًا تختاره بعد موافقتك، ويحمي نوفا وتطبيقات النظام.", "افتح التطبيق مرة أخرى.", "اسم الحزمة", true),
        Tool("selftest", "فحص نوفا الذاتي", "Nova self-test", "يفحص الجسر والرام والتطبيقات والخلفيات والتخزين والصوت المحلي.", "مفيش تغيير: فحص بس."),
        Tool("autostart", "التشغيل التلقائي", "Autostart", "يعرض التطبيقات اللي بتفتح نفسها لوحدها مع تشغيل الموبايل.", "مفيش تغيير: عرض بس."),
        Tool("hidea11y", "إخفاء إمكانية الوصول", "Hide accessibility", "يخفي خدمة إمكانية الوصول من قايمة الإعدادات.", "بيرجّعها بقيمة 0."),
        Tool("darkmode", "الوضع الليلي الإجباري", "Force dark mode", "يجبر كل التطبيقات على الوضع الليلي، حتى اللي مش بتدعمه.", "يرجّع الوضع العادي."),
        Tool("firewall", "جدار الحماية", "Firewall", "يقفل أو يفتح بيانات الموبايل والواي فاي لكل الجهاز.", "يرجّع الاتصال زي ما كان."),
        Tool("hideusb", "إخفاء تصحيح USB", "Hide USB debugging", "يقفل تصحيح USB من الإعدادات من غير ما تلمس الشاشة.", "يرجّعه زي ما كان."),
        Tool("hidedns", "إخفاء الـ DNS الخاص", "Hide Private DNS", "يخفي إعداد DNS الخاص من شاشة الشبكة.", "يرجّعه زي ما كان."),
        Tool("hidedev", "إخفاء خيارات المطور", "Hide developer options", "يخفي قايمة خيارات المطور خالص من الإعدادات.", "يرجّعها تاني، وده الأهم هنا."),
        Tool("log", "سجل النظام", "Log", "يعرض آخر سطور سجل النظام للتصحيح.", "مفيش تغيير: عرض بس."),
        Tool("hidewifi", "إخفاء التصحيح اللاسلكي", "Hide wireless debugging", "يقفل التصحيح اللاسلكي، وده بيقطع الجسر نفسه لحد ما تشغّله تاني.", "تشغّله من شاشة المطورين، أو من هنا بعد ما توصل تاني."),
        Tool("hidevpn", "إخفاء الـ VPN", "Hide VPN", "يخفي إعداد الـ VPN من شاشة الشبكة.", "يرجّعه زي ما كان."),
        Tool("wifi", "باسوردات الواي فاي", "Wi-Fi passwords", "باسوردات الشبكات المحفوظة محتاجة روت على كل إصدارات أندرويد الحديثة. هنا بيقولك الحقيقة بدل ما يوعدك بحاجة مش هتحصل.", "مفيش تغيير: عرض بس."),
        Tool("terminal", "طرفية", "Terminal", "تشغّل أمر بنفسك من القايمة المسموحة في الجسر، وده أوسع باب في الشاشة دي.", "مفيش تغيير تلقائي: الأمر بيشتغل زي ما هو."),
        Tool("freeze", "تجميد التطبيقات", "Freeze apps", "يجمّد تطبيق فيقف خالص وميشتغلش غير لما ترجّعه.", "ترجّعه تاني، والزرار موجود في نفس الشاشة.", "اسم الحزمة", true)
    )

    /**
     * What each tile does to the phone. A destructive tile needs the owner's confirmation first: the
     * page asks, then records the answer through [approve], and only then does the command run.
     */
    private val RISK = mapOf(
        "appops" to "read",
        "files" to "read",
        "device" to "read",
        "ram" to "read",
        "selftest" to "read",
        "selflog" to "read",
        "force_stop" to "change",
        "autostart" to "read",
        "log" to "read",
        "wifi" to "read",
        "firewall" to "destructive",
        "freeze" to "destructive",
        "terminal" to "destructive"
    )

    /** Undo is not always the safe half: putting an app back is harmless, removing it is not. */
    private val UNDO_RISK = mapOf("installer" to "destructive")

    /** نتيجة أداة Labs: نجحت ولا لأ، والنص زي ما هو. */
    data class Outcome(val ok: Boolean, val text: String)

    /** فشل حصل في التنفيذ الحالي (أمر شل رجع فاشل أو وسيط ناقص) — لكل خيط لوحده. */
    private val failedNow: ThreadLocal<Boolean> = ThreadLocal.withInitial { false }

    /**
     * زي [run] بس بتقول كمان إذا كانت نجحت. الفشل بيتسجل وقت حدوثه في [shellOut] و[need]، والرفض
     * بيتعرف من نصه الثابت — مش تخمين على كلمات.
     */
    fun runOutcome(ctx: Context, id: String, arg: String): Outcome {
        failedNow.set(false)
        val text = run(ctx, id, arg)
        val refused = text == CONFIRM_NEEDED
        return Outcome(LabsOutcome.ok(failedNow.get(), refused), text)
    }

    /** نفس الحكاية للتراجع. */
    fun undoOutcome(ctx: Context, id: String, arg: String): Outcome {
        failedNow.set(false)
        val text = undo(ctx, id, arg)
        val refused = text == CONFIRM_NEEDED
        return Outcome(LabsOutcome.ok(failedNow.get(), refused), text)
    }

    /** One confirmed action, valid for two minutes and used once. */
    private val approvals = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private const val CONFIRM_NEEDED =
        "الأمر ده بيغيّر حاجة على الموبايل. أكّده من الشاشة الأول، وبعدها هيتنفّذ."

    fun riskOf(id: String, undo: Boolean = false): String =
        if (undo) UNDO_RISK[id] ?: "change" else RISK[id] ?: "change"

    /** Records the owner's confirmation for one action, after the page asked him. */
    fun approve(id: String, arg: String, undo: Boolean) {
        approvals[approvalKey(id, arg, undo)] = System.currentTimeMillis() + 120_000L
    }

    private fun approvalKey(id: String, arg: String, undo: Boolean): String =
        (if (undo) "undo|" else "run|") + id + "|" + arg.trim()

    /** True only when this exact action was confirmed and the confirmation has not been used yet. */
    private fun consumeApproval(id: String, arg: String, undo: Boolean): Boolean {
        val until = approvals.remove(approvalKey(id, arg, undo)) ?: return false
        return until >= System.currentTimeMillis()
    }

    private fun needsConfirm(id: String, undo: Boolean): Boolean = riskOf(id, undo) == "destructive"

    fun json(): String {
        val arr = JSONArray()
        for (t in ALL) {
            arr.put(
                JSONObject()
                    .put("id", t.id)
                    .put("title", t.title)
                    .put("en", t.en)
                    .put("desc", t.desc)
                    .put("undo", t.undo)
                    .put("argHint", t.argHint)
                    .put("argRequired", t.argRequired)
                    .put("risk", riskOf(t.id))
            )
        }
        return arr.toString()
    }

    fun run(ctx: Context, id: String, arg: String): String {
        val a = arg.trim()
        if (needsConfirm(id, false) && !consumeApproval(id, a, false)) {
            Audit.log(ctx, "refused-confirm", id + " " + a.take(80))
            return CONFIRM_NEEDED
        }
        return when (id) {
            "appops" -> need(a) { shellOut(ctx, "appops get $a") }
            "installer" -> need(a) { shellOut(ctx, "pm install-existing $a") }
            "activities" -> need(a) {
                val target = if (a.contains("/")) a else a + "/.MainActivity"
                shellOut(ctx, "am start -n $target")
            }
            "files" -> shellOut(ctx, "ls -l /sdcard/Android/data")
            "device" -> listOf(
                shellOut(ctx, "getprop ro.product.model"),
                shellOut(ctx, "getprop ro.build.version.release"),
                shellOut(ctx, "getprop ro.hardware"),
                shellOut(ctx, "getprop dalvik.vm.heapgrowthlimit"),
                shellOut(ctx, "wm size")
            ).joinToString("\n").trim()
            "ram" -> memoryReport(ctx)
            "force_stop" -> forceStopUserApp(ctx, a)
            "selftest" -> selfTest(ctx)
            "selflog" -> readSelfLog(ctx)
            "theme" -> setTheme(ctx, a)
            "autostart" -> shellOut(ctx, "dumpsys package")
                .lineSequence().filter { it.contains("BOOT_COMPLETED") }.take(40).joinToString("\n").ifBlank { "مفيش نتايج" }
            "hidea11y" -> shellOut(ctx, "settings put secure accessibility_enabled 0")
            "darkmode" -> shellOut(ctx, "settings put secure ui_night_mode 2")
            "firewall" -> shellOut(ctx, "svc data disable") + shellOut(ctx, "svc wifi disable")
            "hideusb" -> shellOut(ctx, "settings put global adb_enabled 0")
            "hidedns" -> shellOut(ctx, "settings put global private_dns_mode off")
            "hidedev" -> shellOut(ctx, "settings put global development_settings_enabled 0")
            "log" -> shellOut(ctx, "dumpsys deviceidle")
            "hidewifi" -> shellOut(ctx, "settings put global adb_wifi_enabled 0")
            "hidevpn" -> shellOut(ctx, "settings put global vpn_enabled 0")
            "wifi" -> "باسوردات الواي فاي متخزنة في ملف محمي بالروت على أندرويد 10 وطالع. الجسر بيشتغل بصلاحية شل، فمش هيقدر يقراها، ومش هقولك غير كده."
            "terminal" -> shellOut(ctx, a)
            "freeze" -> need(a) { shellOut(ctx, "pm disable-user $a") }
            else -> "أداة مش معروفة"
        }.ifBlank { "تم" }
    }

    private fun memoryReport(ctx: Context): String {
        val raw = shellOut(ctx, "dumpsys meminfo")
        val labels = LinkedHashMap<String, String>()
        try {
            for (info in ctx.packageManager.getInstalledApplications(0)) {
                val label = try { ctx.packageManager.getApplicationLabel(info).toString() } catch (_: Throwable) { info.packageName }
                val protectedApp = (info.flags and (android.content.pm.ApplicationInfo.FLAG_SYSTEM or android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
                labels[info.packageName] = if (protectedApp) label + " [تطبيق نظام محمي]" else label
            }
        } catch (_: Throwable) {}
        return MemoryReport.render(raw, labels)
    }

    private fun forceStopUserApp(ctx: Context, pkg: String): String {
        if (!Regex("^[A-Za-z0-9_.]{3,255}$").matches(pkg)) return "اسم حزمة التطبيق غير صالح."
        if (pkg == ctx.packageName) return "مش هقفل نوفا نفسها."
        val info = try { ctx.packageManager.getApplicationInfo(pkg, 0) } catch (_: Throwable) { null }
            ?: return "التطبيق مش متثبت أو أندرويد مش سامح بعرضه."
        val system = (info.flags and (android.content.pm.ApplicationInfo.FLAG_SYSTEM or
            android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
        if (system) return "حماية نوفا: مش هقفل تطبيق نظام."
        val label = try { ctx.packageManager.getApplicationLabel(info).toString() } catch (_: Throwable) { pkg }
        val result = shellOut(ctx, "am force-stop " + pkg)
        if (result.contains("not allowed", ignoreCase = true) || result.contains("error", ignoreCase = true) || result.contains("رفض"))
            return "ماقدرتش أقفل " + label + ": " + result
        return "أرسلت لأندرويد أمر إيقاف " + label + ". دي قراءة الرام بعد المحاولة:\n" + memoryReport(ctx)
    }

    private fun selfTest(ctx: Context): String {
        val out = StringBuilder("سجل فحص نوفا الذاتي\n")
        fun row(name: String, ok: Boolean, detail: String) {
            out.append(if (ok) "PASS" else "FAIL").append(" | ").append(name).append(" | ").append(detail).append('\n')
        }
        val model = try { shellOut(ctx, "getprop ro.product.model").trim() } catch (_: Throwable) { "" }
        row("جسر أوامر النظام", model.isNotBlank() && !model.contains("رفض"), if (model.isBlank()) "لم يصل رد من الجسر" else model)
        val ram = try { shellOut(ctx, "dumpsys meminfo") } catch (_: Throwable) { "" }
        val hasRam = ram.contains("Total RAM:", ignoreCase = true)
        row("قراءة الرام", hasRam, if (hasRam) "أندرويد رجّع ملخص الذاكرة" else "تعذر قراءة ملخص الرام")
        val apps = try { ctx.packageManager.getInstalledApplications(0).size } catch (_: Throwable) { 0 }
        row("قائمة التطبيقات", apps > 0, if (apps > 0) apps.toString() + " تطبيق ظاهر للنظام" else "قائمة التطبيقات غير متاحة")
        val themeCount = try { com.builder.htmlapp.theme.NovaThemes.all().size } catch (_: Throwable) { 0 }
        val themeOk = themeCount >= 1 && com.builder.htmlapp.theme.NovaThemes.has(com.builder.htmlapp.theme.NovaThemes.DEFAULT)
        row("سجل الخلفيات", themeOk, themeCount.toString() + " خلفية مسجلة")
        val disk = try {
            val stat = android.os.StatFs(ctx.filesDir.absolutePath)
            stat.availableBytes to stat.totalBytes
        } catch (_: Throwable) { 0L to 0L }
        row("مساحة التخزين", disk.second > 0L, if (disk.second > 0L) "متاح " + disk.first / 1048576L + " MB من " + disk.second / 1048576L + " MB" else "تعذر قياس التخزين")
        val voice = try {
            val v = com.builder.htmlapp.engine.tts.TtsPins.default()
            val dir = java.io.File(ctx.filesDir, v.dir)
            val present = v.files.count { java.io.File(dir, it.name).isFile }
            Triple(v.label, present, v.files.size) to (present == v.files.size)
        } catch (_: Throwable) { Triple("غير معروف", 0, 0) to false }
        row("ملفات الصوت المحلي", voice.second, voice.first.first + ": " + voice.first.second + "/" + voice.first.third + " ملف موجود")
        val engine = try { com.builder.htmlapp.localbrain.EngineChoice.get(ctx) } catch (_: Throwable) { com.builder.htmlapp.localbrain.EngineKind.GGUF }
        val modelCheck = try {
            when (engine) {
                com.builder.htmlapp.localbrain.EngineKind.GGUF -> {
                    val pin = com.builder.htmlapp.localbrain.GgufBrain.chosen(ctx)
                    val file = com.builder.htmlapp.localbrain.GgufBrain.modelFile(ctx, pin)
                    val ready = file.isFile && com.builder.htmlapp.localbrain.GgufBrain.isComplete(ctx, pin)
                    ready to (pin.label + " — " + if (ready) "ملف مكتمل" else "الموديل غير مثبت أو غير مكتمل")
                }
                com.builder.htmlapp.localbrain.EngineKind.LITERTLM -> {
                    val install = com.builder.htmlapp.localbrain.BrainModelInstall(ctx).state()
                    install.ready to (engine.label + " — " + install.label)
                }
            }
        } catch (t: Throwable) { false to ("تعذر فحص الموديل: " + (t.message ?: t.javaClass.simpleName)) }
        row("محرك وموديل العقل المحلي", modelCheck.first, engine.label + " — " + modelCheck.second)
        out.append("ملاحظة: الفحص يراجع وجود ملفات المحرك وسلامتها، لكنه لا يشغّل توليدًا ولا يبدّل اختيارك.")
        val report = out.toString()
        try {
            val file = java.io.File(ctx.filesDir, "nova-self-test.log")
            if (file.length() > 262144L) file.writeText("")
            file.appendText("\n[" + System.currentTimeMillis() + "]\n" + report + "\n")
        } catch (_: Throwable) {}
        return report + "\nتم حفظ التقرير في سجل نوفا الداخلي."
    }

    private fun readSelfLog(ctx: Context): String {
        val file = java.io.File(ctx.filesDir, "nova-self-test.log")
        if (!file.isFile || file.length() == 0L) return "لسه مفيش تقرير محفوظ. شغّل فحص نوفا الذاتي الأول."
        return try { file.readText().takeLast(12000) } catch (t: Throwable) { "تعذر قراءة سجل الأخطاء: " + (t.message ?: t.javaClass.simpleName) }
    }

    private fun setTheme(ctx: Context, requested: String): String {
        val id = requested.trim()
        if (id.isBlank() || id.equals("list", ignoreCase = true) || id == "القائمة") {
            val current = com.builder.htmlapp.theme.NovaThemeStore.id(ctx)
            return com.builder.htmlapp.theme.NovaThemes.all().joinToString("\n") {
                (if (it.id == current) "✓ " else "") + it.id + " — " + it.nameAr
            } + "\nالخلفية الحالية: " + current
        }
        if (!com.builder.htmlapp.theme.NovaThemes.has(id)) {
            return "معرّف الخلفية مش موجود. قول list عشان أعرض الخلفيات المتاحة."
        }
        val saved = com.builder.htmlapp.theme.NovaThemeStore.set(ctx, id)
        val actual = com.builder.htmlapp.theme.NovaThemeStore.id(ctx)
        return if (saved && actual == id) {
            val theme = com.builder.htmlapp.theme.NovaThemes.get(id)
            "تم حفظ مظهر نوفا: " + theme.nameAr + ". افتح شاشة المحادثة من جديد لو اللون ما اتحدّثش فورًا."
        } else {
            "فشل تغيير الخلفية؛ الاختيار المحفوظ ما اتغيرش."
        }
    }

    fun undo(ctx: Context, id: String, arg: String): String {
        val a = arg.trim()
        if (needsConfirm(id, true) && !consumeApproval(id, a, true)) {
            Audit.log(ctx, "refused-confirm", "undo " + id + " " + a.take(80))
            return CONFIRM_NEEDED
        }
        return when (id) {
            "installer" -> need(a) { shellOut(ctx, "pm uninstall $a") }
            "hidea11y" -> shellOut(ctx, "settings put secure accessibility_enabled 1")
            "darkmode" -> shellOut(ctx, "settings put secure ui_night_mode 1")
            "firewall" -> shellOut(ctx, "svc data enable") + shellOut(ctx, "svc wifi enable")
            "hideusb" -> shellOut(ctx, "settings put global adb_enabled 1")
            "hidedns" -> shellOut(ctx, "settings put global private_dns_mode opportunistic")
            "hidedev" -> shellOut(ctx, "settings put global development_settings_enabled 1")
            "hidewifi" -> shellOut(ctx, "settings put global adb_wifi_enabled 1")
            "hidevpn" -> shellOut(ctx, "settings put global vpn_enabled 1")
            "freeze" -> need(a) { shellOut(ctx, "pm enable $a") }
            else -> "الأداة دي مش بتغيّر حاجة، فمفيش حاجة تترجع"
        }.ifBlank { "تم الرجوع" }
    }

    private inline fun need(arg: String, block: () -> String): String =
        if (arg.isBlank()) {
            failedNow.set(true)
            "محتاج تكتب اسم الحزمة الأول"
        } else block()
}
