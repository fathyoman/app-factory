package com.builder.htmlapp.nativeui

/**
 * البوابة اللي كل كتابة بتمر منها.
 *
 * القاعدة اللي بتحكم الملف ده: **الأداة مابتردش بنجاح غير لما الصف يتقرا تاني من القرص
 * ويتطابق مع اللي اتحاول يتكتب.** لو الصف مش موجود، أو القيمة رجعت مختلفة، أو الصف اللي رجع
 * مش هو اللي كنا بنكتبه — النتيجة فشل، حتى لو الكتابة نفسها "نجحت" من غير استثناء.
 *
 * ورسالة النجاح بتتبني من [WriteResult.Verified.record] — يعني من اللي اتقرا، مش من اللي كنا ناويين نكتبه.
 */
class VerifiedWrite(private val store: NovaStore) {

    companion object {
        const val BAD_TABLE = "bad_table"
        const val BAD_COLUMN = "bad_column"
        const val WRITE_FAILED = "write_failed"
        const val READ_FAILED = "read_failed"
        const val READ_BACK_EMPTY = "read_back_empty"
        const val READ_BACK_MISMATCH = "read_back_mismatch"
        const val NOTHING_UPDATED = "nothing_updated"
    }

    fun insert(table: String, values: Map<String, Any?>): WriteResult {
        val bad = check(table, values.keys, values)
        if (bad != null) return bad
        val id = try {
            store.insert(table, values)
        } catch (e: Throwable) {
            return WriteResult.Failed(WRITE_FAILED, "التخزين رفض الكتابة، فما اعتبرتهاش محفوظة.")
        }
        if (id <= 0) return WriteResult.Failed(WRITE_FAILED, "التخزين ما رجعش رقم صف، فما اعتبرتهاش محفوظة.")
        return verify(table, id, values)
    }

    fun update(table: String, id: Long, changes: Map<String, Any?>): WriteResult {
        val bad = check(table, changes.keys, changes)
        if (bad != null) return bad
        val rows = try {
            store.update(table, id, changes)
        } catch (e: Throwable) {
            return WriteResult.Failed(WRITE_FAILED, "التخزين رفض التعديل، فما اعتبرتهوش حصل.")
        }
        if (rows <= 0) return WriteResult.Failed(NOTHING_UPDATED, "مفيش صف اتغيّر، فما اعتبرتهوش حصل.")
        return verify(table, id, changes)
    }

    /** بيتأكد إن الصف موجود والقيم اللي رجعت هي نفسها اللي اتكتبت. */
    private fun verify(table: String, id: Long, expected: Map<String, Any?>): WriteResult {
        val rec = try {
            store.read(table, id)
        } catch (e: Throwable) {
            return WriteResult.Failed(READ_FAILED, "مش قادر أقرا اللي اتكتب، فما اعتبرتهوش محفوظ.")
        }
        if (rec == null) {
            return WriteResult.Failed(READ_BACK_EMPTY, "الكتابة ما اتأكدتش: مفيش صف اتقرا بعد الحفظ.")
        }
        if (rec.id != id) {
            return WriteResult.Failed(READ_BACK_MISMATCH, "الصف اللي رجع مش هو اللي اتكتب، فما اعتبرتهوش محفوظ.")
        }
        for ((column, want) in expected) {
            if (canon(want) != rec.fields[column]) {
                return WriteResult.Failed(
                    READ_BACK_MISMATCH,
                    "اللي اتقرا من القرص مختلف عن اللي اتكتب (" + column + ")، فما اعتبرتهوش محفوظ."
                )
            }
        }
        return WriteResult.Verified(rec)
    }

    /** جدول أو عمود مش معروف = فشل قبل أي لمس للقرص. */
    private fun check(table: String, columns: Set<String>, values: Map<String, Any?>): WriteResult.Failed? {
        val t = NovaStoreSchema.table(table)
            ?: return WriteResult.Failed(BAD_TABLE, "مفيش جدول اسمه " + table + "، فما كتبتش حاجة.")
        for (c in columns) {
            if (!t.columns.contains(c) || c == NovaStoreSchema.ID) {
                return WriteResult.Failed(BAD_COLUMN, "العمود " + c + " مش في " + table + "، فما كتبتش حاجة.")
            }
        }
        if (values.isEmpty()) return WriteResult.Failed(BAD_COLUMN, "مفيش قيم تتكتب، فما كتبتش حاجة.")
        return null
    }
}

/**
 * نص الرد على المستخدم. كل حاجة هنا بتتقرا من [StoreRecord] اللي رجع من القرص —
 * مفيش رسالة نجاح بتتبني من قيمة كنا ناويين نكتبها.
 */
object NovaStoreText {

    /** مثال: "اتحفظت الملاحظة رقم ١٢: النص". الرقم والنص الاتنين من الصف المقروء. */
    fun saved(what: String, rec: StoreRecord, column: String? = null): String {
        val head = "اتحفظت " + what + " رقم " + rec.id
        val v = if (column == null) "" else rec.text(column).trim()
        return if (v.isEmpty()) head else head + ": " + v
    }

    fun failed(r: WriteResult): String = when (r) {
        is WriteResult.Failed -> r.message
        is WriteResult.Verified -> ""
    }
}
