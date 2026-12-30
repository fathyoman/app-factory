package com.builder.htmlapp.access

/**
 * One register of everything Nova can do to the phone, what each thing needs, and how it stands right
 * now. The point is that "not available" never reaches the screen: a capability is ready, or it is
 * waiting for one named step the owner can take, or it needs root, which is a fact about the phone and
 * not a missing feature.
 *
 * Pure Kotlin, no Android types: the whole state matrix is driven by a JVM test, and [DeviceState] is
 * filled once per screen by the caller that can see the live bridge, Shizuku, root and accessibility.
 *
 * The four needs are the ones the owner named:
 *  - [Need.NONE] nothing, the app does it itself;
 *  - [Need.ACCESSIBILITY] the accessibility service Nova already has;
 *  - [Need.SHELL] a shell on the phone, which the wireless-debugging bridge carries today and Shizuku
 *    or root can carry instead, with the same allowlist;
 *  - [Need.ROOT] only a rooted phone.
 *
 * A [Need.SHELL] capability is not tied to one transport: [doors] lists every door that can carry it,
 * and [state] is READY when any of them is live. That is what makes a rooted phone need no rebuild.
 */
internal object CapabilityRegistry {

    /** What a capability needs before it can run. */
    enum class Need { NONE, ACCESSIBILITY, SHELL, ROOT }

    /** How a capability stands on this phone right now. */
    enum class State { READY, NEEDS_SETUP, NEEDS_COMPUTER, NEEDS_ROOT, NEEDS_WIRING }

    /**
     * The live facts the state is computed from. Filled by the screen, never cached: a bridge that was
     * connected two minutes ago is not a fact about now.
     */
    class DeviceState(
        val sdkInt: Int,
        val bridgePaired: Boolean,
        val bridgeConnected: Boolean,
        val shizukuReady: Boolean,
        val rootReady: Boolean,
        val accessibilityOn: Boolean
    )

    /**
     * One capability. [wired] is whether a screen or a tool can reach it today: the register is the
     * whole inventory, so a capability the allowlist already permits but nothing calls yet says so
     * instead of pretending to be finished.
     */
    class Entry(
        val id: String,
        val title: String,
        val need: Need,
        val risk: String,
        val command: String,
        val step: String,
        val wired: Boolean = true
    )

    private const val SHELL_STEP =
        "شغّل «خيارات المطور» و«التصحيح اللاسلكي» من إعدادات الموبايل، وبعدها اربط الجسر من شاشة التحكم في الموبايل."
    private const val A11Y_STEP =
        "شغّل خدمة الوصول بتاعة Nova من إعدادات الموبايل مرة واحدة، وهي اللي بتقرا الشاشة وتدوس."
    private const val ROOT_STEP =
        "القدرة دي محتاجة روت. لو الموبايل اتروّت، نوفا هتشوفه لوحدها وتشتغل من غير أي تحديث."

