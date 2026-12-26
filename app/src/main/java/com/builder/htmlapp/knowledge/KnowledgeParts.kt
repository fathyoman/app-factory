package com.builder.htmlapp.knowledge

import org.json.JSONObject

/**
 * مانيفست المكتبة الكبيرة: ٨٨ جزء على السيرفر، كل جزء بحجمه وبصمته، والملف المضغوط الكامل
 * ببصمته، وحجم الملف بعد الفك.
 *
 * ليه الملف ده لوحده: كل القرارات الحسابية (أي جزء بعد كده، المساحة المطلوبة، هل الأجزاء سليمة)
 * بتتقرا هنا من غير أندرويد ومن غير شبكة، فبتتست على الـJVM بحالات حقيقية (قطع، جزء بايظ، فجوة
 * في الترقيم) من غير أي تنزيل.
 *
 * اللي مش هنا: التنزيل نفسه، والواي فاي، وفك gzip. دول في KnowledgeDownloader.
 */
/**
 * جزء واحد. [url] هي اللي بيتنزّل منها فعلًا، و[driveId] موجودة لما المصدر يكون درايف
 * (المانيفست الحقيقي فيه `drive_file_id` بس، مفيش رابط جاهز — فبنتحسب الرابط من المعرّف).
 */
data class PartSpec(val n: Int, val bytes: Long, val sha256: String, val url: String, val driveId: String = "")

