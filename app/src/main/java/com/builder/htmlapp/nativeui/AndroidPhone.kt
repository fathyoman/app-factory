package com.builder.htmlapp.nativeui

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build

/**
 * [NativePhoneSkills.Phone] فوق أندرويد: فتح تطبيق، الفلاشة، والإشعار.
 *
 * مفيش تخمين: لو الاسم مش موجود بنرجّع null (مش «اتفتح»)، ولو الإشعارات مقفولة بنرجّع false.
 */
class AndroidPhone(private val ctx: Context) : NativePhoneSkills.Phone {

    override fun openApp(name: String): String? {
        val app = ctx.applicationContext
        val pm = app.packageManager
        val asked = name.trim()
        if (asked.isEmpty()) return null

        /* ١) اسم حزمة صريح. */
        val direct = try { pm.getLaunchIntentForPackage(asked) } catch (t: Throwable) { null }
        if (direct != null) {
            return launch(app, direct, asked)
        }

        /* ٢) اسم ظاهر: أقرب تطبيق اسمه فيه الكلمة اللي فا قالها. */
        val want = NativeIntent.norm(asked)
        val best = try {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            pm.queryIntentActivities(intent, 0)
                .mapNotNull { ri ->
                    val label = try { ri.loadLabel(pm).toString() } catch (t: Throwable) { "" }
                    if (label.isEmpty()) null else label to ri.activityInfo.packageName
                }
                .filter { NativeIntent.norm(it.first).contains(want) }
                .minByOrNull { it.first.length }
        } catch (t: Throwable) {
            null
        } ?: return null

        val launch = try { pm.getLaunchIntentForPackage(best.second) } catch (t: Throwable) { null }
            ?: return null
        return launch(app, launch, best.first)
    }

    private fun launch(app: Context, intent: Intent, label: String): String? = try {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        app.startActivity(intent)
        label
    } catch (t: Throwable) {
        null
    }

    override fun torchPermissionMissing(): Boolean {
        return try {
            ctx.checkSelfPermission(android.Manifest.permission.CAMERA) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED
        } catch (t: Throwable) {
            true
        }
    }

    override fun torch(on: Boolean): Boolean {
        val app = ctx.applicationContext
        return try {
            val cm = app.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = cm.cameraIdList.firstOrNull { c ->
                try {
                    cm.getCameraCharacteristics(c).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                } catch (t: Throwable) {
                    false
                }
            } ?: return false
            /* setTorchMode بيرمي استثناء لو النظام رفض؛ من غير استثناء يبقى الأمر وصل.
               إحنا مابنقولش «اللمبة نوّرت» — مفيش قراءة بترجّع الحالة الحقيقية هنا. */
            cm.setTorchMode(id, on)
            true
        } catch (t: Throwable) {
            false
        }
    }

    override fun notify(title: String, body: String): Boolean {
        val app = ctx.applicationContext
        return try {
            val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (!nm.areNotificationsEnabled()) return false
            val id = "nova"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm.getNotificationChannel(id) == null) {
                nm.createNotificationChannel(NotificationChannel(id, "نوفا", NotificationManager.IMPORTANCE_DEFAULT))
            }
            val icon = app.applicationInfo.icon.takeIf { it != 0 } ?: android.R.drawable.stat_notify_chat
            val n = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                android.app.Notification.Builder(app, id)
            } else {
                @Suppress("DEPRECATION")
                android.app.Notification.Builder(app)
            }
            /* رقم لكل إشعار: الرقم الثابت كان بيخلي كل إشعار يغطي على اللي قبله. */
            nm.notify(NovaIds.notification(), n.setSmallIcon(icon).setContentTitle(title).setContentText(body).build())
            nm.areNotificationsEnabled()
        } catch (t: Throwable) {
            false
        }
    }
}