    private val ENTRIES = listOf(
        // ---- nothing needed: the app does it itself ----
        Entry("open_app", "فتح تطبيق", Need.NONE, "read", "", "التطبيق بيفتح من نفسه، مفيش حاجة مطلوبة."),
        Entry("battery_read", "قراءة البطارية", Need.NONE, "read", "", "التطبيق بيقراها من النظام مباشرة."),

        // ---- accessibility service ----
        Entry("read_screen", "قراءة الشاشة", Need.ACCESSIBILITY, "read", "", A11Y_STEP),
        Entry("tap_screen", "الدوس على الشاشة", Need.ACCESSIBILITY, "destructive", "", A11Y_STEP),
        Entry("back_home", "زرار الرجوع والرئيسية", Need.ACCESSIBILITY, "destructive", "", A11Y_STEP),

        // ---- shell: wireless debugging today, Shizuku or root as the other doors ----
        Entry("grant_permission", "منح صلاحية لتطبيق", Need.SHELL, "change", "pm grant", SHELL_STEP),
        Entry("revoke_permission", "شيل صلاحية من تطبيق", Need.SHELL, "change", "pm revoke", SHELL_STEP),
        Entry("appops_read", "قراءة صلاحيات تطبيق الخاصة", Need.SHELL, "read", "appops get", SHELL_STEP),
        Entry("appops_set", "تغيير صلاحية خاصة", Need.SHELL, "change", "appops set", SHELL_STEP),
        Entry("freeze_app", "تجميد تطبيق", Need.SHELL, "destructive", "pm disable-user", SHELL_STEP),
        Entry("unfreeze_app", "فك تجميد تطبيق", Need.SHELL, "change", "pm enable", SHELL_STEP),
        Entry("uninstall_app", "شيل تطبيق", Need.SHELL, "destructive", "pm uninstall", SHELL_STEP),
        Entry("reinstall_existing", "إرجاع تطبيق متشال", Need.SHELL, "change", "pm install-existing", SHELL_STEP),
        Entry("clear_app_data", "مسح بيانات تطبيق", Need.SHELL, "destructive", "pm clear", SHELL_STEP),
        Entry("force_stop", "قفل تطبيق", Need.SHELL, "change", "am force-stop", SHELL_STEP),
        Entry("open_screen", "فتح شاشة جوه تطبيق", Need.SHELL, "change", "am start -n", SHELL_STEP),
        Entry("list_packages", "قايمة التطبيقات", Need.SHELL, "read", "pm list packages", SHELL_STEP),
        Entry("dump_package", "تفاصيل تطبيق", Need.SHELL, "read", "dumpsys package", SHELL_STEP),
        Entry("read_setting", "قراءة إعداد نظام", Need.SHELL, "read", "settings get", SHELL_STEP),
        Entry("write_setting", "تغيير إعداد نظام", Need.SHELL, "change", "settings put", SHELL_STEP),
        Entry("read_prop", "قراءة خصائص الجهاز", Need.SHELL, "read", "getprop", SHELL_STEP),
        Entry("battery_status", "حالة البطارية من النظام", Need.SHELL, "read", "dumpsys battery", SHELL_STEP),
        Entry("network_toggle", "قفل وفتح النت", Need.SHELL, "destructive", "svc", SHELL_STEP),
        Entry("notification_listener", "تشغيل قارئ الإشعارات", Need.SHELL, "change", "cmd notification", SHELL_STEP),
        Entry("device_info", "معلومات الجهاز", Need.SHELL, "read", "getprop", SHELL_STEP),
        Entry("ram_report", "تحليل استهلاك الرام", Need.SHELL, "read", "dumpsys meminfo", SHELL_STEP),
        Entry("ram_cleanup", "إيقاف تطبيق مستخدم لتحرير الرام", Need.SHELL, "change", "am force-stop", SHELL_STEP),
        Entry("nova_self_test", "فحص نوفا الذاتي", Need.SHELL, "read", "dumpsys meminfo", SHELL_STEP),
        Entry("nova_self_log", "قراءة سجل فحص نوفا", Need.NONE, "read", "", "التقرير محفوظ داخل ملفات نوفا الخاصة."),
        Entry("nova_theme", "تغيير مظهر نوفا", Need.NONE, "change", "", "اختار مظهرًا من سجل المظاهر داخل نوفا."),
        Entry("screen_size", "مقاس الشاشة", Need.SHELL, "read", "wm size", SHELL_STEP),
        Entry("files_list", "ملفات التطبيقات", Need.SHELL, "read", "ls -l /sdcard/Android/data", SHELL_STEP),
        Entry("tap_type_adb", "لمس وكتابة من غير خدمة الوصول", Need.SHELL, "destructive", "input", SHELL_STEP, wired = false),
        Entry("screenshot", "تصوير الشاشة", Need.SHELL, "read", "screencap", SHELL_STEP, wired = false),

        // ---- root: the tier that is waiting ----
        Entry("read_wifi_passwords", "باسوردات الواي فاي", Need.ROOT, "read", "", ROOT_STEP, wired = false),
        Entry("read_app_data", "قراءة بيانات تطبيق تاني", Need.ROOT, "read", "", ROOT_STEP, wired = false),
        Entry("uninstall_system_app", "شيل تطبيق نظام", Need.ROOT, "destructive", "", ROOT_STEP, wired = false),
        Entry("disable_system_app", "تعطيل تطبيق نظام", Need.ROOT, "destructive", "", ROOT_STEP, wired = false),
        Entry("install_system_app", "تثبيت تطبيق كتطبيق نظام", Need.ROOT, "destructive", "", ROOT_STEP, wired = false),
        Entry("edit_system_files", "تعديل ملفات النظام", Need.ROOT, "destructive", "", ROOT_STEP, wired = false),
        Entry("change_device_id", "تغيير معرّف الجهاز", Need.ROOT, "destructive", "", ROOT_STEP, wired = false),
        Entry("block_ads_hosts", "قفل الإعلانات على مستوى الجهاز", Need.ROOT, "change", "", ROOT_STEP, wired = false),
        Entry("backup_app_data", "نسخة احتياطية من بيانات تطبيق", Need.ROOT, "read", "", ROOT_STEP, wired = false),
        Entry("per_app_firewall", "منع نت لتطبيق واحد", Need.ROOT, "change", "", ROOT_STEP, wired = false)
    )

