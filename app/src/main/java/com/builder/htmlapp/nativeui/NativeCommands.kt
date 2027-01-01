package com.builder.htmlapp.nativeui

/**
 * مطابقة الكلام للأدوات: «افتح واتساب» و«شغّل الفلاشة» و«فكرني بعد نص ساعة» لازم يوصلوا لأداة
 * من غير ما فا يعرف اسم أداة.
 *
 * القاعدة اللي بنمشي عليها: الكلام لازم يبقى **طلب فعل** — فعل أمر واضح + الهدف. سؤال نصيحة
 * («البطارية بتنزل، أعمل إيه؟») مابيتخطفش، والموديل هو اللي يرد.
 *
 * الملف ده من غير أندرويد: بيحوّل النص لأمر (اسم أداة + وسايط) وخلاص.
 */
object NativeCommands {

    /** أمر واحد: الأداة ووسايطها. */
    data class Cmd(val id: String, val args: Map<String, String>)

    /** كلمات مابتدلش على طلب فعل — لو موجودة، الكلام للموديل. */
    private val notACommand = listOf(
        "اعمل ايه", "ازاي", "ليه", "تنصحني", "انصحني", "بتنزل", "بيسخن", "بتخلص",
        "امتى احسن", "ايه رايك", "بتفكر", "فاكر ان", "هو ايه"
    )

    /** كلمات تمنع أي مطابقة (سؤال حقيقي عن حاجة تانية). */
    private val blocks = listOf("؟", "?")

    fun parse(text: String): Cmd? {
        val raw = text.trim()
        if (raw.isEmpty() || raw.length > 160) return null
        val t = NativeIntent.norm(raw)
        if (t.isEmpty()) return null
        /* سؤال نصيحة = للموديل، مش أداة. */
        if (notACommand.any { t.contains(it) }) return null

        /* فتح تطبيق: «افتح واتساب» / «شغّل يوتيوب» / «open whatsapp» */
        for (verb in listOf("افتح تطبيق ", "افتح ", "شغل تطبيق ", "open ")) {
            if (t.startsWith(verb)) {
                val what = raw.substring(raw.indexOf(verb.trim().split(" ").last()) + verb.trim().split(" ").last().length).trim()
                val name = clean(what)
                val notAnApp = listOf("لينك", "اللينك", "الرابط", "رابط", "صوره", "الصوره", "الكاميرا", "كاميرا")
                if (name.isNotEmpty() && !looksLikeUrl(name) && name !in notAnApp) {
                    return Cmd("open_app", mapOf("app" to name))
                }
            }
        }

        /* الفلاشة */
        if (t.contains(NativeIntent.norm("فلاشة")) || t.contains(NativeIntent.norm("كشاف"))) {
            val off = t.contains("طفي") || t.contains("اقفل") || t.contains("بطل") || t.contains("off")
            return Cmd("flashlight", mapOf("on" to if (off) "off" else "on"))
        }

        /* الموسيقى */
        if (t.contains(NativeIntent.norm("موسيقى")) || t.contains(NativeIntent.norm("أغنية"))) {
            if (t.contains("وقف") || t.contains("طفي") || t.contains("بطل") || t.contains("stop")) {
                return Cmd("stop_music", emptyMap())
            }
            for (verb in listOf("شغل ", "سمعني ", "play ")) {
                if (t.startsWith(verb)) {
                    var song = clean(raw.substring(verb.length))
                    for (lead in listOf("أغنية ", "اغنية ", "أغنيه ", "اغنيه ")) {
                        if (song.startsWith(lead)) song = song.substring(lead.length).trim()
                    }
                    if (song.isNotEmpty()) return Cmd("play_music", mapOf("query" to song))
                }
            }
        }

        /* سرعة الكلام */
        val rateWord = t.contains("سرع") || t.contains("بطي") || t.contains("ابطا") ||
            t.contains(NativeIntent.norm("سرعة")) || t.contains("شويه")
        val voiceWord = t.contains(NativeIntent.norm("صوت")) || t.contains(NativeIntent.norm("كلام")) ||
            t.contains(NativeIntent.norm("نطق"))
        if (rateWord && voiceWord) {
            val level = when {
                t.contains("اسرع") || t.contains("سرع") -> "أسرع"
                t.contains("ابطا") || t.contains("بطي") || t.contains("بطلي") -> "أبطأ"
                t.contains("عادي") || t.contains("طبيعي") -> "عادي"
                t.contains("شويه") -> "شوية"
                else -> return null
            }
            return Cmd("set_speech_rate", mapOf("level" to level))
        }

        /* الكاميرا */
        if (t.contains(NativeIntent.norm("صورة")) || t.contains(NativeIntent.norm("كاميرا")) || t.contains("صور")) {
            if (t.contains("اخر صوره") || t.contains("اخر صور")) return Cmd("last_photo", emptyMap())
            if (t.startsWith("صور") || t.contains("افتح الكاميرا") || t.contains("افتح كاميرا")) {
                return Cmd("take_photo", emptyMap())
            }
        }

        /* تذكير: «فكرني بعد ١٠ دقايق أشرب مياه» */
        reminder(raw, t)?.let { return it }

        /* ملاحظة */
        for (verb in listOf("سجل ملاحظه ", "احفظ ملاحظه ", "اكتب ملاحظه ", "خد ملاحظه ")) {
            if (t.startsWith(verb)) {
                val body = raw.substring(verb.length).trim()
                if (body.isNotEmpty()) return Cmd("save_note", mapOf("text" to body))
            }
        }

        /* افتكر / ابحث في المتسجل */
        for (verb in listOf("افتكر ", "فكرني ب ", "دوّر على ", "دور على ")) {
            if (t.startsWith(verb)) {
                val q = clean(raw.substring(verb.length))
                if (q.isNotEmpty()) return Cmd("recall", mapOf("query" to q))
            }
        }

        /* لينك */
        if (t.contains("لينك") || t.contains("http")) {
            val url = Regex("https?://[^\\s]+").find(raw)?.value
            if (url != null) return Cmd("open_link", mapOf("url" to url))
        }

        /* الصوت */
        if (t.contains("صوت") && (t.contains("خلي") || t.contains("ظبط") || t.contains("خفض") || t.contains("علي"))) {
            val n = Regex("\\d{1,2}").find(t)?.value?.toIntOrNull() ?: return null
            return Cmd("set_volume", mapOf("level" to n.toString()))
        }

        /* إشعار */
        if (t.startsWith("نبهني ") || t.startsWith("قولي ")) {
            val body = clean(raw.substringAfter(' '))
            if (body.isNotEmpty()) return Cmd("notify", mapOf("title" to "نوفا", "body" to body))
        }

        return null
    }

