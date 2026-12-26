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
    private val gunzip: (File, File) -> Boolean,
    private val sha256: (File) -> String = ::sha256Of,
    /** النقلة نفسها — قابلة للحقن عشان تتست حالات الفشل. */
    private val rename: (File, File) -> Boolean = { a, b -> a.renameTo(b) },
    private val log: (String) -> Unit = {}
) {
    data class Result(val ok: Boolean, val why: String)

    private fun partFile(n: Int) = File(dir, "part-$n.gz")

    /** الأجزاء اللي على القرص بحجمها الحالي — بيتبني مرة قبل ما نبدأ. */
    fun haveMap(m: PartsManifest): Map<Int, Long> =
        m.parts.associate { it.n to (if (partFile(it.n).exists()) partFile(it.n).length() else 0L) }

    fun run(m: PartsManifest, target: File): Result {
        /* الأجزاء اللي على القرص بتتحسب قبل ما نطلب مساحة: الناقص بس + المفكوك. */
        val onDisk = m.parts.sumOf { p -> if (partFile(p.n).exists()) partFile(p.n).length() else 0L }
        if (!KnowledgeParts.canStart(freeBytes(), m, onDisk)) {
            val need = KnowledgeParts.neededBytes(m, onDisk) / (1024L * 1024L)
            return Result(false, "مفيش مساحة كفاية: محتاج $need ميجا فاضية قبل ما أبدأ")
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
        /* تجميع: الملف المضغوط الكامل، وبصمته لازم تطابق اللي في المانيفست. */
        val all = File(dir, "knowledge-all.gz")
        try {
            all.delete()
            all.outputStream().use { out ->
                for (p in m.parts) partFile(p.n).inputStream().use { it.copyTo(out) }
            }
        } catch (t: Throwable) {
            return Result(false, "التجميع فشل: ${t.message ?: t.javaClass.simpleName}")
        }
        val wholeSha = sha256(all)
        if (!KnowledgeParts.shaMatches(m.sha256, wholeSha)) {
            all.delete()
            return Result(false, "بصمة الملف المجمّع مش مطابقة — مفيش تركيب")
        }
        /* ترويسة gzip بتتحقق هنا كمان مرة واحدة على الأرشيف المجمّع — الحكم النهائي. */
        if (!KnowledgeParts.headIsGzip(headOf(all))) {
            all.delete()
            return Result(false, "الأرشيف المجمّع مش gzip — الأجزاء اتجمّعت غلط، مفيش تركيب")
        }
        /* فك gzip لملف جنب القاعدة، وبعدها نقلة واحدة. القاعدة الشغالة ما بتتلمسش قبل كده. */
        val tmp = File(dir, "knowledge-new.db")
        try {
            tmp.delete()
            if (!gunzip(all, tmp)) { all.delete(); tmp.delete(); return Result(false, "فك الضغط فشل") }
        } catch (t: Throwable) {
            all.delete(); tmp.delete()
            return Result(false, "فك الضغط فشل: ${t.message ?: t.javaClass.simpleName}")
        }
        if (!tmp.exists() || tmp.length() <= 0L) { all.delete(); tmp.delete(); return Result(false, "الملف المفكوك فاضي") }
        /* البصمة بتحكم على الأرشيف، والفحص ده بيحكم على اللي جواه. الاتنين قبل أي تبديل. */
        val dbWhy = try { verifyDb(tmp) } catch (t: Throwable) {
            "مقدرتش أفحص القاعدة المفكوكة: " + (t.message ?: t.javaClass.simpleName)
        }
        if (dbWhy != null) {
            all.delete(); tmp.delete()
            return Result(false, "القاعدة المفكوكة مرفوضة: $dbWhy")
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
        all.delete()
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

        /** فك gzip من ملف لملف. بيرجّع false لو الملف مش gzip سليم. */
        fun gunzipTo(src: File, dst: File): Boolean = try {
            GZIPInputStream(src.inputStream()).use { gz -> dst.outputStream().use { gz.copyTo(it) } }
            true
        } catch (t: Throwable) { false }
    }
}
