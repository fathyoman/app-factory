package com.builder.htmlapp.nativeui

/**
 * النسخ الاحتياطي: التصدير والاستيراد بجملة واحدة كل واحد، من غير واجهة.
 *
 * الشغل الحقيقي في [NovaExportNative] (بيطلّع) و[NovaImport] (بيقرا). الملف ده بيحوّل النتيجة
 * لكلام فا يقراه — أرقام فعلية، ومفيش «تم» من غيرها.
 */
object NovaBackup {

    /** ملف التصدير في التنزيلات: نفس الاسم اللي الصفحة كانت بتستخدمه. */
    fun exportName(ts: Long): String = NovaExportNative.fileName(ts)

    /** نص التصدير الكامل. */
    fun exportText(store: NovaStore, ts: Long): String = NovaExportNative.build(store, ts)

    /** كلام التصدير بعد ما الملف اتكتب واتقرا تاني. */
    fun exported(name: String, bytes: Int, complete: Boolean): String =
        if (!complete) "كتبت الملف $name ($bytes بايت)، بس التصدير طلع ناقص — مش هعتبره نسخة احتياطية صالحة."
        else "اتحفظت نسخة احتياطية: $name ($bytes بايت) في مجلد التنزيلات/Nova، واتقرت تاني. " +
            "الملف ده هو نفسه اللي الاستيراد بيقراه."

    /** تقرير الاستيراد بالعربي من أرقام [NovaImport]. */
    fun importReport(r: NovaImport.Report): String {
        val sb = StringBuilder()
        sb.append(if (r.ok) "الاستيراد خلص." else "الاستيراد خلص وفي حاجات فشلت.")
        sb.append("\nدخل: ").append(r.totalInserted)
        sb.append(" · اتخطى (موجود قبل كده): ").append(r.totalSkipped)
        if (r.failed.isNotEmpty()) {
            sb.append("\nفشل ").append(r.failed.size).append(":\n")
            for (f in r.failed.take(6)) sb.append("- ").append(f).append("\n")
        }
        if (r.skippedKeys.isNotEmpty()) {
            sb.append("\nمفاتيح مش عندنا في التطبيق وماتستوردتش: ").append(r.skippedKeys.joinToString(", "))
        }
        return sb.toString().trim()
    }

    /** استيراد نص جاهز ورد بالعربي. */
    fun importText(raw: String?, write: VerifiedWrite, store: NovaStore): String =
        importReport(NovaImport.run(raw, write, store))
}
