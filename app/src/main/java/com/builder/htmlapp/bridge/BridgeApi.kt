package com.builder.htmlapp.bridge

import android.app.Activity
import android.content.Intent
import android.provider.Settings
import android.webkit.JavascriptInterface
import org.json.JSONArray
import org.json.JSONObject

/**
 * What the page can ask the bridge to do. Every call lands on [AdbBridge], which refuses anything
 * outside [BridgePolicy] before it reaches the shell, and writes what it did to the audit log.
 */
class BridgeApi(private val activity: Activity) {

    private val app get() = activity.applicationContext

    @JavascriptInterface
    fun statusJson(): String {
        val out = JSONObject()
        try {
            val connected = AdbBridge.isConnected(app)
            out.put("paired", AdbBridge.isPaired(app))
            out.put("connected", connected)
            out.put("codeReady", PairingCodeWatcher.code.isNotBlank())
            out.put("code", PairingCodeWatcher.code)
            out.put("pairPort", PairingCodeWatcher.port)
            out.put("uid", if (connected) AdbBridge.shell(app, "id").trim() else "")
            out.put("caps", JSONArray(BridgePolicy.CAPABILITIES))
            out.put("limits", JSONArray(BridgePolicy.LIMITS))
        } catch (t: Throwable) {
            try { out.put("error", t.javaClass.simpleName + ": " + (t.message ?: "")) } catch (_: Throwable) {}
        }
        return out.toString()
    }

    /** Opens the wireless-debugging screen, which is where the pairing code appears. */
    @JavascriptInterface
    fun openDevSettings() {
        try {
            activity.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Throwable) {}
    }

    /** Asks for notification access, which is how the pairing code is read without typing. */
    @JavascriptInterface
    fun openNotifAccess() {
        try {
            activity.startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Throwable) {}
    }

    @JavascriptInterface
    fun pairWith(code: String, port: Int): String = AdbBridge.pair(app, port, code)

    /**
     * إقران بضغطة واحدة: بورت من mDNS، وكود من شاشة الإقران نفسها. مفيش كتابة ولا حقل بورت.
     */
    @JavascriptInterface
    fun pairOneTap(): String {
        return try {
            openDevSettings()
            PairingAssistant.start(app) { }
        } catch (t: Throwable) {
            "مش قادر أبدأ: " + t.javaClass.simpleName
        }
    }

    /** اللي بيحصل دلوقتي في الإقران، عشان الصفحة تعرضه من غير ما تسأل تاني. */
    @JavascriptInterface
    fun pairStatusJson(): String {
        val out = JSONObject()
        try {
            out.put("stage", PairingAssistant.stage)
            out.put("running", PairingAssistant.running)
            out.put("port", PairingPortDiscovery.port)
            out.put("paired", AdbBridge.isPaired(app))
            out.put("connected", AdbBridge.isConnected(app))
            out.put("a11y", com.builder.htmlapp.NovaAccessibilityService.instance != null)
        } catch (_: Throwable) {}
        return out.toString()
    }

    /** شاشة صلاحية الوصول، لو كانت مقفولة. */
    @JavascriptInterface
    fun openAccessibilitySettings() {
        try {
            activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Throwable) {}
    }

    /** Uses the code the watcher read from the notification, so nothing is typed. */
    @JavascriptInterface
    fun pairAuto(): String {
        val code = PairingCodeWatcher.code
        val port = PairingCodeWatcher.port
        if (code.isBlank() || port <= 0) return "مفيش كود اتقرا. افتح تصحيح لاسلكي واختار «إقران جهاز بكود»، أو اكتب الكود تحت."
        return AdbBridge.pair(app, port, code)
    }

    @JavascriptInterface
    fun connectNow(): Boolean = AdbBridge.connect(app)

    @JavascriptInterface
    fun forget(): String {
        AdbBridge.forget(app)
        return "اتلغى الربط"
    }

