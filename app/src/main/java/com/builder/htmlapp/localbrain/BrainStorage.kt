package com.builder.htmlapp.localbrain

import java.io.File

/**
 * The one place that answers "which directory do we measure free space on".
 *
 * The model files live under `getExternalFilesDir(null)/models`, not under `filesDir`. Two managers
 * asked for the space of `filesDir` while the file they were about to load sat on external storage,
 * so a full phone could report room and an empty one could be refused. The directory is derived from
 * the model file itself, so the two can no longer disagree.
 */
object BrainStorage {
    /** The directory holding [modelFile]; its own parent when the path has one. */
    fun dirFor(modelFile: File): File =
        modelFile.absoluteFile.parentFile ?: modelFile.absoluteFile

    /**
     * Free bytes where [modelFile] will live. -1 when it cannot be read.
     *
     * مجلد موديل كتالوج جديد مابيكونش موجود قبل التنزيل، و`usableSpace` على مسار مش موجود بترجع
     * صفر — يعني «مساحة مش كفاية» على تليفون فاضي. فبنتأكد إن المجلد موجود قبل القياس (ده مكان
     * الملف نفسه، فالتنزيل كان هيعمله على أي حال)، ولو ماقدرناش، بنقيس على أقرب مجلد موجود.
     */
    fun freeBytesFor(modelFile: File): Long {
        var d = dirFor(modelFile)
        if (!d.exists()) {
            try { d.mkdirs() } catch (_: Throwable) {}
        }
        var guard = 0
        while (!d.exists() && d.parentFile != null && guard++ < 8) {
            d = d.parentFile!!
        }
        return AndroidProbes.freeBytes(d)
    }
}
