package com.builder.htmlapp.nativeui

import android.content.Context

/**
 * مفتاح الواجهة الأصلية.
 *
 * مقفول افتراضيًا بقصد: طول ما هو مقفول، التطبيق بيفتح الصفحة زي ما هي حرفيًا، ومفيش أي مسار
 * جديد بيتنفّذ. اللي بيغيّره بيغيّره بنداء صريح، مش بتخمين.
 */
object NativeUiFlag {
    const val PREFS = "nova_native_ui"
    const val KEY_CHAT = "chat"
    const val KEY_SPEAK = "speak"
    const val KEY_TOOL_LOOP = "tool_loop"
    const val KEY_STORE = "store"

    @JvmStatic
    fun chatEnabled(ctx: Context): Boolean = try {
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_CHAT, false)
    } catch (_: Throwable) {
        false
    }

    /** النطق شغال افتراضيًا: الصوت هو اللي فا طلبه من الأول، والمفتاح ده لللي مش عايزه. */
    @JvmStatic
    fun speakEnabled(ctx: Context): Boolean = try {
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_SPEAK, true)
    } catch (_: Throwable) {
        true
    }

    /**
     * أدوات يختارها الموديل بنفسه (QwenToolLoop). مقفولة افتراضيًا: ما اتجرّبتش على موديل حقيقي،
     * ومش عايزين نسخة توصل لفتحي وفيها سلوك مش متقاس. مفتاح مستقل عن مفتاح الشات الأصلي.
     */
    @JvmStatic
    fun toolLoopEnabled(ctx: Context): Boolean = try {
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_TOOL_LOOP, false)
    } catch (_: Throwable) {
        false
    }

    /**
     * أدوات المخزن (ملاحظات، مهام، روتين). مقفولة افتراضيًا: طول ما هي مقفولة مفيش أداة بتتسجل،
     * يعني مفيش مسار كتابة جديد شغال في نسخة فا.
     */
    @JvmStatic
    fun storeEnabled(ctx: Context): Boolean = try {
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_STORE, false)
    } catch (_: Throwable) {
        false
    }

    @JvmStatic
    fun setStoreEnabled(ctx: Context, on: Boolean): Boolean = try {
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_STORE, on).commit()
    } catch (_: Throwable) {
        false
    }

    @JvmStatic
    fun setToolLoopEnabled(ctx: Context, on: Boolean): Boolean = try {
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_TOOL_LOOP, on).commit()
    } catch (_: Throwable) {
        false
    }

    @JvmStatic
    fun setSpeakEnabled(ctx: Context, on: Boolean): Boolean = try {
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_SPEAK, on).commit()
    } catch (_: Throwable) {
        false
    }

    @JvmStatic
    fun setChatEnabled(ctx: Context, on: Boolean): Boolean = try {
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_CHAT, on).commit()
    } catch (_: Throwable) {
        false
    }
}
