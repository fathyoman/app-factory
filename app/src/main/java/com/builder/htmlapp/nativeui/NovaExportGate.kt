package com.builder.htmlapp.nativeui

import android.content.Context

/**
 * بوابة شيل الصفحة.
 *
 * التصدير بيقرا `localStorage` بتاع الصفحة، يعني محتاج الصفحة تكون محمّلة في الـWebView وقت التنفيذ.
 * وبعد ما الشل يبقى الافتراضي، الصفحة مش هتتحمّل لوحدها. فالترتيب لازم يبقى في الكود مش في التوثيق:
 *
 * ١) فا يفتح «الواجهة القديمة» مرة واحدة.
 * ٢) الشل بيشغّل [NovaExport.script] وهو الصفحة محمّلة.
 * ٣) الاستيراد بيحوّل الـ١٨ مفتاح للمخزن الأصلي.
 * ٤) وبعد كده بس تتشال الصفحة.
 *
 * الخطوة اللي بتمنع القفز: شيل الصفحة مسموح بس لو فيه تصدير **متسجل وكامل**.
 */
object NovaExportGate {

    const val KEY_DONE_TS = "page_export_done_ts"
    const val KEY_DONE_FILE = "page_export_file"

    /** تصدير اتسجل: إمتى، اسم الملف، حجمه، وعدد مفاتيح البيانات اللي كان فيه. */
    data class Mark(val ts: Long, val fileName: String, val bytes: Int, val dataKeys: Int)

    /**
     * بيسجّل تصدير **بس لو** الناتج كامل (الـ١٨ مفتاح موجودين ومفيش خطأ من الصفحة).
     * ناتج ناقص بيرجع null — يعني مايتسجلش، يعني شيل الصفحة بيفضل ممنوع.
     */
    fun mark(raw: String?, ts: Long): Mark? {
        val json = NovaExport.unquote(raw) ?: return null
        if (!NovaExport.isComplete(raw)) return null
        return Mark(ts, NovaExport.fileName(ts), json.length, NovaStoreSchema.pageDataKeys.size)
    }

    /** شيل الصفحة مسموح بس بعد تصدير متسجل. صفر = مافيش تصدير. */
    fun pageRemovalAllowed(doneTs: Long): Boolean = doneTs > 0L
}

/** التخزين الفعلي للتصدير المتسجل. نفس ملف تفضيلات مفتاح الواجهة. */
class NovaExportGateStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(NativeUiFlag.PREFS, Context.MODE_PRIVATE)

    /** بيسجّل التصدير ويرجّع true بس لو الناتج كامل واتكتب فعلًا. */
    fun markDone(raw: String?, ts: Long): Boolean {
        val mark = NovaExportGate.mark(raw, ts) ?: return false
        val written = prefs.edit()
            .putLong(NovaExportGate.KEY_DONE_TS, mark.ts)
            .putString(NovaExportGate.KEY_DONE_FILE, mark.fileName)
            .commit()
        if (!written) return false
        /* القراءة التانية بعد الكتابة: نفس قاعدة المخزن — ما نقولش «اتسجل» قبل ما نتأكد. */
        return prefs.getLong(NovaExportGate.KEY_DONE_TS, 0L) == mark.ts
    }

    fun doneAt(): Long = try {
        prefs.getLong(NovaExportGate.KEY_DONE_TS, 0L)
    } catch (_: Throwable) {
        0L
    }

    fun exportedFile(): String = try {
        prefs.getString(NovaExportGate.KEY_DONE_FILE, "") ?: ""
    } catch (_: Throwable) {
        ""
    }

    fun allowedToRemovePage(): Boolean = NovaExportGate.pageRemovalAllowed(doneAt())
}
