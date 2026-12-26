package com.builder.htmlapp.knowledge

import java.io.File
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/**
 * تنزيل المكتبة الكبيرة على أجزاء، بالترتيب، مع استكمال بعد القطع.
 *
 * القواعد اللي الكود ده بيمشي عليها:
 *  - واي فاي بس. لو الشبكة اتغيرت، بيقف ويرجع سبب — مفيش رجوع لبيانات الموبايل.
 *  - المساحة بتتفحص قبل أول بايت: المضغوط كامل + المفكوك + هامش. الفشل في النص بيسيب
 *    المستخدم بلا مكتبة وبلا مساحة.
 *  - كل جزء بيتحقق بالحجم والبصمة قبل ما يتحسب نازل. جزء بايظ = يتشال ويتنزّل تاني.
 *  - أي فشل = رفض كامل. مفيش تركيب نصّي، ومفيش لمسة للمكتبة الشغالة.
 *  - الملف النهائي بيتحقق ببصمته، وبعدها بيتنقل مكان القاعدة بنقلة واحدة (rename).
 *
 * كل الأثر الخارجي (الشبكة، المساحة، الواي فاي، البصمة، فك gzip) بيتحقن من برّه، فالتست
 * بيشتغل على أجزاء تجريبية من غير شبكة ومن غير أندرويد.
 */
