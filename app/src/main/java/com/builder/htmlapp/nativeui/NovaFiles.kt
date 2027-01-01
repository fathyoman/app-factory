package com.builder.htmlapp.nativeui

/**
 * حفظ ملف على الموبايل — **مسار مختلف عن المخزن بقصد**.
 *
 * القواعد:
 * - مكان واحد: مجلد التنزيلات، ومفيش مسار من كلام الموديل. الاسم بيتنضّف هنا قبل أي كتابة.
 * - بعد الكتابة الملف بيتقرا تاني من نفس المكان اللي اتكتب فيه، ويقارن الحجم والبصمة.
 *   لو مش متطابق، النتيجة فشل — نفس قاعدة المخزن بالظبط.
 */
object NovaFiles {

    /** أقصى طول لاسم الملف (بدون الامتداد). */
    const val MAX_NAME = 60

    /** امتدادات مسموحة. أي امتداد تاني بيتحول txt — مش بنكتب ملفات تنفيذية بطلب موديل. */
    val allowedExt: Set<String> = setOf("txt", "md", "csv", "json", "html", "xml", "log")

    /** الاسم اللي بيتنضّف: مفيش مسار، مفيش رموز تحكم، مفيش نقط في الأول، ومفيش اسم فاضي. */
    fun safeName(raw: String?): String {
        var s = (raw ?: "").trim()
        /* المسار بيتشال بالكامل: أي / أو \ معناه المستخدم بيحاول يحدد مكان. */
        s = s.replace(Regex("[/\\\\]"), "_")
        /* رموز تحكم ورموز مش مسموحة في أسماء الملفات. */
        s = s.replace(Regex("[\\u0000-\\u001F<>:\"|?*]"), "_")
        s = s.replace(Regex("\\.{2,}"), ".")
        s = s.trimStart('.', ' ')
        if (s.isEmpty()) s = "nova-file"
        val dot = s.lastIndexOf('.')
        var base = if (dot > 0) s.substring(0, dot) else s
        var ext = if (dot > 0) s.substring(dot + 1).lowercase() else "txt"
        /* امتداد مش مسموح: بيتشال خالص وبيبقى txt — مش بنكتب setup.exe.txt. */
        if (!allowedExt.contains(ext)) ext = "txt"
        if (base.length > MAX_NAME) base = base.substring(0, MAX_NAME)
        base = base.trim().ifEmpty { "nova-file" }
        return base + "." + ext
    }

    fun mimeFor(name: String): String = when (name.substringAfterLast('.', "txt").lowercase()) {
        "md" -> "text/markdown"
        "csv" -> "text/csv"
        "json" -> "application/json"
        "html" -> "text/html"
        "xml" -> "text/xml"
        else -> "text/plain"
    }

    /** الملف اللي اتكتب فعلًا، زي ما رجع من النظام. */
    data class Written(val name: String, val location: String, val bytes: Int)

    /** قراءة ملف موجود في التنزيلات (مش شرط يكون اتكتب في نفس الجلسة). */
    interface Reader {
        fun readExisting(name: String): ByteArray?
    }

    /** اللي بيكتب فعليًا (MediaStore في أندرويد، أو محاكاة في التست). */
    interface Sink {
        fun write(name: String, mime: String, bytes: ByteArray): Written?

        /** قراءة الملف اللي اتكتب، من نفس المكان. null = مش موجود. */
        fun readBack(name: String): ByteArray?
    }

    sealed class Result {
        data class Ok(val written: Written) : Result()
        data class Failed(val message: String) : Result()
    }

    /**
     * بيكتب ويتأكد: الاسم بيتنضّف، الملف بيتكتب، وبيتقرا تاني — ولازم الحجم والمحتوى يتطابقوا.
     */
    fun save(sink: Sink, rawName: String?, text: String): Result {
        val name = safeName(rawName)
        val bytes = text.toByteArray(Charsets.UTF_8)
        if (text.isBlank()) return Result.Failed("مفيش محتوى أكتبه، فما عملتش ملف.")
        val written = try {
            sink.write(name, mimeFor(name), bytes)
        } catch (e: Throwable) {
            null
        } ?: return Result.Failed("النظام رفض الكتابة، فما اعتبرتش الملف اتحفظ.")
        if (written.name != name) {
            return Result.Failed("النظام حفظ الملف باسم تاني (" + written.name + ")، فما اعتبرتوش هو.")
        }
        val back = try {
            sink.readBack(written.name)
        } catch (e: Throwable) {
            null
        } ?: return Result.Failed("الملف ما اتقراش بعد الحفظ، فما اعتبرتوش اتحفظ.")
        if (!back.contentEquals(bytes)) {
            return Result.Failed("اللي اتقرا من الملف مش زي اللي اتكتب، فما اعتبرتوش اتحفظ.")
        }
        return Result.Ok(written)
    }
}