    fun all(): List<Entry> = ENTRIES

    fun byId(id: String): Entry? = ENTRIES.firstOrNull { it.id == id }

    fun needName(need: Need): String = when (need) {
        Need.NONE -> "none"
        Need.ACCESSIBILITY -> "accessibility"
        Need.SHELL -> "shell"
        Need.ROOT -> "root"
    }

    /** Every door that can carry this capability, in the order the app tries them. */
    fun doors(entry: Entry): List<String> = when (entry.need) {
        Need.NONE -> listOf("app")
        Need.ACCESSIBILITY -> listOf("accessibility")
        Need.SHELL -> listOf("wireless_debugging", "shizuku", "root")
        Need.ROOT -> listOf("root")
    }

    /** How this capability stands right now, and therefore which sentence the screen shows. */
    fun state(entry: Entry, d: DeviceState): State = when (entry.need) {
        Need.NONE -> if (entry.wired) State.READY else State.NEEDS_WIRING
        Need.ACCESSIBILITY -> when {
            !entry.wired -> State.NEEDS_WIRING
            d.accessibilityOn -> State.READY
            else -> State.NEEDS_SETUP
        }
        Need.SHELL -> when {
            !entry.wired -> State.NEEDS_WIRING
            d.bridgeConnected || d.shizukuReady || d.rootReady -> State.READY
            // Wireless debugging starts on Android 11. On 10 and below the first pairing needs a
            // computer, and saying "connect it" without saying that is the kind of answer that wastes
            // an evening.
            d.sdkInt < 30 && !d.bridgePaired -> State.NEEDS_COMPUTER
            else -> State.NEEDS_SETUP
        }
        Need.ROOT -> if (d.rootReady) {
            if (entry.wired) State.READY else State.NEEDS_WIRING
        } else {
            State.NEEDS_ROOT
        }
    }

    /** The one sentence the screen shows for a state. */
    fun stateLine(state: State): String = when (state) {
        State.READY -> "شغالة"
        State.NEEDS_SETUP -> "محتاجة خطوة منك"
        State.NEEDS_COMPUTER -> "محتاجة كمبيوتر مرة واحدة (أندرويد ١٠ وأقل)"
        State.NEEDS_ROOT -> "محتاجة روت"
        State.NEEDS_WIRING -> "الأمر مسموح، بس لسه مش موصول بشاشة"
    }

    /** Counts per state, for the one line at the top of the register. */
    fun summary(d: DeviceState): Map<String, Int> {
        val counts = LinkedHashMap<String, Int>()
        for (state in State.values()) counts[state.name.lowercase()] = 0
        for (e in ENTRIES) {
            val key = state(e, d).name.lowercase()
            counts[key] = (counts[key] ?: 0) + 1
        }
        return counts
    }
}