    /** تذكير بعد مدة: «فكرني بعد ١٠ دقايق …» / «بعد ساعتين …» / «بعد ٣٠ ثانية …». */
    private fun reminder(raw: String, t: String): Cmd? {
        if (!(t.contains("فكرني") || t.contains("ذكرني") || t.contains("منبه"))) return null
        if (!t.contains("بعد")) return null
        val seconds = duration(t) ?: return null
        val body = clean(raw.substringAfter("بعد").substringAfter(' ', ""))
        val title = body.ifEmpty { "تذكير" }
        return Cmd("schedule_reminder", mapOf("title" to title, "seconds" to seconds.toString()))
    }

    /** بيفهم «١٠ دقايق» · «نص ساعة» · «ساعتين» · «٣٠ ثانية» · «٥ دقايق». */
    fun duration(t: String): Long? {
        val digits = Regex("(\\d{1,3})\\s*(ثانيه|ثواني|دقيقه|دقايق|دقائق|ساعه|ساعات)")
            .find(t)?.let { m ->
                val n = m.groupValues[1].toLongOrNull() ?: return@let null
                when (m.groupValues[2]) {
                    "ثانيه", "ثواني" -> n
                    "ساعه", "ساعات" -> n * 3600
                    else -> n * 60
                }
            }
        if (digits != null) return digits
        return when {
            t.contains("نص ساعه") || t.contains("نصف ساعه") -> 1800L
            t.contains("ساعتين") -> 7200L
            t.contains("ساعه") -> 3600L
            t.contains("نص دقيقه") -> 30L
            else -> null
        }
    }

    private fun clean(s: String): String =
        s.trim().trim('،', '.', '!', '؟', '"', '\'').trim()

    private fun looksLikeUrl(s: String): Boolean =
        s.startsWith("http") || s.contains("://") || s.contains(".")
}