data class PartsManifest(
    val version: Int,
    val totalBytes: Long,
    val sha256: String,
    val unpackedBytes: Long,
    val parts: List<PartSpec>,
    /** مين المكتبة دي. فاضي = مانيفست قديم من غير تعريف، وبيتعامل معاملة «مش معروف». */
    val libraryId: String = ""
) {
    companion object {
        /**
         * المانيفست بييجي من مصدر خارجي، فأي شكل غلط بيرجّع null بدل ما يرمي استثناء.
         * الشروط: أجزاء ١..N بالظبط من غير فجوة ولا تكرار، كل جزء بحجم موجب وبصمة ٦٤ حرف
         * ورابط، ومجموع الأحجام لازم يساوي totalBytes لو مكتوب، والبصمة النهائية ٦٤ حرف.
         */
        /** أقصى حجم لنص المانيفست: المانيفست الحقيقي ٢٠ كيلو، و٢ ميجا سقف واسع وآمن. */
        const val MAX_MANIFEST_BYTES = 2 * 1024 * 1024
        /** أقصى عدد أجزاء: ٨٨ في الحقيقي؛ ١٠٠٠ سقف يمنع مانيفست يعلّق الجهاز. */
        const val MAX_PARTS = 1000
        /** بصمة sha256 لازم تكون ٦٤ حرف hex صغير — أي حاجة تانية مرفوضة من الأول. */
        fun isSha256(v: String): Boolean =
            v.length == 64 && v.all { (it in '0'..'9') || (it in 'a'..'f') }

        fun parse(raw: String?): PartsManifest? {
            if (raw.isNullOrBlank()) return null
            if (raw.length > MAX_MANIFEST_BYTES) return null
            return try {
                val o = JSONObject(raw)
                val arr = o.optJSONArray("parts") ?: return null
                if (arr.length() == 0) return null
                if (arr.length() > MAX_PARTS) return null
                val parts = ArrayList<PartSpec>(arr.length())
                for (i in 0 until arr.length()) {
                    val p = arr.optJSONObject(i) ?: return null
                    /* المانيفست الحقيقي بيسمّي الرقم `order`، والاصطناعي `n` — بنقبل الاتنين. */
                    val n = p.optInt("n", p.optInt("order", 0))
                    val bytes = p.optLong("bytes", 0)
                    val sha = p.optString("sha256", "").trim().lowercase()
                    val drive = p.optString("drive_file_id", "").trim()
                    val url = p.optString("url", "").trim().ifEmpty { driveUrl(drive) }
                    /* 0 رقم صحيح: المانيفست الحقيقي بيبدأ من order = 0. */
                    if (n < 0 || bytes <= 0 || !isSha256(sha)) return null
                    if (!url.startsWith("https://")) return null
                    if (drive.isNotEmpty() && !isDriveId(drive)) return null
                    parts.add(PartSpec(n, bytes, sha, url, drive))
                }
                val sorted = parts.sortedBy { it.n }
                /* المانيفست الحقيقي بيبدأ من 0 (`order`: 0..87)، والاصطناعي من 1. الشرط
                   الحقيقي هو الاستمرارية: كل جزء بعده بواحد، من غير فجوة ولا تكرار. */
                val first = sorted.first().n
                if (first < 0) return null
                for ((idx, p) in sorted.withIndex()) {
                    if (p.n != first + idx) return null
                }
                val total = sorted.sumOf { it.bytes }
                val archive = o.optJSONObject("archive")
                val declared = o.optLong("totalBytes", 0).let { if (it > 0) it else archive?.optLong("bytes", 0) ?: 0L }
                if (declared > 0 && declared != total) return null
                /* بصمة الأرشيف: `sha256` في الاصطناعي، و`archive.sha256` في الحقيقي. */
                val sha = o.optString("sha256", "").trim().lowercase()
                    .ifEmpty { archive?.optString("sha256", "")?.trim()?.lowercase() ?: "" }
                if (!isSha256(sha)) return null
                /* المفكوك: `unpackedBytes` أو `archive.unzipped.bytes` (الشكل الحقيقي)
                   أو `unzipped.bytes` لو جاي في المستوى الأول. */
                val unpacked = o.optLong("unpackedBytes", 0).let { v ->
                    if (v > 0) v
                    else archive?.optJSONObject("unzipped")?.optLong("bytes", 0)
                        ?: o.optJSONObject("unzipped")?.optLong("bytes", 0) ?: 0L
                }
                if (unpacked <= 0) return null
                val lib = o.optString("library_id", "").trim()
                if (lib.length > 120) return null
                PartsManifest(o.optInt("version", 0), total, sha, unpacked, sorted, lib)
            } catch (t: Throwable) {
                null
            }
        }

        /**
         * وصف مانيفست لصفحة الإعدادات بعد ما فتحي يختار ملف: نفس القارئ اللي المنزّل بيستخدمه،
         * مش تحقق تاني في الجافاسكربت. بيرجّع JSON: {ok, parts, bytes, unpacked, why}.
         * سبب الرفض بالنص عشان الصفحة تقوله زي ما هو.
         */
        fun describe(raw: String?): String {
            val m = parse(raw)
            val o = JSONObject()
            if (m == null) {
                val why = when {
                    raw.isNullOrBlank() -> "الملف فاضي"
                    !raw.trimStart().startsWith("{") -> "الملف مش JSON — مش مانيفست أجزاء"
                    else -> "المانيفست ناقص أو فيه جزء مش سليم (رقم/حجم/بصمة/معرّف)"
                }
                o.put("ok", false)
                o.put("why", why)
                return o.toString()
            }
            o.put("ok", true)
            o.put("parts", m.parts.size)
            o.put("bytes", m.totalBytes)
            o.put("unpacked", m.unpackedBytes)
            o.put("first", m.parts.first().n)
            o.put("last", m.parts.last().n)
            return o.toString()
        }

        /** معرّف ملف درايف: حروف وأرقام و`-` و`_`، بطول معقول. أي حاجة تانية مش معرّف. */
        fun isDriveId(id: String): Boolean =
            id.length in 10..200 && id.all { it.isLetterOrDigit() || it == '-' || it == '_' }

        /**
         * رابط التنزيل المباشر من درايف. المانيفست مفيهوش رابط، فبنبنيه من المعرّف.
         * ملاحظة مقيسة (٢٥ ديسمبر): لو الملف مش مشارَك للعموم، درايف بيرجّع 200 بصفحة
         * تسجيل دخول HTML بدل البايتات — والفحص اللي بيكشف ده في [rejectReason].
         */
        fun driveUrl(id: String): String =
            if (!isDriveId(id)) "" else "https://drive.google.com/uc?export=download&id=$id"
    }
}

object KnowledgeParts {
    /** هامش فوق (المضغوط + المفكوك): المساحة اللي بنطلبها قبل أول بايت. */
    const val MARGIN = 1.15

    /** الجزء اللي بعده الدور، بالترتيب. اللي حجمه أقل من المطلوب = لسه ناقص. */
    fun nextPart(m: PartsManifest, have: Map<Int, Long>): PartSpec? =
        m.parts.firstOrNull { (have[it.n] ?: 0L) < it.bytes }

    fun doneParts(m: PartsManifest, have: Map<Int, Long>): Int =
        m.parts.count { (have[it.n] ?: 0L) >= it.bytes }

    fun doneBytes(m: PartsManifest, have: Map<Int, Long>): Long =
        m.parts.sumOf { minOf(have[it.n] ?: 0L, it.bytes) }

    fun allDone(m: PartsManifest, have: Map<Int, Long>): Boolean =
        doneParts(m, have) == m.parts.size

