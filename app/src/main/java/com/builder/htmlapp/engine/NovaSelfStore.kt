package com.builder.htmlapp.engine

import android.content.Context
import java.io.File

/**
 * تخزين ذات نوفا: نص واحد، ملف واحد، في مجلد التطبيق الخاص.
 *
 * طبقة رقيقة عن قصد: مفيش منطق، مفيش تصنيف، مفيش قرار. بيقرا نص وبيحفظ نص. لو الملف اتكتب
 * نص-نص أو الحفظ فشل، بيرجع نص فاضي أو `false` — ومش بيرمي استثناء للصفحة.
 *
 * التشفير اختياري ومش إلزامي: لو صاحب الجهاز عنده مفتاح ٣٢ بايت (زي اللي [PersonalMemoryStore]
 * بياخده)، بيتشفّر AES-256-GCM بنفس [MemoryCrypto]. لو مفيش مفتاح، الملف بيتحفظ في مجلد خاص
 * بالتطبيق بس (وضع `MODE_PRIVATE` الافتراضي) — والفرق مكتوب في الملاحظات، مش مخفي.
 *
 * الكتابة على ملف مؤقت وبعدين rename، فمفيش ملف نص-مكتوب لو الجهاز وقع في نص الحفظ.
 */
object NovaSelfStore {

    const val FILE_NAME = "nova_self.json"

    fun file(ctx: Context): File = File(ctx.applicationContext.filesDir, FILE_NAME)

    fun load(ctx: Context): NovaSelf.Snapshot = NovaSelf.parse(readText(file(ctx), key = null))

    fun save(ctx: Context, snap: NovaSelf.Snapshot): Boolean =
        writeText(file(ctx), NovaSelf.toJson(snap), key = null)

    fun wipe(ctx: Context): Boolean = try {
        val f = file(ctx)
        !f.exists() || f.delete()
    } catch (t: Throwable) {
        false
    }

    /** نص الملف كما هو. ملف ناقص أو مش مقروء = نص فاضي. [key] فاضي = من غير تشفير. */
    fun readText(f: File, key: ByteArray? = null): String = try {
        if (!f.isFile) ""
        else {
            val bytes = f.readBytes()
            val plain = if (key != null) MemoryCrypto.decrypt(key, bytes) else bytes
            if (plain == null) "" else String(plain, Charsets.UTF_8)
        }
    } catch (t: Throwable) {
        ""
    }

    /** كتابة ذرّية. بترجع false لو أي خطوة فشلت، ومش بترمي استثناء. */
    fun writeText(f: File, text: String, key: ByteArray? = null): Boolean = try {
        val bytes = if (key != null) MemoryCrypto.encrypt(key, text.toByteArray(Charsets.UTF_8))
        else text.toByteArray(Charsets.UTF_8)
        f.absoluteFile.parentFile?.mkdirs()
        val tmp = File(f.absolutePath + ".tmp")
        tmp.writeBytes(bytes)
        if (f.exists()) f.delete()
        tmp.renameTo(f)
    } catch (t: Throwable) {
        false
    }
}
