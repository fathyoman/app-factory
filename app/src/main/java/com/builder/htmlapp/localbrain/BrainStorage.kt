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
    /**
     * The directory holding [modelFile]; its own parent when the path has one.
     *
     * بيمشي لفوق لحد أول مجلد موجود: مجلد موديل جديد (كتالوج) مابيكونش موجود قبل التنزيل،
     * و`usableSpace` على مسار مش موجود بترجع صفر — يعني رفض «مساحة مش كفاية» على تليفون فاضي.
     */
    fun dirFor(modelFile: File): File {
        var d = modelFile.absoluteFile.parentFile ?: modelFile.absoluteFile
        var guard = 0
        while (!d.exists() && d.parentFile != null && guard++ < 8) {
            d = d.parentFile!!
        }
        return d
    }

    /** Free bytes where [modelFile] will live. -1 when it cannot be read. */
    fun freeBytesFor(modelFile: File): Long = AndroidProbes.freeBytes(dirFor(modelFile))
}
