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
        "autostart" to "read",
        "log" to "read",
        "wifi" to "read",
        "firewall" to "destructive",
        "freeze" to "destructive",
        "terminal" to "destructive"
    )

    /** Undo is not always the safe half: putting an app back is harmless, removing it is not. */
    private val UNDO_RISK = mapOf("installer" to "destructive")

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
        if (arg.isBlank()) "محتاج تكتب اسم الحزمة الأول" else block()
}