class KnowledgeDownloader(
    private val dir: File,
    private val freeBytes: () -> Long,
    private val onWifi: () -> Boolean,
    private val fetchPart: (url: String, fromOffset: Long, target: File) -> Boolean,
    /** نوع المحتوى اللي رجع في آخر نقل — الشبكة بتحقنه، والفحص هنا. */
    private val lastContentType: () -> String? = { null },
    /** سبب وقوف الشبكة (واي فاي مقفول / بيانات مسموحة / الباقة خلصت) — بيتقال زي ما هو. */
    private val netWhy: () -> String = { "" },
    /** سبب فشل آخر نقل من الشبكة — عشان الرسالة تقول الحقيقة مش «مقطوع» بس. */
    private val fetchWhy: () -> String = { "" },
    /**
     * فحص الملف المفكوك قبل الاستبدال: أول ١٦ بايت SQLite + المخطط والجداول.
     * إلزامي (مفيش default) عشان محدش ينسى يوصّله — من غيره البصمة لوحدها بتقبل قاعدة تالفة.
     */
    private val verifyDb: (File) -> String?,
    /**
     * التركيب: الأجزاء بالترتيب على استريم واحد → gzip → الملف المفكوك، وبترجّع بصمة المضغوط
     * اللي عدّى فعلًا (أو null لو فشل). البصمة بتتحسب في نفس القراية عشان الملف المضغوط الكامل
     * مايتعملش أصلًا (٢٦ ديسمبر): قبل كده كان بيتعمل knowledge-all.gz بحجم ٢.٥ جيجا جنب المفكوك،
     * وده على تليفون فيه ٨٨ جزء معناه مساحة مش موجودة.
     */
    private val unpack: (List<File>, File) -> String? = { parts, dst -> KnowledgeDownloader.unpackStream(parts, dst) },
    private val sha256: (File) -> String = ::sha256Of,
    /** النقلة نفسها — قابلة للحقن عشان تتست حالات الفشل. */
    private val rename: (File, File) -> Boolean = { a, b -> a.renameTo(b) },
    private val log: (String) -> Unit = {}
) {
    /**
     * [code] ثابت ومش بيتغير مع الصياغة: التستات بتقيسه هو، والنص العربي بيتغير براحته
     * (تعليم الأب، ٢٦ ديسمبر). القيم: space / part / parts_bad / unpack / archive_sha / db.
     */
    data class Result(val ok: Boolean, val why: String, val code: String = "")

    private fun partFile(n: Int) = File(dir, "part-$n.gz")

    /** الأجزاء اللي على القرص بحجمها الحالي — بيتبني مرة قبل ما نبدأ. */
    fun haveMap(m: PartsManifest): Map<Int, Long> =
        m.parts.associate { it.n to (if (partFile(it.n).exists()) partFile(it.n).length() else 0L) }

    fun run(m: PartsManifest, target: File): Result {
        /* الأجزاء اللي على القرص بتتحسب قبل ما نطلب مساحة: الناقص بس + المفكوك. */
        val onDisk = m.parts.sumOf { p -> if (partFile(p.n).exists()) partFile(p.n).length() else 0L }
        if (!KnowledgeParts.canStart(freeBytes(), m, onDisk)) {
            val need = KnowledgeParts.neededBytes(m, onDisk) / (1024L * 1024L)
            return Result(false, "مفيش مساحة كفاية: محتاج $need ميجا فاضية قبل ما أبدأ", "space")
        }
        val sizes = HashMap<Int, Long>()
        val shas = HashMap<Int, String>()
        /* أول جزء في الترتيب هو اللي شايل ترويسة gzip — مش كل جزء. */
        val firstN = m.parts.first().n
        for (p in m.parts) {
            if (!onWifi()) {
                val why = netWhy().trim()
                return Result(false, if (why.isEmpty()) "الشبكة مش متاحة — واقف ومش بنزّل" else why)
            }
            val f = partFile(p.n)
            var have = if (f.exists()) f.length() else 0L
            if (have > p.bytes) { f.delete(); have = 0L }
            var pageRetry = false
            while (true) {
                if (have < p.bytes) {
                    log("part ${p.n}: من $have لـ ${p.bytes}")
                    if (!fetchPart(p.url, have, f)) {
                        val why = fetchWhy().trim()
                        return Result(false, if (why.isEmpty()) "الجزء ${p.n} مقطوع" else "الجزء ${p.n}: $why")
                    }
                    have = if (f.exists()) f.length() else 0L
                }
                /* مش أي رد 200 = جزء نازل: صفحة HTML أو بايتات مش gzip أو حجم غلط = رفض بالسبب. */
                val head = headOf(f)
                val bad = KnowledgeParts.rejectReason(
                    lastContentType(), head, p.bytes, have, requireGzipHead = p.n == firstN
                )
                if (bad.isEmpty()) break
                f.delete()
                /* رد صفحة = محاولة تانية واحدة بمسار التأكيد، مش تخزين ومش عدّ نجاح. */
                if (!pageRetry && KnowledgeParts.looksLikePage(head)) {
                    pageRetry = true
                    have = 0L
                    continue
                }
                return Result(false, "الجزء ${p.n}: $bad")
            }
            val got = sha256(f)
            if (!KnowledgeParts.shaMatches(p.sha256, got)) {
                f.delete()
                return Result(false, "الجزء ${p.n}: البصمة مش مطابقة — اتمسح وهيتنزّل تاني")
            }
            sizes[p.n] = have
            shas[p.n] = got
        }
        if (!KnowledgeParts.verified(m, sizes, shas)) return Result(false, "فيه جزء ناقص أو بايظ")
        /* تركيب على استريم واحد: مفيش ملف مضغوط وسيط، والأجزاء ما تتمسحش غير بعد التبديل.
           المفكوك من محاولة سابقة بيتستخدم لو بصمته مطابقة: فتحي مش هيفك ٢.١ جيجا كل مرة
           عشان فحص بعد كده يرفض (تعليم الأب، ٢٦ ديسمبر). */
        val tmp = File(dir, "knowledge-new.db")
        val mark = File(dir, "knowledge-new.sha")
        val reusable = tmp.isFile && tmp.length() > 0L && mark.isFile &&
            mark.readText().trim().equals(m.sha256.trim(), ignoreCase = true)
        if (reusable) {
            log("المفكوك موجود من محاولة سابقة ومطابق للأرشيف — بنستخدمه")
        } else {
            tmp.delete()
            mark.delete()
            val parts = m.parts.map { partFile(it.n) }
            val wholeSha = try { unpack(parts, tmp) } catch (t: Throwable) { null }
            if (wholeSha == null) {
                /* مفيش حذف للأجزاء: المحاولة الجاية تكمل من نفس اللي نزل. */
                return Result(false, "فك الضغط فشل — الأجزاء زي ما هي", "unpack")
            }
            if (!KnowledgeParts.shaMatches(m.sha256, wholeSha)) {
                /* بايتات مش مطابقة = ملف مينفعش، بيتشال. الأجزاء بتفضل. */
                tmp.delete()
                return Result(false, "بصمة الأرشيف مش مطابقة — الأجزاء زي ما هي", "archive_sha")
            }
            try { mark.writeText(m.sha256.trim()) } catch (_: Throwable) {}
        }
        if (!tmp.exists() || tmp.length() <= 0L) { tmp.delete(); return Result(false, "الملف المفكوك فاضي") }
        /* البصمة بتحكم على الأرشيف، والفحص ده بيحكم على اللي جواه. الاتنين قبل أي تبديل. */
        val dbWhy = try { verifyDb(tmp) } catch (t: Throwable) {
            "مقدرتش أفحص القاعدة المفكوكة: " + (t.message ?: t.javaClass.simpleName)
        }
        if (dbWhy != null) {
            /* المفكوك بيتفضل: الرفض في الفحص مش سبب لرمي ٢.١ جيجا شغل، والمحاولة الجاية
               بتستخدمه من غير ما تفك تاني. */
            return Result(false, "القاعدة المفكوكة مرفوضة: $dbWhy", "db")
        }
        /* التبديل من غير ما نمسح القاعدة الشغالة: القديمة بتتحرك لاسم احتياطي، والجديدة بتاخد
           مكانها، وأي فشل بيرجّع القديمة زي ما كانت. قبل كده كان `target.delete()` قبل النقلة —
           لو النقلة فشلت، القاعدة القديمة كانت بتضيع (بوابة الجودة، ٢٥ ديسمبر). */
        val bak = File(dir, "knowledge-old.db")
        bak.delete()
        var movedOld = false
        if (target.exists()) {
            if (!rename(target, bak)) {
                return Result(false, "مش قادر أحرّك القاعدة القديمة — مفيش تبديل، والقديمة زي ما هي")
            }
            movedOld = true
        }
        if (!rename(tmp, target)) {
            val back = movedOld && rename(bak, target)
            return Result(false, if (back || !movedOld) "التبديل فشل — القاعدة القديمة زي ما كانت"
                else "التبديل فشل والقديمة محفوظة في ${bak.name} — محتاجة رجوع يدوي")
        }
        if (movedOld) bak.delete()
        try { mark.delete() } catch (_: Throwable) {}
        for (p in m.parts) partFile(p.n).delete()
        /* مانيفست جديد بعدد أجزاء أقل: الأجزاء القديمة الزيادة بتتشال، مش تفضل تاكل مساحة. */
        staleParts(m).forEach { it.delete() }
        log("done: ${target.absolutePath} (${target.length()} بايت)")
        return Result(true, "نزلت وتركبت: ${m.parts.size} جزء")
    }

    /** ملفات أجزاء على القرص مش موجودة في المانيفست الحالي. */
    fun staleParts(m: PartsManifest): List<File> {
        val keep = m.parts.map { it.n }.toSet()
        val out = ArrayList<File>()
        val all = dir.listFiles() ?: return out
        for (f in all) {
            val name = f.name
            if (!name.startsWith("part-") || !name.endsWith(".gz")) continue
            val n = name.removePrefix("part-").removeSuffix(".gz").toIntOrNull() ?: continue
            if (n !in keep) out.add(f)
        }
        return out
    }

    companion object {
        /** أول بايتين من الملف — كفاية تعرف gzip ولا لأ. */
        fun headOf(f: File): ByteArray? = try {
            if (!f.exists()) null else f.inputStream().use { ins ->
                val b = ByteArray(2)
                val n = ins.read(b)
                if (n <= 0) null else b.copyOf(n)
            }
        } catch (t: Throwable) { null }

        fun sha256Of(f: File): String {
            if (!f.exists()) return ""
            return try {
                val md = MessageDigest.getInstance("SHA-256")
                f.inputStream().use { ins ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = ins.read(buf)
                        if (n <= 0) break
                        md.update(buf, 0, n)
                    }
                }
                md.digest().joinToString("") { "%02x".format(it) }
            } catch (t: Throwable) { "" }
        }

        /** استريم على ملفات متتالية — التركيب من غير ملف مجمّع وسيط. */
        private class ConcatStream(private val files: List<File>) : java.io.InputStream() {
            private var i = 0
            private var cur: java.io.InputStream? = null
            private fun next(): Boolean {
                while (i < files.size) {
                    val f = files[i++]
                    if (f.isFile && f.length() > 0) { cur = f.inputStream(); return true }
                }
                cur = null
                return false
            }
            override fun read(): Int {
                while (true) {
                    val c = cur
                    if (c == null) { if (!next()) return -1; continue }
                    val b = c.read()
                    if (b >= 0) return b
                    try { c.close() } catch (_: Throwable) {}
                    cur = null
                }
            }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                while (true) {
                    val c = cur
                    if (c == null) { if (!next()) return -1; continue }
                    val n = c.read(b, off, len)
                    if (n > 0) return n
                    try { c.close() } catch (_: Throwable) {}
                    cur = null
                }
            }
            override fun close() {
                try { cur?.close() } catch (_: Throwable) {}
                cur = null
            }
        }

        /**
         * التركيب: الأجزاء بالترتيب → gzip → [dst]، وبصمة الأرشيف المضغوط بتتحسب في نفس القراية.
         * بترجّع البصمة، أو null لو أي خطوة فشلت (ملف بايظ، مش gzip، مساحة خلصت).
         */
        fun unpackStream(parts: List<File>, dst: File): String? = try {
            val BUF = 256 * 1024
            val md = MessageDigest.getInstance("SHA-256")
            val cat = ConcatStream(parts)
            val din = java.security.DigestInputStream(java.io.BufferedInputStream(cat, BUF), md)
            val gz = GZIPInputStream(din, BUF)
            dst.outputStream().use { out -> gz.copyTo(out, BUF) }
            /* أي بايتات مضغوطة ما استهلكهاش فك الضغط (نهاية عضو gzip) بتتحسب برضه،
               عشان البصمة تبقى على الأرشيف كله زي ما المانيفست بيقول. */
            val buf = ByteArray(BUF)
            while (true) { val n = din.read(buf); if (n <= 0) break; md.update(buf, 0, n) }
            try { gz.close() } catch (_: Throwable) {}
            try { din.close() } catch (_: Throwable) {}
            md.digest().joinToString("") { "%02x".format(it) }
        } catch (t: Throwable) { null }

        /** فك gzip من ملف لملف. بيرجّع false لو الملف مش gzip سليم. */
        fun gunzipTo(src: File, dst: File): Boolean = try {
            GZIPInputStream(src.inputStream()).use { gz -> dst.outputStream().use { gz.copyTo(it) } }
            true
        } catch (t: Throwable) { false }
    }
}
