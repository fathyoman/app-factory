package com.builder.htmlapp.nativeui

import android.content.Context

/**
 * مفتاح الوحش: شغال ولا لأ. بيتحفظ في SharedPreferences، فالاختيار بيفضل بعد ما التطبيق يقفل.
 * الافتراضي شغال.
 */
class AvatarPreference(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = try { prefs.getBoolean(KEY, true) } catch (_: Throwable) { true }
        set(value) {
            try { prefs.edit().putBoolean(KEY, value).apply() } catch (_: Throwable) { }
        }

    private companion object {
        const val FILE = "nova_avatar"
        const val KEY = "avatar_enabled"
    }
}