    /**
     * المساحة المطلوبة: المضغوط كامل + المفكوك + هامش. بنطلبها قبل أول بايت لأن الفك محتاج
     * مكان الملف الكامل جنب المضغوط، والفشل في النص بيسيب المستخدم بلا مكتبة وبلا مساحة.
     */
    /**
     * المساحة المطلوبة (٢٦ ديسمبر). الحساب القديم كان بيطلب المضغوط كامل + المفكوك حتى لو
     * الأجزاء كلها على القرص أصلًا: على تليفون فيه الـ٨٨ جزء، (٢.٥ + ٢.١) × ١.١ ≈ ٥ جيجا فاضية
     * — طلب مستحيل عشان يعمل حاجة مش محتاجة مساحة. اللي بيتطلب هو الناقص من الأجزاء + المفكوك.
     */
    fun neededBytes(m: PartsManifest, haveOnDisk: Long = 0L): Long {
        val missing = (m.totalBytes - haveOnDisk).coerceAtLeast(0L)
        return ((missing + m.unpackedBytes) * MARGIN).toLong()
    }

    fun canStart(free: Long, m: PartsManifest, haveOnDisk: Long = 0L): Boolean =
        free >= neededBytes(m, haveOnDisk)

    fun shaMatches(want: String, got: String): Boolean {
        val w = want.trim().lowercase()
        val g = got.trim().lowercase()
        return PartsManifest.isSha256(w) && PartsManifest.isSha256(g) && w == g
    }

    /**
     * كل الأجزاء سليمة = المساحة مطابقة بالظبط والبصمة مطابقة. أي جزء ناقص أو بايظ = رفض كامل،
     * مفيش تركيب نصّي ومفيش استبدال للمكتبة الشغالة.
     */
    fun verified(m: PartsManifest, sizes: Map<Int, Long>, shas: Map<Int, String>): Boolean =
        m.parts.all { p -> (sizes[p.n] ?: -1L) == p.bytes && shaMatches(p.sha256, shas[p.n] ?: "") }

    /**
     * الملف المفكوك قبل ما ياخد مكان المكتبة الشغالة.
     *
     * البصمة بتضمن إن الأرشيف هو اللي اتبنى، **مش** إن اللي جواه قاعدة سليمة. فقبل أي تبديل
     * بنفحص: أول ١٦ بايت SQLite، الحد الأدنى للحجم، إن الحجم المفكوك هو اللي المانيفست قاله،
     * وبعدها المخطط والجداول (KnowledgeSchema) — نفس اللي مسار الاستيراد بيعمله.
     *
     * بيرجّع سبب الرفض، أو null لو سليم.
     */
    fun unpackedVerdict(
        m: PartsManifest,
        sizeBytes: Long,
        sqliteHead: Boolean,
        schemaWhy: String?
    ): String? {
        if (sizeBytes <= 0) return "الملف المفكوك فاضي"
        if (m.unpackedBytes > 0 && sizeBytes != m.unpackedBytes) {
            return "حجم القاعدة بعد الفك مش مطابق: المتوقع ${m.unpackedBytes} واللي طلع $sizeBytes"
        }
        if (!sqliteHead) return "الملف المفكوك مش قاعدة SQLite"
        if (schemaWhy != null) return schemaWhy
        return null
    }

    /** نتيجة قبول مانيفست جديد. */
    sealed class Accept {
        /** مقبول: بيتحفظ ويبقى هو المصدر. */
        object Ok : Accept()
        /** نفس الأرشيف المركّب بالبصمة: مفيش تنزيل ومفيش سؤال. */
        object Same : Accept()
        /** مكتبة تانية (أو غير معروفة): لازم تأكيد صريح من فتحي. */
        data class Other(val why: String) : Accept()
        /** نسخة أقدم من المركّبة: رفض. */
        data class Older(val why: String) : Accept()
    }