    /** Every app on the phone, so the permission screen can list them. */
    @JavascriptInterface
    fun appsJson(): String {
        val arr = JSONArray()
        try {
            val pm = app.packageManager
            val self = app.packageName
            for (info in pm.getInstalledApplications(0)) {
                if (info.packageName == self) continue
                arr.put(
                    JSONObject()
                        .put("pkg", info.packageName)
                        .put("label", pm.getApplicationLabel(info).toString())
                        .put("system", (info.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0)
                )
            }
        } catch (_: Throwable) {}
        return arr.toString()
    }

    /**
     * One app's permissions: the dangerous ones it declares with their state, plus the special
     * app-ops the bridge can switch (overlay, all files, write settings, notification listener).
     */
    @JavascriptInterface
    fun permsJson(pkg: String): String {
        val out = JSONObject()
        val runtime = JSONArray()
        val ops = JSONArray()
        try {
            val pm = app.packageManager
            val info = pm.getPackageInfo(pkg, android.content.pm.PackageManager.GET_PERMISSIONS)
            val requested = info.requestedPermissions ?: emptyArray()
            for (p in requested) {
                val granted = pm.checkPermission(p, pkg) == android.content.pm.PackageManager.PERMISSION_GRANTED
                val danger = try {
                    (pm.getPermissionInfo(p, 0).protectionLevel and 0xf) ==
                        android.content.pm.PermissionInfo.PROTECTION_DANGEROUS
                } catch (_: Throwable) { false }
                if (!danger && !granted) continue
                runtime.put(JSONObject().put("perm", p).put("label", arabicPerm(p)).put("granted", granted).put("danger", danger))
            }
            for (op in OPS) {
                val state = AdbBridge.shell(app, "appops get $pkg ${op.first}")
                val granted = state.contains("allow", ignoreCase = true) && !state.contains("deny", ignoreCase = true)
                ops.put(JSONObject().put("op", op.first).put("label", op.second).put("granted", granted))
            }
        } catch (t: Throwable) {
            try { out.put("error", t.javaClass.simpleName) } catch (_: Throwable) {}
        }
        out.put("runtime", runtime)
        out.put("ops", ops)
        return out.toString()
    }

    /** Grants every dangerous permission the app declares, then the special ops. */
    @JavascriptInterface
    fun grantAll(pkg: String): String {
        val done = ArrayList<String>()
        val failed = ArrayList<String>()
        try {
            val pm = app.packageManager
            val info = pm.getPackageInfo(pkg, android.content.pm.PackageManager.GET_PERMISSIONS)
            for (p in info.requestedPermissions ?: emptyArray()) {
                val danger = try {
                    (pm.getPermissionInfo(p, 0).protectionLevel and 0xf) ==
                        android.content.pm.PermissionInfo.PROTECTION_DANGEROUS
                } catch (_: Throwable) { false }
                if (!danger) continue
                if (pm.checkPermission(p, pkg) == android.content.pm.PackageManager.PERMISSION_GRANTED) continue
                val out = AdbBridge.shell(app, "pm grant $pkg $p")
                if (out.isBlank() || !out.contains("Exception")) done.add(p) else failed.add(p)
            }
            for (op in OPS) {
                val out = AdbBridge.shell(app, "appops set $pkg ${op.first} allow")
                if (out.isBlank() || !out.contains("Exception")) done.add(op.first) else failed.add(op.first)
            }
        } catch (t: Throwable) {
            return "فشل: " + (t.message ?: t.javaClass.simpleName)
        }
        return if (failed.isEmpty()) "اتمنحت ${done.size} صلاحية" else "اتمنح ${done.size}، وفشل ${failed.size}: " + failed.take(3).joinToString(", ")
    }

    @JavascriptInterface
    fun revoke(pkg: String, perm: String): String {
        val out = if (perm.startsWith("op:")) {
            AdbBridge.shell(app, "appops set $pkg ${perm.removePrefix("op:")} deny")
        } else {
            AdbBridge.shell(app, "pm revoke $pkg $perm")
        }
        return if (out.contains("Exception") || out.contains("Error")) "مقدرتش أشيلها: " + out.take(120) else "اتشالت"
    }

    /** The Labs grid: every tool, what it does in one Arabic line, and how it is undone. */
    @JavascriptInterface
    fun labsJson(): String = LabsTools.json()

    @JavascriptInterface
    fun labsRun(id: String, arg: String): String = LabsTools.run(app, id, arg)

    @JavascriptInterface
    fun labsUndo(id: String, arg: String): String = LabsTools.undo(app, id, arg)

    companion object {
        /** The special permissions shell can switch, with the Arabic the screen shows. */
        val OPS = listOf(
            "SYSTEM_ALERT_WINDOW" to "الظهور فوق التطبيقات",
            "MANAGE_EXTERNAL_STORAGE" to "الوصول لكل الملفات",
            "WRITE_SETTINGS" to "تغيير إعدادات النظام",
            "REQUEST_INSTALL_PACKAGES" to "تثبيت تطبيقات",
            "GET_USAGE_STATS" to "معرفة التطبيقات المستخدمة",
            "READ_NOTIFICATION" to "قراءة الإشعارات",
            "PROJECT_MEDIA" to "تسجيل الشاشة",
            "FINE_LOCATION" to "الموقع الدقيق"
        )

        /** Plain Arabic for the runtime permissions people actually meet. */
        fun arabicPerm(p: String): String = when {
            p.endsWith("CAMERA") -> "الكاميرا"
            p.endsWith("RECORD_AUDIO") -> "الميكروفون"
            p.endsWith("READ_CONTACTS") -> "قراءة جهات الاتصال"
            p.endsWith("WRITE_CONTACTS") -> "تعديل جهات الاتصال"
            p.endsWith("READ_CALENDAR") -> "قراءة التقويم"
            p.endsWith("WRITE_CALENDAR") -> "تعديل التقويم"
            p.endsWith("ACCESS_FINE_LOCATION") -> "الموقع الدقيق"
            p.endsWith("ACCESS_COARSE_LOCATION") -> "الموقع التقريبي"
            p.endsWith("ACCESS_BACKGROUND_LOCATION") -> "الموقع في الخلفية"
            p.endsWith("READ_SMS") -> "قراءة الرسائل"
            p.endsWith("SEND_SMS") -> "إرسال رسائل"
            p.endsWith("READ_CALL_LOG") -> "قراءة سجل المكالمات"
            p.endsWith("CALL_PHONE") -> "إجراء مكالمات"
            p.endsWith("READ_MEDIA_IMAGES") || p.endsWith("READ_EXTERNAL_STORAGE") -> "قراءة الصور والملفات"
            p.endsWith("READ_MEDIA_VIDEO") -> "قراءة الفيديو"
            p.endsWith("READ_MEDIA_AUDIO") -> "قراءة الصوتيات"
            p.endsWith("WRITE_EXTERNAL_STORAGE") -> "الكتابة على التخزين"
            p.endsWith("POST_NOTIFICATIONS") -> "إرسال إشعارات"
            p.endsWith("BODY_SENSORS") -> "حساسات الجسم"
            p.endsWith("ACTIVITY_RECOGNITION") -> "تتبع النشاط"
            p.endsWith("BLUETOOTH_CONNECT") -> "الاتصال بالبلوتوث"
            else -> p.substringAfterLast('.')
        }
    }
}
