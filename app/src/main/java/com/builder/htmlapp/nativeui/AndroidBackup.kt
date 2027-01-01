package com.builder.htmlapp.nativeui

import android.content.Context

/**
 * مسار النسخ الاحتياطي الوحيد: تصدير ← ملف في التنزيلات، واستيراد ← أحدث ملف من نفس النوع.
 *
 * الزر في الإعدادات والأدوات في الشات بينادوا الكلاس ده، عشان الصيغة ما تتفرّقش بين مسارين.
 */
class AndroidBackup(private val ctx: Context) : NativeBackupSkills.Backups {

    override fun export(): Pair<Boolean, String> {
        val store = try { SqliteNovaStore(ctx) } catch (t: Throwable) {
            return false to ("مقدرتش أفتح المخزن: " + (t.message ?: t.javaClass.simpleName))
        }
        return try {
            val ts = System.currentTimeMillis()
            val text = NovaBackup.exportText(store, ts)
            val name = NovaBackup.exportName(ts)
            when (val written = NovaFiles.save(AndroidDownloads(ctx), name, text)) {
                is NovaFiles.Result.Ok -> {
                    val complete = NovaExportNative.complete(text)
                    (complete) to NovaBackup.exported(written.written.name, written.written.bytes, complete)
                }
                is NovaFiles.Result.Failed -> false to ("التصدير فشل: " + written.message)
            }
        } finally {
            try { store.close() } catch (t: Throwable) { }
        }
    }

    override fun latestName(): String? = try {
        AndroidDownloads(ctx).latest("nova-export-")?.first
    } catch (t: Throwable) {
        null
    }

    override fun restore(): Pair<Boolean, String> {
        val found = AndroidDownloads(ctx).latest("nova-export-")
            ?: return false to "مفيش ملف nova-export-*.json في التنزيلات. صدّر الأول أو انقل الملف هناك."
        val (name, bytes) = found
        val raw = String(bytes, Charsets.UTF_8)

        /* نسخة أمان قبل أي كتابة. فشلت = مفيش استيراد خالص. */
        val safety = try { export() } catch (t: Throwable) { false to "النسخة الاحتياطية وقعت" }
        if (!safety.first) {
            return false to ("ماستوردتش حاجة: النسخة الاحتياطية اللي المفروض تتاخد قبل الكتابة فشلت (" +
                safety.second + ").")
        }
        val store = try { SqliteNovaStore(ctx) } catch (t: Throwable) {
            return false to ("مقدرتش أفتح المخزن: " + (t.message ?: t.javaClass.simpleName))
        }
        return try {
            val report = NovaImport.run(raw, VerifiedWrite(store), store)
            report.ok to ("نسخة احتياطية قبل الاستيراد: " + safety.second + "\nمن الملف " + name +
                " (" + bytes.size + " بايت):\n" + NovaBackup.importReport(report))
        } finally {
            try { store.close() } catch (t: Throwable) { }
        }
    }
}
