package com.builder.htmlapp.localbrain

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** SQLite-backed [MemoryStore]. Own database file; does not touch any existing storage. */
class SqliteMemoryStore(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "nova_local_brain.db", null, 8), MemoryStore {

    /** هل FTS5 موجود على الجهاز ده؟ لو لأ، البحث بيرجع لـLIKE والتشخيص بيقول كده. */
    @Volatile var ftsReady: Boolean = false
        private set

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE messages (id INTEGER PRIMARY KEY AUTOINCREMENT, conv TEXT NOT NULL, hash TEXT NOT NULL, " +
                "role TEXT NOT NULL, content TEXT NOT NULL, ts INTEGER NOT NULL, UNIQUE(conv, hash))"
        )
        db.execSQL("CREATE INDEX idx_messages_conv ON messages(conv, id)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS days (day TEXT PRIMARY KEY, summary TEXT NOT NULL, updated INTEGER NOT NULL)"
        )
        /* سجل الاسترجاع: كل استعلام وبيرجع إيه. من غيره أي رد غلط مش قابل للتشخيص. */
        db.execSQL(RECALL_LOG_SQL)
        /* الحقائق اللي لسه صح: مفيش حذف، اللي بتتغيّر بتتعلّم superseded. */
        db.execSQL(FACTS_SQL)
        db.execSQL(FACTS_INDEX_SQL)
        db.execSQL(LINKS_SQL)
        /* فكتورات الذاكرة: صف لكل نص مفهرس. مفيش حذف ومفيش سقف — الجدول بيكبر بقرار فتحي. */
        db.execSQL(VEC_SQL)
        /* بحث نصي على الرسايل. لو الـSQLite على الجهاز مش فيه FTS5، الجدول مابيتعملش والبحث
           بيرجع لـLIKE — والفحص بيتقال في التشخيص بدل ما الميزة تبان شغالة وهي مش شغالة. */
        try {
            db.execSQL(
                "CREATE VIRTUAL TABLE IF NOT EXISTS messages_fts USING fts5(content, conv UNINDEXED, role UNINDEXED, ts UNINDEXED, tokenize='unicode61 remove_diacritics 2')"
            )
            ftsReady = true
        } catch (t: Throwable) {
            ftsReady = false
        }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        /* 1 -> 2: يوميات. الجدول بيتضاف من غير أي لمس لجدول الرسايل. */
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS days (day TEXT PRIMARY KEY, summary TEXT NOT NULL, updated INTEGER NOT NULL)"
        )
        /* 2 -> 3: فهرس البحث، وبتبنيته من الرسايل اللي موجودة قبل كده. */
        try {
            db.execSQL(
                "CREATE VIRTUAL TABLE IF NOT EXISTS messages_fts USING fts5(content, conv UNINDEXED, role UNINDEXED, ts UNINDEXED, tokenize='unicode61 remove_diacritics 2')"
            )
            ftsReady = true
            /* التعبئة مرة واحدة بس، لما الجدول بيتعمل: من غير الشرط ده كانت بتتكرر مع كل ترقية
               (٣ → ٦ → ٩ صفوف لنفس الرسالة). */
            if (oldVersion < 3) {
                db.execSQL(
                    "INSERT INTO messages_fts(content, conv, role, ts) SELECT content, conv, role, ts FROM messages"
                )
            }
        } catch (t: Throwable) {
            ftsReady = false
        }
        /* 3 -> 4: سجل الاسترجاع. جدول جديد لوحده، مابيلمسش الرسايل ولا اليوميات. */
        db.execSQL(RECALL_LOG_SQL)
        /* 4 -> 5: الحقائق. جدول جديد لوحده برضه. */
        db.execSQL(FACTS_SQL)
        db.execSQL(FACTS_INDEX_SQL)
        /* 5 -> 6: سجل الاسترجاع بقى من غير نص السؤال. الجدول القديم كان بيخزّن السؤال الخام،
           فبيتمسح مرة واحدة ويتبني بالشكل اللي مابيحتفظش بالنص. */
        if (oldVersion < 6) {
            db.execSQL("DROP TABLE IF EXISTS recall_log")
        }
        db.execSQL(RECALL_LOG_SQL)
        /* 6 -> 7: الوصلات بين الحقائق. جدول جديد لوحده. */
        db.execSQL(LINKS_SQL)
        /* 7 -> 8: فكتورات الذاكرة الدلالية. جدول جديد لوحده، ومابيلمسش أي صف موجود. */
        db.execSQL(VEC_SQL)
    }

    /** سجل الاسترجاع: استعلام، ونتايجه بدرجاتها، وليه، وهل الرد استخدمه. */
    fun logRecall(query: String, hits: List<StoredMessage>, scores: DoubleArray?, why: String, used: Boolean): Long {
        val v = ContentValues()
        v.put("ts", System.currentTimeMillis())
        /* بصمة السؤال، مش السؤال. النص الخام مابيدخلش الجدول (قاعدة فتحي ١٢ ديسمبر). */
        v.put("qh", RecallLog.hash(query))
        v.put("n", hits.size)
        v.put("row", RecallLog.row(query, hits, scores, why))
        v.put("used", if (used) 1 else 0)
        return try { writableDatabase.insert("recall_log", null, v) } catch (t: Throwable) { -1L }
    }

    /**
     * كتابة حقيقة: القديمة اللي بنفس النوع والمفتاح وقيمتها مختلفة بتتعلّم superseded، والجديدة
     * بتتكتب شغالة. بيرجّع عدد اللي اتعلّم superseded، أو -1 لو الكتابة فشلت.
     */
    fun putFact(f: Facts.Fact): Int {
        val db = writableDatabase
        return try {
            db.beginTransaction()
            var n = 0
            db.rawQuery(
                "SELECT id, value FROM facts WHERE status=? AND kind=? AND key=?",
                arrayOf(Facts.ACTIVE, f.kind, f.key)
            ).use { c ->
                val supersede = ArrayList<String>()
                while (c.moveToNext()) { if (c.getString(1) != f.value) { supersede.add(c.getString(0)) } }
                for (id in supersede) {
                    val v = ContentValues()
                    v.put("status", Facts.SUPERSEDED)
                    v.put("superseded_by", f.id)
                    db.update("facts", v, "id=?", arrayOf(id))
                    n++
                }
            }
            val v = ContentValues()
            v.put("id", f.id); v.put("kind", f.kind); v.put("key", f.key); v.put("value", SecretScrubber.scrub(f.value))
            v.put("status", Facts.ACTIVE); v.putNull("superseded_by"); v.put("importance", f.importance)
            v.put("first_seen", f.firstSeen); v.put("last_seen", f.lastSeen)
            /* نفس الحقيقة بالحرف: مفيش صف تاني، بس آخر ظهور بيتحدّث. */
            val id = db.insertWithOnConflict("facts", null, v, SQLiteDatabase.CONFLICT_IGNORE)
            if (id == -1L) {
                db.execSQL("UPDATE facts SET last_seen=? WHERE id=?", arrayOf<Any>(f.lastSeen, f.id))
            }
            /* الوصلات بتتحسب من الحقائق الموجودة، مش بتتولّد: نفس الكيان، نفس الجلسة، اللي بعده،
               نفس اليوم. الحساب محدود بآخر ٢٠٠ حقيقة عشان الكتابة تفضل سريعة. */
            try {
                for (l in Links.forNew(f, activeFacts(200), ::dayKey)) {
                    val lv = ContentValues()
                    lv.put("from_id", l.from); lv.put("to_id", l.to); lv.put("type", l.type)
                    lv.put("weight", l.weight); lv.put("evidence", l.evidence)
                    db.insertWithOnConflict("links", null, lv, SQLiteDatabase.CONFLICT_IGNORE)
                }
            } catch (t: Throwable) { }
            db.setTransactionSuccessful()
            n
        } catch (t: Throwable) {
            -1
        } finally {
            try { db.endTransaction() } catch (t: Throwable) { }
        }
    }

    /** يوم بتوقيت القاهرة، زي ما الشاشة والتشخيص بيحسبوا اليوم. */
    fun dayKey(ts: Long): String {
        val f = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        f.timeZone = java.util.TimeZone.getTimeZone("Africa/Cairo")
        return f.format(java.util.Date(ts))
    }

    /** كام وصلة محسوبة؟ التشخيص بيقوله بدل ما الجدول يبقى موجود ومحدش عارف. */
    fun linkCount(): Int = try {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM links", null).use { c -> if (c.moveToFirst()) c.getInt(0) else -1 }
    } catch (t: Throwable) { -1 }

    /** الحقائق الشغالة، الأحدث الأول. اللي اتعلّم superseded مابيرجعش هنا. */
    fun activeFacts(limit: Int): List<Facts.Fact> {
        val out = ArrayList<Facts.Fact>()
        val n = if (limit in 1..200) limit else 20
        try {
            readableDatabase.rawQuery(
                "SELECT id, kind, key, value, importance, first_seen, last_seen FROM facts WHERE status=? ORDER BY last_seen DESC LIMIT ?",
                arrayOf(Facts.ACTIVE, n.toString())
            ).use { c ->
                while (c.moveToNext()) {
                    out.add(Facts.Fact(c.getString(0), c.getString(1), c.getString(2), c.getString(3),
                        Facts.ACTIVE, null, c.getInt(4), c.getLong(5), c.getLong(6)))
                }
            }
        } catch (t: Throwable) { }
        return out
    }

    /** كام استعلام اتسجل؟ التشخيص بيقول الرقم ده بدل ما السجل يبقى موجود ومحدش عارف. */
    fun recallCount(): Int = try {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM recall_log", null).use { c -> if (c.moveToFirst()) c.getInt(0) else -1 }
    } catch (t: Throwable) { -1 }

    override fun insert(convId: String, msgId: String?, hash: String, role: String, content: String, ts: Long): Boolean {
        /* التنضيف على حدود المخزن نفسه، مش في طبقة فوقه: الصفحة بتكتب هنا على طول (NovaRecall.add)،
           ولو التنضيف فضل في LocalMemory بس، الرسايل اللي بتيجي من الصفحة بتتخزن خام. */
        val clean = SecretScrubber.scrub(content)
        val v = ContentValues()
        v.put("conv", convId); v.put("hash", hash); v.put("role", role); v.put("content", clean); v.put("ts", ts)
        val id = writableDatabase.insertWithOnConflict("messages", null, v, SQLiteDatabase.CONFLICT_IGNORE)
        if (id == -1L) { return false }
        /* نفس الرسالة في فهرس البحث. لو الفهرس مش موجود، الرسالة نفسها اتكتبت وخلاص. */
        if (ftsReady) {
            try {
                writableDatabase.execSQL(
                    "INSERT INTO messages_fts(rowid, content, conv, role, ts) VALUES (?,?,?,?,?)",
                    arrayOf<Any>(id, clean, convId, role, ts)
                )
            } catch (t: Throwable) { }
        }
        return true
    }

    /**
     * البحث في الرسايل: FTS5 بـbm25 لو موجود، وإلا LIKE. الكلمات بتتحوط في علامات تنصيص
     * عشان أي حرف في السؤال (نجمة، شرطة، "AND") مايتفسرش كصيغة FTS.
     */
    fun search(query: String, limit: Int): List<StoredMessage> {
        val terms = query.split(Regex("\\s+")).map { it.replace("\"", "").trim() }.filter { it.length >= 2 }.take(8)
        if (terms.isEmpty()) { return emptyList() }
        val n = if (limit in 1..50) limit else 5
        val out = ArrayList<StoredMessage>()
        if (ftsReady) {
            val match = terms.joinToString(" OR ") { "\"" + it + "\"" }
            try {
                readableDatabase.rawQuery(
                    "SELECT role, content, ts FROM messages_fts WHERE messages_fts MATCH ? ORDER BY bm25(messages_fts) LIMIT ?",
                    arrayOf(match, n.toString())
                ).use { c -> while (c.moveToNext()) out.add(StoredMessage(c.getString(0), c.getString(1), c.getLong(2))) }
                return out
            } catch (t: Throwable) { /* فشل البحث مش فشل القاعدة: بنكمل بـLIKE */ }
        }
        val where = terms.joinToString(" OR ") { "content LIKE ?" }
        val args = ArrayList<String>(); terms.forEach { args.add("%" + it + "%") }; args.add(n.toString())
        readableDatabase.rawQuery(
            "SELECT role, content, ts FROM messages WHERE $where ORDER BY id DESC LIMIT ?", args.toTypedArray()
        ).use { c -> while (c.moveToNext()) out.add(StoredMessage(c.getString(0), c.getString(1), c.getLong(2))) }
        return out
    }

    override fun last(convId: String, n: Int): List<StoredMessage> {
        val out = ArrayList<StoredMessage>()
        readableDatabase.rawQuery(
            "SELECT role, content, ts FROM messages WHERE conv=? ORDER BY id DESC LIMIT ?", arrayOf(convId, n.toString())
        ).use { c -> while (c.moveToNext()) out.add(StoredMessage(c.getString(0), c.getString(1), c.getLong(2))) }
        out.reverse()
        return out
    }

    override fun trim(convId: String, keep: Int) {
        writableDatabase.execSQL(
            "DELETE FROM messages WHERE conv=? AND id NOT IN (SELECT id FROM messages WHERE conv=? ORDER BY id DESC LIMIT ?)",
            arrayOf<Any>(convId, convId, keep)
        )
    }

    override fun trimConversations(keep: Int) {
        writableDatabase.execSQL(
            "DELETE FROM messages WHERE conv NOT IN (SELECT conv FROM messages GROUP BY conv ORDER BY MAX(id) DESC LIMIT ?)",
            arrayOf<Any>(keep)
        )
    }

    override fun deleteOlderThan(ts: Long) {
        writableDatabase.execSQL("DELETE FROM messages WHERE ts < ?", arrayOf<Any>(ts))
        rebuildFts()
    }

    override fun clear(convId: String) {
        writableDatabase.execSQL("DELETE FROM messages WHERE conv=?", arrayOf<Any>(convId))
        rebuildFts()
    }

    /**
     * المسح لازم يمسح الفهرس كمان.
     *
     * الفهرس جدول لوحده (`messages_fts`)، وكان بيفضل زي ما هو: الرسايل تتمسح والبحث يرجع نصها.
     * «الذاكرة اتمسحت» كانت كلمة غير صحيحة.
     */
    override fun clearAll() {
        writableDatabase.execSQL("DELETE FROM messages")
        try {
            writableDatabase.execSQL("DELETE FROM messages_fts")
        } catch (t: Throwable) {
            /* الفهرس مش موجود في قاعدة قديمة: مفيش حاجة تتمسح أصلاً. */
        }
    }

    /** يعيد بناء الفهرس من الرسايل اللي فضلت. بيتنادى بعد أي مسح جزئي. */
    private fun rebuildFts() {
        try {
            writableDatabase.execSQL("DELETE FROM messages_fts")
            writableDatabase.execSQL(
                "INSERT INTO messages_fts(content, conv, role, ts) SELECT content, conv, role, ts FROM messages"
            )
        } catch (t: Throwable) {
            /* قاعدة قديمة بلا فهرس: البحث بيقرا من الرسايل نفسها. */
        }
    }

    override fun count(convId: String): Int =
        readableDatabase.rawQuery("SELECT COUNT(*) FROM messages WHERE conv=?", arrayOf(convId)).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    /** ملخص يوم واحد. الكتابة بتستبدل ملخص نفس اليوم، مش بتضيف سطر جديد. */
    fun putDay(day: String, summary: String, updated: Long): Boolean {
        val v = ContentValues()
        v.put("day", day); v.put("summary", SecretScrubber.scrub(summary)); v.put("updated", updated)
        return writableDatabase.insertWithOnConflict("days", null, v, SQLiteDatabase.CONFLICT_REPLACE) != -1L
    }

    fun day(day: String): String =
        readableDatabase.rawQuery("SELECT summary FROM days WHERE day=?", arrayOf(day)).use { c ->
            if (c.moveToFirst()) c.getString(0) else ""
        }

    fun daysCount(): Int =
        readableDatabase.rawQuery("SELECT COUNT(*) FROM days", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    /** كل الرسائل في القاعدة، من أي محادثة: اللي بيتعرض في التشخيص. */
    fun countAll(): Int =
        readableDatabase.rawQuery("SELECT COUNT(*) FROM messages", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    /* ---------- فكتورات الذاكرة الدلالية ---------- */

    /** نص مفهرس وفيكتوره. نفس الـref بيتحدّث، والصفوف التانية مابتتمسحش. */
    fun putVec(ref: String, text: String, model: String, v: FloatArray): Boolean = try {
        val vv = ContentValues()
        vv.put("ref", ref); vv.put("text", SecretScrubber.scrub(text)); vv.put("model", model)
        vv.put("dims", v.size); vv.put("v", floatsToBytes(v)); vv.put("ts", System.currentTimeMillis())
        writableDatabase.insertWithOnConflict("vec", null, vv, SQLiteDatabase.CONFLICT_REPLACE) != -1L
    } catch (t: Throwable) { false }

    /** كل الفكتورات، الأقدم الأول، بحد أقصى [limit]. مفيش حذف: الحد بيتحكم في اللي بيتقرا بس. */
    fun allVecs(limit: Int): List<VecRow> {
        val out = ArrayList<VecRow>()
        val n = if (limit in 1..200_000) limit else 20_000
        try {
            readableDatabase.rawQuery(
                "SELECT ref, text, model, v FROM vec ORDER BY rowid ASC LIMIT ?", arrayOf(n.toString())
            ).use { c ->
                while (c.moveToNext()) {
                    out.add(VecRow(c.getString(0), c.getString(1), c.getString(2), bytesToFloats(c.getBlob(3))))
                }
            }
        } catch (t: Throwable) { }
        return out
    }

    fun vecCount(): Int = try {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM vec", null).use { c -> if (c.moveToFirst()) c.getInt(0) else -1 }
    } catch (t: Throwable) { -1 }

    /** مسح الفكتورات — بينده بس الأمر الصريح من فتحي، ومش بيتنادى من أي مسار تلقائي. */
    fun clearVec(): Int = try {
        writableDatabase.execSQL("DELETE FROM vec")
        vecCount()
    } catch (t: Throwable) { -1 }

    private fun floatsToBytes(v: FloatArray): ByteArray {
        val b = java.nio.ByteBuffer.allocate(v.size * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        for (x in v) b.putFloat(x)
        return b.array()
    }

    private fun bytesToFloats(b: ByteArray?): FloatArray {
        if (b == null || b.size < 4) return FloatArray(0)
        val buf = java.nio.ByteBuffer.wrap(b).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        return FloatArray(b.size / 4) { buf.getFloat() }
    }

    private companion object {
        const val VEC_SQL =
            "CREATE TABLE IF NOT EXISTS vec (ref TEXT PRIMARY KEY, text TEXT NOT NULL, model TEXT NOT NULL, " +
                "dims INTEGER NOT NULL, v BLOB NOT NULL, ts INTEGER NOT NULL)"
        const val FACTS_SQL =
            "CREATE TABLE IF NOT EXISTS facts (id TEXT PRIMARY KEY, kind TEXT NOT NULL, key TEXT NOT NULL, " +
                "value TEXT NOT NULL, status TEXT NOT NULL, superseded_by TEXT, importance INTEGER NOT NULL DEFAULT 0, " +
                "first_seen INTEGER NOT NULL, last_seen INTEGER NOT NULL)"
        const val LINKS_SQL =
            "CREATE TABLE IF NOT EXISTS links (from_id TEXT NOT NULL, to_id TEXT NOT NULL, type TEXT NOT NULL, " +
                "weight REAL NOT NULL, evidence TEXT NOT NULL, PRIMARY KEY(from_id, to_id, type))"
        const val FACTS_INDEX_SQL =
            "CREATE INDEX IF NOT EXISTS idx_facts_live ON facts(status, kind, key)"
        const val RECALL_LOG_SQL =
            "CREATE TABLE IF NOT EXISTS recall_log (id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER NOT NULL, " +
                "qh TEXT NOT NULL, n INTEGER NOT NULL, row TEXT NOT NULL, used INTEGER NOT NULL DEFAULT 0)"
    }
}
