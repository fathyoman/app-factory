package com.builder.htmlapp.nativeui

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import com.builder.htmlapp.NotificationReceiver

/**
 * [NativePlaceSkills.Places] فوق LocationManager.addProximityAlert.
 *
 * التنبيه بيصحّي [NotificationReceiver] الموجود (مفيش receiver جديد، ولا تعديل مانيفست).
 * النظام بيقبل التنبيه أو بيرفض — والقبول هو الدليل الوحيد المتاح هنا؛ مفيش API بيرجّع
 * «التنبيه ده شغال» قبل ما المكان يوصل، ومابنقولش إنه شغال.
 */
class AndroidPlaces(private val ctx: Context) : NativePlaceSkills.Places {

    override fun permitted(): Boolean = try {
        ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    } catch (t: Throwable) {
        false
    }

    override fun backgroundPermitted(): Boolean {
        return try {
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                ctx.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) ==
                    PackageManager.PERMISSION_GRANTED
            } else {
                permitted()
            }
        } catch (t: Throwable) {
            false
        }
    }

    override fun arm(label: String, lat: Double, lon: Double, radius: Float): Boolean {
        if (!permitted()) return false
        return try {
            val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
            val i = Intent(ctx, NotificationReceiver::class.java)
            i.putExtra("title", "وصلت " + label)
            i.putExtra("body", "إنت في نطاق " + radius.toInt() + " متر من «" + label + "».")
            /* رقم مشتق من المكان: تنبيهين لمكانين مختلفين مابيلغوش بعض. */
            val noteId = NovaIds.place(label, lat, lon)
            i.putExtra("id", noteId)
            var flags = PendingIntent.FLAG_UPDATE_CURRENT
            flags = flags or PendingIntent.FLAG_IMMUTABLE
            val pi = PendingIntent.getBroadcast(ctx, noteId, i, flags)
            lm.addProximityAlert(lat, lon, radius, -1L, pi)
            true
        } catch (t: Throwable) {
            false
        }
    }
}
