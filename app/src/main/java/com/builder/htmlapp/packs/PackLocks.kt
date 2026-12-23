package com.builder.htmlapp.packs

import java.util.concurrent.ConcurrentHashMap

/**
 * قفل تثبيت واحد لكل حزمة، وقفل عام للتثبيت نفسه.
 *
 * ليه: التنزيل عنده قفل على الملف ([com.builder.htmlapp.engine.DownloadLock])، بس التثبيت أوسع من
 * التنزيل — بيحط الملف مكانه، بيكتب الختم، وبيمسح نسخة قديمة. دوسة تانية في النص بتلاقي ملف
 * نصف-مثبت وبتكمّل عليه، والنتيجة حزمة مختلطة. القفل هنا بيرفض التانية فورًا برد مفهوم بدل ما
 * يستنى (نفس قاعدة التنزيل: دوسة لازم ترد دلوقتي، مش تقف في طابور).
 *
 * **حدود القفل:** ده قفل **داخل العملية** بس (خريطة في الذاكرة). مابيمنعش عملية تانية (أو نسخة
 * تانية من التطبيق) من إنها تكتب في نفس المجلد. لو الحزم بقت مشتركة بين عمليات، لازم قفل ملفات
 * (FileLock) على مجلد التجهيز أو على مسار الحزمة — وده مش موجود هنا.
 */
object PackLocks {

    /** تثبيت واحد في التطبيق كله: حزمتين في نفس الوقت = مساحة ومصادر على الفاضي. */
    private const val INSTALL_SLOT = "__install__"

    private val held = ConcurrentHashMap<String, Boolean>()

    class Held internal constructor(private val keys: List<String>) : AutoCloseable {
        private var closed = false
        override fun close() {
            if (closed) return
            closed = true
            for (k in keys) held.remove(k)
        }
    }

    /**
     * القفلين مع بعض، أو ولا واحد. لو التثبيت العام مشغول أو الحزمة نفسها مشغولة، بترجع null
     * ومفيش قفل بيتساب معلّق (اللي اتاخد بيترجع قبل ما نرجع).
     */
    fun acquire(id: String): Held? {
        if (id == INSTALL_SLOT) return null
        if (held.putIfAbsent(INSTALL_SLOT, true) != null) return null
        if (held.putIfAbsent(id, true) != null) {
            held.remove(INSTALL_SLOT)
            return null
        }
        return Held(listOf(INSTALL_SLOT, id))
    }

    /** اللي مشغول دلوقتي، للعرض والتشخيص. القفل العام بيظهر باسم [INSTALL_SLOT]. */
    fun busy(): List<String> = held.keys.sorted()

    fun isBusy(id: String): Boolean = held.containsKey(id)
}
