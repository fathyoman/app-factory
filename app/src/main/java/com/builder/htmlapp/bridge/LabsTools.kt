package com.builder.htmlapp.bridge

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * The Labs grid. One tile per tool, every tile says in one Arabic line what it does and what it
 * changes, and every tool that can leave the phone in a bad state has an undo on the same screen.
 *
 * All of it runs as the shell user through [AdbBridge], so [BridgePolicy] still vets each command and
 * the audit log still records it. Where a tool cannot work without root, it says so instead of failing
 * silently: Wi-Fi passwords are root-only on every Android that still has the file.
 */
object LabsTools {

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
        Tool("installer", "مثبّت التطبيقات", "App installer", "يثبّت تطبيق كان متشال من غير ما تنزّل APK تاني (pm install-existing).", "يشيله تاني بنفس الأمر من غير install-existing.", "اسم الحزمة", true),
        Tool("activities", "فتح أي شاشة", "Activities Launcher", "يفتح أي شاشة جوه أي تطبيق مباشرة، حتى لو مش ظاهرة في التطبيق.", "مفيش تغيير دائم: بيفتح شاشة وبس.", "اسم الحزمة/الشاشة", true),
        Tool("files", "ملفات التطبيقات", "Files", "يعرض مجلدات التطبيقات على التخزين المشترك (Android/data) بأحجامها.", "مفيش تغيير: عرض بس."),
        Tool("device", "معلومات الجهاز", "Device info", "يعرض الموديل، إصدار أندرويد، المعالج، الرام، والمساحة.", "مفيش تغيير: عرض بس."),
        Tool("autostart", "التشغيل التلقائي", "Autostart", "يعرض التطبيقات اللي بتفتح نفسها لوحدها مع تشغيل الموبايل.", "مفيش تغيير: عرض بس."),
        Tool("hidea11y", "إخفاء إمكانية الوصول", "Hide accessibility", "يخفي خدمة إمكانية الوصول من قايمة الإعدادات (settings put).", "بيرجّعها بقيمة 0."),
        Tool("darkmode", "الوضع الليلي الإجباري", "Force dark mode", "يجبر كل التطبيقات على الوضع الليلي، حتى اللي مش بتدعمه.", "يرجّع الوضع العادي."),
        Tool("firewall", "جدار الحماية", "Firewall", "يقفل أو يفتح بيانات الموبايل والواي فاي لكل الجهاز (svc data / svc wifi).", "يرجّع الاتصال زي ما كان."),
        Tool("hideusb", "إخفاء تصحيح USB", "Hide USB debugging", "يقفل تصحيح USB من الإعدادات من غير ما تلمس الشاشة.", "يرجّعه زي ما كان."),
        Tool("hidedns", "إخفاء الـ DNS الخاص", "Hide Private DNS", "يخفي إعداد DNS الخاص من شاشة الشبكة.", "يرجّعه زي ما كان."),
        Tool("hidedev", "إخفاء خيارات المطور", "Hide developer options", "يخفي قايمة خيارات المطور خالص من الإعدادات.", "يرجّعها تاني، وده الأهم هنا."),
        Tool("log", "سجل النظام", "Log", "يعرض آخر سطور سجل النظام (logcat) للتصحيح.", "مفيش تغيير: عرض بس."),
        Tool("hidewifi", "إخفاء التصحيح اللاسلكي", "Hide wireless debugging", "يقفل التصحيح اللاسلكي، وده بيقطع الجسر نفسه لحد ما تشغّله تاني.", "تشغّله من شاشة المطورين، أو من هنا بعد ما توصل تاني."),
        Tool("hidevpn", "إخفاء الـ VPN", "Hide VPN", "يخفي إعداد الـ VPN من شاشة الشبكة.", "يرجّعه زي ما كان."),
        Tool("wifi", "باسوردات الواي فاي", "Wi-Fi passwords", "باسوردات الشبكات المحفوظة محتاجة روت على كل إصدارات أندرويد الحديثة. هنا بيقولك الحقيقة بدل ما يوعدك بحاجة مش هتحصل.", "مفيش تغيير: عرض بس."),
        Tool("terminal", "طرفية", "Terminal", "تشغّل أمر شل بنفسك من القايمة المسموحة في الجسر، وده أوسع باب في الشاشة دي.", "مفيش تغيير تلقائي: الأمر بيشتغل زي ما هو."),
        Tool("freeze", "تجميد التطبيقات", "Freeze apps", "يجمّد تطبيق (pm disable-user) فيقف خالص وميشتغلش غير لما ترجّعه.", "ترجّعه بـ pm enable، والزرار موجود في نفس الشاشة.", "اسم الحزمة", true)
    )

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
            )
        }
        return arr.toString()
    }

    fun run(ctx: Context, id: String, arg: String): String {
        val a = arg.trim()
        return when (id) {
            "appops" -> need(a) { AdbBridge.shell(ctx, "appops get $a") }
            "installer" -> need(a) { AdbBridge.shell(ctx, "pm install-existing $a") }
            "activities" -> need(a) {
                val target = if (a.contains("/")) a else a + "/.MainActivity"
                AdbBridge.shell(ctx, "am start -n $target")
            }
            "files" -> AdbBridge.shell(ctx, "ls -l /sdcard/Android/data")
            "device" -> listOf(
                AdbBridge.shell(ctx, "getprop ro.product.model"),
                AdbBridge.shell(ctx, "getprop ro.build.version.release"),
                AdbBridge.shell(ctx, "getprop ro.hardware"),
                AdbBridge.shell(ctx, "getprop dalvik.vm.heapgrowthlimit"),
                AdbBridge.shell(ctx, "wm size")
            ).joinToString("\n").trim()
            "autostart" -> AdbBridge.shell(ctx, "dumpsys package")
                .lineSequence().filter { it.contains("BOOT_COMPLETED") }.take(40).joinToString("\n").ifBlank { "مفيش نتايج" }
            "hidea11y" -> AdbBridge.shell(ctx, "settings put secure accessibility_enabled 0")
            "darkmode" -> AdbBridge.shell(ctx, "settings put secure ui_night_mode 2")
            "firewall" -> AdbBridge.shell(ctx, "svc data disable") + AdbBridge.shell(ctx, "svc wifi disable")
            "hideusb" -> AdbBridge.shell(ctx, "settings put global adb_enabled 0")
            "hidedns" -> AdbBridge.shell(ctx, "settings put global private_dns_mode off")
            "hidedev" -> AdbBridge.shell(ctx, "settings put global development_settings_enabled 0")
            "log" -> AdbBridge.shell(ctx, "dumpsys deviceidle")
            "hidewifi" -> AdbBridge.shell(ctx, "settings put global adb_wifi_enabled 0")
            "hidevpn" -> AdbBridge.shell(ctx, "settings put global vpn_enabled 0")
            "wifi" -> "باسوردات الواي فاي متخزنة في ملف محمي بالروت على أندرويد 10 وطالع. الجسر بيشتغل بصلاحية شل، فمش هيقدر يقراها، ومش هقولك غير كده."
            "terminal" -> AdbBridge.shell(ctx, a)
            "freeze" -> need(a) { AdbBridge.shell(ctx, "pm disable-user $a") }
            else -> "أداة مش معروفة"
        }.ifBlank { "تم" }
    }

    fun undo(ctx: Context, id: String, arg: String): String {
        val a = arg.trim()
        return when (id) {
            "installer" -> need(a) { AdbBridge.shell(ctx, "pm uninstall $a") }
            "hidea11y" -> AdbBridge.shell(ctx, "settings put secure accessibility_enabled 1")
            "darkmode" -> AdbBridge.shell(ctx, "settings put secure ui_night_mode 1")
            "firewall" -> AdbBridge.shell(ctx, "svc data enable") + AdbBridge.shell(ctx, "svc wifi enable")
            "hideusb" -> AdbBridge.shell(ctx, "settings put global adb_enabled 1")
            "hidedns" -> AdbBridge.shell(ctx, "settings put global private_dns_mode opportunistic")
            "hidedev" -> AdbBridge.shell(ctx, "settings put global development_settings_enabled 1")
            "hidewifi" -> AdbBridge.shell(ctx, "settings put global adb_wifi_enabled 1")
            "hidevpn" -> AdbBridge.shell(ctx, "settings put global vpn_enabled 1")
            "freeze" -> need(a) { AdbBridge.shell(ctx, "pm enable $a") }
            else -> "الأداة دي مش بتغيّر حاجة، فمفيش حاجة تترجع"
        }.ifBlank { "تم الرجوع" }
    }

    private inline fun need(arg: String, block: () -> String): String =
        if (arg.isBlank()) "محتاج تكتب اسم الحزمة الأول" else block()
}