    /**
     * هل نقبل المانيفست ده؟
     *
     * الترتيب اللي اتفق عليه (فتحي، ٢٥ ديسمبر):
     *  ١. نفس `archive.sha256` المركّب → «دي نفس المكتبة اللي عندك»، مفيش تنزيل ومفيش سؤال.
     *  ٢. أقدم من المركّبة → رفض، ومفيش تنزيل.
     *  ٣. مختلف و`library_id` مطابق → كمّل.
     *  ٤. مختلف و`library_id` مفقود أو مختلف → سؤال قبل أي استبدال.
     *
     * [haveLibrary] و[haveSha] فاضيين = مفيش مكتبة مركّبة (أول تنزيل) → مقبول على طول.
     */
    fun accept(
        m: PartsManifest,
        haveLibrary: String,
        haveVersion: Int,
        haveSha: String,
        force: Boolean
    ): Accept {
        val have = haveLibrary.trim()
        val sha = haveSha.trim().lowercase()
        val installed = have.isNotEmpty() || sha.isNotEmpty()
        if (installed && sha.isNotEmpty() && shaMatches(m.sha256, sha)) return Accept.Same
        if (force) return Accept.Ok
        if (haveVersion > 0 && m.version > 0 && m.version < haveVersion) {
            return Accept.Older("المانيفست ده أقدم (نسخة " + m.version + ") من المركّبة (نسخة " + haveVersion + ")")
        }
        if (!installed) return Accept.Ok
        if (m.libraryId.isNotEmpty() && have.isNotEmpty() && m.libraryId != have) {
            return Accept.Other(
                "ده مانيفست لمكتبة تانية («" + m.libraryId + "») — اللي مركّبة «" + have + "»"
            )
        }
        if (m.libraryId.isEmpty()) {
            val cur = if (have.isEmpty()) "مش معروفة" else have
            return Accept.Other("المانيفست ده مفيهوش تعريف مكتبة، والمركّبة «" + cur + "» — ده هيستبدل مكتبتك الحالية")
        }
        return Accept.Ok
    }

    /** أول بايتين في الملف. gzip بيبدأ بـ1f 8b — أي حاجة تانية مش أرشيف. */
    fun headIsGzip(head: ByteArray?): Boolean =
        head != null && head.size >= 2 && head[0] == 0x1f.toByte() && head[1] == 0x8b.toByte()

    /**
     * هل اللي وصل بايتات أرشيف فعلًا؟ بيرجّع سبب الرفض، أو نص فاضي لو سليم.
     *
     * اللي اتقاس (٢٥ ديسمبر): لينكات درايف لملف مش مشارَك بترجّع 200 ومحتواها صفحة تسجيل
     * دخول HTML. يعني «نجح الطلب» مش معناه «نزل الجزء» — والحالة دي مش مشكلة شبكة، الملفات
     * محتاجة حساب. الرسالة لازم تقول ده بالنص عشان فتحي ما يعيدش المحاولة على الفاضي.
     */
    fun rejectReason(
        contentType: String?,
        head: ByteArray?,
        expected: Long,
        got: Long,
        /** فحص ترويسة gzip للأول بس. الأجزاء 1..n بتكمّل استريم، فمفيهاش ترويسة خالص. */
        requireGzipHead: Boolean = true
    ): String {
        val ct = (contentType ?: "").lowercase()
        if (ct.contains("text/html") || ct.contains("application/json")) {
            return "درايف رجّع صفحة بدل بايتات — محتاج تأكيد أو حساب، مش مشكلة شبكة"
        }
        if (got > 0 && looksLikePage(head)) {
            return "اللي وصل صفحة HTML مش بايتات — بيتشال وهيتنزّل تاني بمسار التأكيد"
        }
        /* ٢٥ ديسمبر: الفحص ده كان بيتعمل على كل جزء، فكان بيرفض ٨٧ جزء من ٨٨.
           الأرشيف المقسوم استريم واحد: ترويسة gzip في أول جزء بس. */
        if (requireGzipHead && got > 0 && !headIsGzip(head)) {
            return "أول جزء لازم يبدأ بترويسة gzip — اللي وصل مش أرشيف"
        }
        if (expected > 0 && got != expected) {
            return "الحجم مش مطابق: المتوقع $expected واللي وصل $got"
        }
        return ""
    }

    /** أول بايت في الملف `<` أو `{`: صفحة ويب أو JSON، مش بايتات ملف. */
    fun looksLikePage(head: ByteArray?): Boolean {
        if (head == null || head.isEmpty()) return false
        val c = head[0]
        return c == '<'.code.toByte() || c == '{'.code.toByte()
    }

    /** نص الحالة اللي بيتعرض لفتحي: كام جزء، كام ميجا، وواقف ليه. */
    fun describe(m: PartsManifest, have: Map<Int, Long>, running: Boolean, why: String): String {
        val done = doneParts(m, have)
        val mb = doneBytes(m, have) / (1024.0 * 1024.0)
        val allMb = m.totalBytes / (1024.0 * 1024.0)
        val head = "المكتبة الكبيرة: $done من ${m.parts.size} جزء (" +
            String.format("%.0f", mb) + " من " + String.format("%.0f", allMb) + " ميجا)"
        if (why.isNotEmpty()) return "$head — واقف: $why"
        if (allDone(m, have)) return "$head — نزلت بالكامل"
        return if (running) "$head — بينزّل" else "$head — مش شغال"
    }
}
