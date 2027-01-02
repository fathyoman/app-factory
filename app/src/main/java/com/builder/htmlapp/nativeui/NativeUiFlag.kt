package com.builder.htmlapp.nativeui

import android.content.Context

/**
 * مفتاح الواجهة الأصلية.
 *
 * **مفتوح افتراضيًا** من ٢ يناير: الشل بقى هو الواجهة اللي بتفتح من أيقونة نوفا، لأن الشاشات
 * اللي كان ناقصة بقت كلها كوتلن (المكتبة، المخ، الذاكرة، المهارات). الصفحة لسه موجودة وبتفتح
 * من زرار «الواجهة القديمة» جوه الشل، ومن السويتش ده لو حد قفله — فمفيش حاجة اتشالت.
 */
object NativeUiFlag {
    const val PREFS = "nova_native_ui"
    const val KEY_CHAT = "chat"
    const val KEY_SPEAK = "speak"
    const val KEY_TOOL_LOOP = "tool_loop"
    const val KEY_STORE = "store"

    @JvmStatic
    fun chatEnabled(ctx: Context): Boolean = try {
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_CHAT, true)
    } catch (_: Throwable) {
        /* لو التخزين نفسه بايظ، الشل هو الأمان: هو مش محتاج التخزين ده عشان يقوم. */
        true
    }

    /** النطق شغال افتراضيًا: الصوت هو اللي فا طلبه من الأول، والمفتاح ده لللي مش عايزه. */
    @JvmStatic
    fun speakEnabled(ctx: Context): Boolean = try {
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_SPEAK, true)
    } catch (_: Throwable) {
        true
    }

    /**
     * أدوات يختارها الموديل بنفسه (QwenToolLoop).
     *
     * بقت **مفتوحة افتراضيًا** (١ يناير، من شاشة فا): على ١٤٧٠ كان الموديل شايف ١١ أداة بس،
     * والباقي مقفول تحت مفتاح. المفتاح فضل موجود عشان أي حد يقفلها، بس الافتراضي بقى شغال —
     * «افتح واتساب» و«ظبط منبه» لازم يوصلوا لأداة.
     */
    @JvmStatic
    fun toolLoopEnabled(ctx: Context): Boolean = try {
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_TOOL_LOOP, true)
    } catch (_: Throwable) {
        true
    }

    /**
     * كل الأدوات (مخزن، ملفات، إعدادات، جهاز، شاشة، مهام، تليفون، نظام، نطق، تذكير، ذاكرة، موسيقى،
     * كاميرا، ملخص، مكان، ربط، تحكم، نسخ). بقت **مفتوحة افتراضيًا** (١ يناير): المفتاح المقفول
     * كان بيمنع ٧٩ أداة من إنها توصل للموديل أصلًا. المفتاح فضل عشان الإقفال الطارئ.
     */
    @JvmStatic
    fun storeEnabled(ctx: Context): Boolean = try {
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_STORE, true)
    } catch (_: Throwable) {
        true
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
