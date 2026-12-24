package com.builder.htmlapp.engine

import java.io.File

/**
 * طابور دائم لأوامر تليجرام: الأمر بيتكتب على القرص قبل ما يتنفّذ، فلو العملية اتقتلت في النص
 * مفيش أمر بيضيع من غير أثر.
 *
 * ليه ده: `NovaTelegram.handleMessage` كان بينفّذ الأمر على طول. لو أندرويد قتل العملية والأمر
 * لسه بيتنفّذ، الأمر كان بيختفي من غير أي سجل — لا رد ولا أثر إنه كان موجود.
 *
 * الشكل: ملف سطر لكل حالة (إلحاق بس، مفيش إعادة كتابة ولا قص)، وآخر سطر لكل أمر هو حالته.
 * السطر: `state \t ts \t id \t base64(raw) \t base64(answer)`. الإلحاق فقط لأن إعادة كتابة
 * الملف هي بالظبط اللحظة اللي بيضيع فيها الأمر لو العملية اتقتلت في نصها.
 *
 * الحالات:
 *  - [QUEUED]: الأمر اتسجل ولسه ما بدأش. ده اللي بيتنفّذ بعد إعادة التشغيل.
 *  - [RUNNING]: بدأ. لو لقيناه في الملف بعد إعادة تشغيل، معناه العملية اتقتلت في النص:
 *    بيتحول لـ[INTERRUPTED] وبيتبلّغ عنه، ومش بيتنفّذ تاني (التنفيذ مرتين أخطر من البلاغ).
 *  - [DONE] / [FAILED] / [INTERRUPTED]: خالص، والجواب محفوظ معاه.
 */
class JobQueue(private val file: File) {

    companion object {
        const val QUEUED = "queued"
        const val RUNNING = "running"
        const val DONE = "done"
        const val FAILED = "failed"
        const val INTERRUPTED = "interrupted"
    }

    /** أمر واحد زي ما هو في الملف. */
    class Job(
        @JvmField val id: String,
        @JvmField val ts: Long,
        @JvmField val raw: String,
        @JvmField val state: String,
        @JvmField val answer: String
    )

    /** بيسجل أمر جديد كـ[QUEUED] قبل أي تنفيذ، وبيرجّع مُعرِّف. */
    fun append(raw: String, now: Long, id: String): String {
        write(id, now, raw, QUEUED, "")
        return id
    }

    fun markRunning(id: String, now: Long, raw: String) = write(id, now, raw, RUNNING, "")

    fun finish(id: String, now: Long, raw: String, answer: String, state: String) =
        write(id, now, raw, state, answer)

    /** آخر حالة لكل أمر، بترتيب أول ظهور. */
    fun all(): List<Job> {
        val last = LinkedHashMap<String, Job>()
        for (line in readLines()) {
            val j = parse(line) ?: continue
            last[j.id] = j
        }
        return last.values.toList()
    }

    /** الأوامر اللي محتاجة شغل: اللي لسه ما بدأش، واللي بدأ والعملية ماتت في نصه. */
    fun pending(): List<Job> = all().filter { it.state == QUEUED || it.state == RUNNING }

    fun state(id: String): String? = all().firstOrNull { it.id == id }?.state

    private fun write(id: String, now: Long, raw: String, state: String, answer: String) {
        file.parentFile?.mkdirs()
        val line = state + "\t" + now + "\t" + id + "\t" + escape(raw) + "\t" + escape(answer) + "\n"
        java.io.FileOutputStream(file, true).use { out ->
            out.write(line.toByteArray(Charsets.UTF_8))
            out.flush()
            try { out.fd.sync() } catch (t: Throwable) { /* مش كل الأجهزة بتسمح بـfsync */ }
        }
    }

    private fun readLines(): List<String> {
        if (!file.exists()) return emptyList()
        return try {
            file.readLines(Charsets.UTF_8).filter { it.isNotBlank() }
        } catch (t: Throwable) {
            emptyList()
        }
    }

    private fun parse(line: String): Job? {
        val parts = line.split('\t')
        if (parts.size < 5) return null
        return try {
            Job(parts[2], parts[1].toLong(), unescape(parts[3]), parts[0], unescape(parts[4]))
        } catch (t: Throwable) {
            null
        }
    }

    /* السطر مفصول بـtab، فالنص نفسه بيتحوّل لسطر واحد: الشرطة المائلة بتتكرر، وnewline/tab
       بيبقوا \n و\t. مفيش مكتبة ولا API مستوى معين: ده كود عادي بيتستى في JVM. */
    private fun escape(s: String): String {
        val b = StringBuilder(s.length + 16)
        for (c in s) {
            when (c) {
                '\\' -> b.append("\\\\")
                '\n' -> b.append("\\n")
                '\r' -> b.append("\\r")
                '\t' -> b.append("\\t")
                else -> b.append(c)
            }
        }
        return b.toString()
    }

    private fun unescape(s: String): String {
        val b = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    'n' -> { b.append('\n'); i += 2 }
                    'r' -> { b.append('\r'); i += 2 }
                    't' -> { b.append('\t'); i += 2 }
                    '\\' -> { b.append('\\'); i += 2 }
                    else -> { b.append(c); i += 1 }
                }
            } else { b.append(c); i += 1 }
        }
        return b.toString()
    }
}
