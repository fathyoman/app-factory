package com.builder.htmlapp.sufi

/**
 * بيان حزمة الكتب (manifest) — كل الأرقام اللي التطبيق بيثق فيها بتيجي من هنا.
 *
 * الفكرة: مفيش ولا رقم مثبت في الكود عن حجم القاعدة أو عدد الكتب. التطبيق مثبّت بس بصمة
 * ملف البيان نفسه (SufiPack.MANIFEST_SHA256). لما البيان يتغيّر (كتب جديدة)، بيتغيّر معاه
 * الحجم والبصمة، والتطبيق بيحمّل النسخة الجديدة لوحده من غير تحديث APK.
 *
 * الصيغة نص بسيط: سطر لكل مفتاح "key value" وأول مسافة هي الفاصل. السطور اللي بتبدأ بـ# تعليق.
 * الصيغة دي مقصودة: مولد الفهرس يقدر يكتبها بـprintf من غير مكتبات، والإنسان يقدر يقراها.
 */
data class SufiManifest(
    val format: Int,
    /** رقم تسلسل البناء: بيكبر مع كل إصدار فهرس، وبيقول للتطبيق مين الأحدث. */
    val seq: Long,
    val dbName: String,
    val bytes: Long,
    val sha256: String,
    val books: Int,
    val passages: Int,
    val schema: Int,
    val normalizer: String,
    val stemmer: String,
    val tokenizer: String,
    val minNative: Int,
    val built: String,
    /** عنوان التنزيل. null معناها الفهرس جوّه الـAPK. */
    val url: String?,
    val gzBytes: Long,
    val gzSha256: String?
) {
    val bundled: Boolean get() = url.isNullOrEmpty()

    /** الحجم بالميجا للعرض، بلا كسور. */
    val megabytes: Long get() = (bytes + (1L shl 19)) shr 20

    /**
     * نفس البيان مكتوب بالصيغة القياسية. بيتحفظ على الجهاز بعد التثبيت، عشان الحالة تفضل
     * صح بعد ما التطبيق يقفل، وبيرجع يتقرا بنفس المحلّل.
     */
    fun toText(): String = buildString {
        appendLine("format " + format)
        appendLine("seq " + seq)
        appendLine("db " + dbName)
        appendLine("bytes " + bytes)
        appendLine("sha256 " + sha256)
        appendLine("books " + books)
        appendLine("passages " + passages)
        appendLine("schema " + schema)
        appendLine("normalizer " + normalizer)
        appendLine("stemmer " + stemmer)
        appendLine("tokenizer " + tokenizer)
        appendLine("min_native " + minNative)
        if (built.isNotEmpty()) appendLine("built " + built)
        if (!bundled) {
            appendLine("url " + url)
            appendLine("gz_bytes " + gzBytes)
            appendLine("gz_sha256 " + (gzSha256 ?: ""))
        }
    }

    companion object {
        /** أول نسخة من الصيغة نفهمها. */
        const val FORMAT = 1

        /** نسخة مخطط قاعدة البيانات اللي التطبيق بيعرف يقراها. */
        const val SCHEMA = 2

        /** قيم المعالجة اللي لازم الفهرس يبقى مبني عليها، وإلا النتائج تختلف عن الكود. */
        const val NORMALIZER = "ar-norm-1"
        const val STEMMER = "light10-simplified"
        const val TOKENIZER = "unicode61 remove_diacritics 2"

        /** اسم ملف القاعدة ثابت: الفهرس والـAPK بيفترضوا الاسم ده. */
        const val DB_NAME = "sufi_corpus.db"

        /** مصدر التنزيل المسموح: أصول الإصدارات في مستودع التطبيق العام بس. */
        const val URL_PREFIX = "https://github.com/fathyoman/app-factory/releases/download/"

        /** أقصى حجم معقول لقاعدة الفهرس، شبكة أمان ضد بيان غلط. */
        const val MAX_BYTES = 4L * 1024L * 1024L * 1024L

        private val HEX = Regex("^[0-9a-f]{64}$")

        /**
         * بيقرا النص ويرجّع إما بيان صالح أو رسالة عربية بتقول المشكلة.
         * [urlPrefix] بيتغيّر في الاختبارات بس، عشان سيرفر محلي؛ التطبيق بيستخدم مصدر المستودع دايمًا.
         */
        fun parse(text: String, urlPrefix: String = URL_PREFIX): Read {
            val fields = HashMap<String, String>()
            for (raw in text.lineSequence()) {
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#")) continue
                val cut = line.indexOf(' ')
                if (cut <= 0) return Read(null, "سطر في البيان مش مفهوم: " + line.take(24))
                val key = line.substring(0, cut).trim()
                val value = line.substring(cut + 1).trim()
                if (key.isEmpty() || value.isEmpty()) return Read(null, "سطر في البيان مش مفهوم: " + line.take(24))
                if (fields.containsKey(key)) return Read(null, "مفتاح مكرر في البيان: " + key)
                fields[key] = value
            }

            val format = int(fields, "format") ?: return Read(null, "البيان مش مكتوب فيه رقم الصيغة")
            if (format != FORMAT) return Read(null, "صيغة البيان دي مش معروفة للتطبيق (" + format + ")")

            val seq = long(fields, "seq") ?: return Read(null, "البيان مفيهوش رقم تسلسل للبناء")
            if (seq <= 0L) return Read(null, "رقم تسلسل البيان مش منطقي")

            val dbName = fields["db"] ?: DB_NAME
            if (dbName != DB_NAME) return Read(null, "اسم ملف الفهرس في البيان مش هو المتوقع (" + dbName + ")")

            val bytes = long(fields, "bytes") ?: return Read(null, "البيان مش مكتوب فيه حجم الفهرس")
            if (bytes <= 0L || bytes > MAX_BYTES) return Read(null, "حجم الفهرس في البيان مش منطقي")

            val sha = (fields["sha256"] ?: "").lowercase()
            if (!HEX.matches(sha)) return Read(null, "بصمة الفهرس في البيان ناقصة أو مش سليمة")

            val books = int(fields, "books") ?: 0
            val passages = int(fields, "passages") ?: 0
            if (books <= 0 || passages <= 0) return Read(null, "البيان مش مكتوب فيه عدد الكتب أو الفقرات")

            val schema = int(fields, "schema") ?: return Read(null, "البيان مش مكتوب فيه نسخة المخطط")
            if (schema != SCHEMA) return Read(null, "الفهرس المبني بنسخة مخطط " + schema + " والتطبيق بيفهم " + SCHEMA)

            val normalizer = fields["normalizer"] ?: ""
            val stemmer = fields["stemmer"] ?: ""
            val tokenizer = fields["tokenizer"] ?: ""
            if (normalizer != NORMALIZER || stemmer != STEMMER || tokenizer != TOKENIZER) {
                return Read(null, "الفهرس مبني بمعالجة نص مختلفة عن اللي التطبيق بيعرفها، والبحث هيجيب نتايج غلط")
            }

            val minNative = int(fields, "min_native") ?: 1
            if (minNative <= 0) return Read(null, "أقل نسخة تطبيق في البيان مش منطقية")

            val url = fields["url"]?.trim()
            val gzBytes = long(fields, "gz_bytes") ?: 0L
            val gzSha = fields["gz_sha256"]?.lowercase()

            if (url.isNullOrEmpty()) {
                // فهرس جوّه الـAPK: مش محتاجين بيانات التنزيل، ولو موجودة بنطنّشها.
                if (gzBytes != 0L || !gzSha.isNullOrEmpty()) {
                    return Read(null, "البيان فيه بيانات تنزيل من غير عنوان")
                }
            } else {
                if (!url.startsWith(urlPrefix)) return Read(null, "مصدر تنزيل الكتب في البيان مش مصدر معروف")
                if (gzBytes <= 0L || gzBytes > MAX_BYTES) return Read(null, "حجم ملف التنزيل في البيان مش منطقي")
                if (gzSha.isNullOrEmpty() || !HEX.matches(gzSha)) {
                    return Read(null, "بصمة ملف التنزيل في البيان ناقصة أو مش سليمة")
                }
            }

            return Read(
                SufiManifest(
                    format = format,
                    seq = seq,
                    dbName = dbName,
                    bytes = bytes,
                    sha256 = sha,
                    books = books,
                    passages = passages,
                    schema = schema,
                    normalizer = normalizer,
                    stemmer = stemmer,
                    tokenizer = tokenizer,
                    minNative = minNative,
                    built = fields["built"] ?: "",
                    url = if (url.isNullOrEmpty()) null else url,
                    gzBytes = gzBytes,
                    gzSha256 = if (gzSha.isNullOrEmpty()) null else gzSha
                ),
                ""
            )
        }

        /**
         * هل البيان ده ينفع مع نسخة التطبيق اللي شغالة؟
         * نسخة أحدث من min_native معناها الفهرس ده محتاج كود مش موجود هنا.
         */
        fun compatible(m: SufiManifest, versionCode: Long): String {
            if (versionCode > 0L && versionCode < m.minNative.toLong()) {
                return "الكتب دي محتاجة نسخة أحدث من نوفا (المطلوب " + m.minNative + "، واللي عندك " + versionCode + ")"
            }
            return ""
        }

        private fun int(f: Map<String, String>, key: String): Int? = f[key]?.toIntOrNull()

        private fun long(f: Map<String, String>, key: String): Long? = f[key]?.toLongOrNull()
    }

    /** نتيجة قراءة البيان: إما بيان، أو رسالة عربية بتشرح اللي ناقص. */
    data class Read(val manifest: SufiManifest?, val error: String) {
        val ok: Boolean get() = manifest != null
    }
}
