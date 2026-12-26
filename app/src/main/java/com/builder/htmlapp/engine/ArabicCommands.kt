package com.builder.htmlapp.engine

import java.util.Calendar

/**
 * Deterministic Arabic command parser. It runs before any LLM call: no network, no model, no
 * Android classes, so it is fast and unit-testable. The LLM only sees text that returns null here,
 * and a matched command is never handed to the LLM.
 *
 * Money is refused (RiskGate). Calls and messages need one confirmation (RiskGate SEND).
 */
data class AppEntry(val label: String, val pkg: String)

sealed class Cmd {
    data class OpenApp(val label: String, val pkg: String) : Cmd()
    data class OpenSettings(val action: String, val label: String) : Cmd()
    data class Flash(val on: Boolean) : Cmd()
    data class Volume(val mode: String, val level: Int) : Cmd()
    data class Call(val target: String, val isNumber: Boolean) : Cmd()
    data class Sms(val target: String, val isNumber: Boolean, val body: String) : Cmd()
    data class SetAlarm(val hour: Int, val minute: Int) : Cmd()
    data class SetTimer(val seconds: Int) : Cmd()
    data class Url(val url: String) : Cmd()
    data class Search(val query: String, val url: String) : Cmd()
    data class Folder(val docId: String, val label: String) : Cmd()
    data class Install(val query: String) : Cmd()
    object TellTime : Cmd()
    data class Reply(val text: String) : Cmd()
    data class Refuse(val text: String) : Cmd()
}

data class Parsed(val cmd: Cmd, val needsConfirm: Boolean, val ask: String = "")

object ArabicParser {

    private fun n(s: String) = IntentRouter.normalize(s)
    private fun set(vararg w: String): Set<String> = w.map { n(it) }.toSet()

    private val fillerPrefix = set(
        "يا", "نوفا", "nova", "لو", "سمحت", "من", "فضلك", "ممكن", "عايز", "عاوز", "عايزه", "عاوزه", "محتاج",
        "انا", "ياريت", "تقدر", "تعمل", "لي", "لى", "يلا", "طب", "ايوه", "هات", "خليك", "please", "can", "you", "could", "عشان"
    )
    private val connectors = listOf(" ثم ", " بعدين ", " وبعدين ", " and ", " then ")

    private val openVerbs = set("افتح", "افتحلي", "افتحي", "فتح", "شغل", "شغلي", "شغللي", "روح", "وديني", "ادخل", "open", "launch", "start")
    private val onWords = set("ولع", "ولعلي", "شغل", "شغلي", "افتح", "نور", "انور", "اشعل", "on")
    private val offWords = set("اطفي", "اطفى", "طفي", "طفى", "اقفل", "اقفلي", "وقف", "off", "اغلق")
    private val flashWords = set("كشاف", "الكشاف", "فلاش", "الفلاش", "الفلاشلايت", "فلاشلايت", "flashlight", "torch", "الشعله", "الضوء", "الlight")
    private val volUp = set("ارفع", "علي", "عالي", "زود", "زوّد", "كبر", "اعلي", "up")
    private val volDown = set("وطي", "وطّي", "اخفض", "نزل", "قلل", "صغر", "down")
    private val muteWords = set("اكتم", "كتم", "صامت", "ساكت", "mute")
    /* أفعال ضبط الصوت: «خلي الصوت ٤٠» أمر واضح زي «ارفع الصوت». */
    private val setVerbs = set("خلي", "خلى", "حط", "خليه", "خليها")
    private val volWords = set("الصوت", "صوت", "volume", "الرنه", "الميديا")
    private val callVerbs = set("اتصل", "اتصلي", "كلم", "كلمني", "كلملي", "رن", "رنلي", "call", "dial")
    private val smsVerbs = set("ابعت", "ابعتلي", "ارسل", "ارسلي", "بعت", "send", "text")
    private val smsNouns = set("رساله", "رسايل", "رسالة", "sms", "مسج", "message")
    private val alarmWords = set("صحيني", "صحينى", "منبه", "المنبه", "نبهني", "نبهنى", "الارم", "alarm")
    private val timerWords = set("تايمر", "مؤقت", "مؤقتا", "المؤقت", "عداد", "timer", "العد")
    private val searchVerbs = set("ابحث", "دور", "دورلي", "سيرش", "search", "جوجل", "جوجلي", "google")
    private val installVerbs = set("نزل", "نزلي", "حمل", "حملي", "ثبت", "ثبتلي", "install", "download")
    private val folderWords = set("فولدر", "مجلد", "الفولدر", "المجلد", "folder", "دليل")
    private val settingsWords = set("اعدادات", "الاعدادات", "settings", "ضبط", "اعداد")
    private val timeWords = set("الساعه كام", "الوقت كام", "كام الساعه", "الوقت", "الساعه كام دلوقتي")

    private val settingsMap: List<Pair<Set<String>, Pair<String, String>>> = listOf(
        set("واي فاي", "الواي فاي", "وايفاي", "wifi", "wi-fi", "الوايفاي", "انترنت الواي فاي") to ("android.settings.WIFI_SETTINGS" to "الواي فاي"),
        set("بلوتوث", "البلوتوث", "بلو توث", "bluetooth") to ("android.settings.BLUETOOTH_SETTINGS" to "البلوتوث"),
        set("وضع الطيران", "الطيران", "طيران", "airplane") to ("android.settings.AIRPLANE_MODE_SETTINGS" to "وضع الطيران"),
        set("الموقع", "اللوكيشن", "لوكيشن", "gps", "location") to ("android.settings.LOCATION_SOURCE_SETTINGS" to "الموقع"),
        set("الشاشه", "السطوع", "الاضاءه", "brightness", "display") to ("android.settings.DISPLAY_SETTINGS" to "الشاشة"),
        set("البطاريه", "توفير الطاقه", "battery", "الباتري") to ("android.settings.BATTERY_SAVER_SETTINGS" to "البطارية"),
        set("التخزين", "المساحه", "storage") to ("android.settings.INTERNAL_STORAGE_SETTINGS" to "التخزين"),
        set("التطبيقات", "ادارة التطبيقات", "apps") to ("android.settings.APPLICATION_SETTINGS" to "التطبيقات"),
        set("امكانيه الوصول", "الوصول", "accessibility") to ("android.settings.ACCESSIBILITY_SETTINGS" to "إمكانية الوصول"),
        set("التاريخ", "التاريخ والوقت", "date") to ("android.settings.DATE_SETTINGS" to "التاريخ والوقت"),
        set("اللغه", "اللغات", "language") to ("android.settings.LOCALE_SETTINGS" to "اللغة"),
        set("البيانات", "داتا", "الداتا", "بيانات الموبايل", "الشبكه", "data") to ("android.settings.DATA_ROAMING_SETTINGS" to "بيانات الموبايل"),
        set("الهوتسبوت", "هوتسبوت", "نقطه الاتصال", "hotspot") to ("android.settings.WIRELESS_SETTINGS" to "الشبكات اللاسلكية"),
        set("nfc", "ان اف سي") to ("android.settings.NFC_SETTINGS" to "NFC"),
        set("الصوت", "اعدادات الصوت", "sound") to ("android.settings.SOUND_SETTINGS" to "الصوت")
    )

    private val folders: List<Pair<Set<String>, Pair<String, String>>> = listOf(
        set("التنزيلات", "الداونلود", "downloads", "download", "التحميلات", "تنزيلات") to ("primary:Download" to "التنزيلات"),
        set("الصور", "صور", "pictures", "الصور والفيديو") to ("primary:Pictures" to "الصور"),
        set("الكاميرا", "dcim", "camera") to ("primary:DCIM" to "الكاميرا"),
        set("المستندات", "الوثائق", "documents", "مستندات") to ("primary:Documents" to "المستندات"),
        set("الموسيقى", "الاغاني", "music", "اغاني") to ("primary:Music" to "الموسيقى"),
        set("الفيديوهات", "الافلام", "movies", "فيديو") to ("primary:Movies" to "الفيديوهات"),
        set("سكرين شوت", "لقطات الشاشه", "screenshots") to ("primary:Pictures/Screenshots" to "لقطات الشاشة"),
        set("الملفات", "الذاكره", "التخزين الداخلي", "files") to ("primary:" to "الذاكرة الداخلية")
    )

    private val appAlias: Map<String, List<String>> = mapOf(
        "واتساب" to listOf("whatsapp"), "واتس" to listOf("whatsapp"), "واتس اب" to listOf("whatsapp"),
        "يوتيوب" to listOf("youtube"), "كروم" to listOf("chrome"), "جيميل" to listOf("gmail"),
        "فيسبوك" to listOf("facebook"), "فيس بوك" to listOf("facebook"), "ماسنجر" to listOf("messenger"),
        "انستجرام" to listOf("instagram"), "انستا" to listOf("instagram"), "تيك توك" to listOf("tiktok"),
        "تليجرام" to listOf("telegram"), "تلجرام" to listOf("telegram"), "سناب" to listOf("snapchat"), "سناب شات" to listOf("snapchat"),
        "تويتر" to listOf("twitter", "x"), "نتفلكس" to listOf("netflix"), "سبوتيفاي" to listOf("spotify"),
        "الخرائط" to listOf("maps"), "خرائط" to listOf("maps"), "الكاميرا" to listOf("camera", "كاميرا"),
        "الصور" to listOf("photos", "gallery", "معرض"), "المعرض" to listOf("gallery", "photos"),
        "الحاسبه" to listOf("calculator", "حاسبه"), "الاله الحاسبه" to listOf("calculator"),
        "الساعه" to listOf("clock", "ساعه"), "التقويم" to listOf("calendar"),
        "الملفات" to listOf("files", "file manager"), "الرسايل" to listOf("messages", "messaging"), "الرسائل" to listOf("messages", "messaging"),
        "الهاتف" to listOf("phone", "dialer"), "جهات الاتصال" to listOf("contacts"), "الاسماء" to listOf("contacts"),
        "المتجر" to listOf("play store"), "بلاي ستور" to listOf("play store"), "جوجل بلاي" to listOf("play store"),
        "سلاك" to listOf("slack"), "زووم" to listOf("zoom"), "ديسكورد" to listOf("discord"), "درايف" to listOf("drive"),
        "الاعدادات" to listOf("settings"), "اعدادات" to listOf("settings")
    ).mapKeys { n(it.key) }

    private val numWords: Map<String, Int> = mapOf(
        "واحد" to 1, "واحده" to 1, "اتنين" to 2, "اثنين" to 2, "ثنتين" to 2, "تلاته" to 3, "ثلاثه" to 3, "اربعه" to 4, "خمسه" to 5,
        "سته" to 6, "سبعه" to 7, "تمانيه" to 8, "ثمانيه" to 8, "تسعه" to 9, "عشره" to 10, "احداشر" to 11, "حداشر" to 11,
        "اتناشر" to 12, "اثناعشر" to 12, "تلتاشر" to 13, "عشرين" to 20, "تلاتين" to 30, "ثلاثين" to 30, "اربعين" to 40,
        "خمسين" to 50, "ستين" to 60, "خمسطاشر" to 15, "ميه" to 100
    ).mapKeys { n(it.key) }

    private val amWords = set("صباحا", "الصبح", "صباح", "فجرا", "الفجر", "بدري")
    private val pmWords = set("مساء", "مساءا", "بالليل", "الليل", "العصر", "الضهر", "الظهر", "ظهرا", "المغرب", "العشا", "عشاء")

    fun num(tok: String): Int? {
        val t = n(tok)
        if (t.isEmpty()) return null
        if (t.all { it.isDigit() }) return t.toIntOrNull()
        val direct = numWords[t]
        if (direct != null) return direct
        if (t.startsWith("و") && t.length > 1) {
            val r = t.substring(1)
            if (r.all { it.isDigit() }) return r.toIntOrNull()
            return numWords[r]
        }
        return null
    }

    private val normMemo = java.util.concurrent.ConcurrentHashMap<String, String>()
    private fun normCached(s: String): String = normMemo.getOrPut(s) { n(s) }

    private fun tokens(s: String): List<String> = s.split(' ').filter { it.isNotEmpty() }

    private fun stripFillers(toks: List<String>): List<String> {
        var i = 0
        while (i < toks.size - 1 && toks[i] in fillerPrefix) i++
        return toks.drop(i)
    }

    private fun lev(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val c = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + c)
            }
            val t = prev; prev = cur; cur = t
        }
        return prev[b.length]
    }

    private fun sim(a: String, b: String): Double {
        val m = maxOf(a.length, b.length)
        if (m == 0) return 1.0
        return 1.0 - lev(a, b).toDouble() / m
    }

    /** Best installed app for a spoken name, or null. Score 0..1. */
    fun matchApp(spoken: String, apps: List<AppEntry>): AppEntry? {
        val q = n(spoken).removePrefix("ال").trim()
        if (q.isEmpty()) return null
        val cands = ArrayList<String>()
        cands.add(q)
        appAlias[n(spoken)]?.let { cands.addAll(it.map { s -> n(s) }) }
        appAlias["ال" + q]?.let { cands.addAll(it.map { s -> n(s) }) }
        appAlias[q]?.let { cands.addAll(it.map { s -> n(s) }) }
        var best: AppEntry? = null
        var bestScore = 0.0
        for (a in apps) {
            val label = normCached(a.label)
            val labelNo = label.removePrefix("ال")
            var s = 0.0
            for (c in cands) {
                val sc = when {
                    c == label || c == labelNo -> 1.0
                    labelNo.startsWith(c) && c.length >= 3 -> 0.92
                    c.length >= 3 && labelNo.contains(c) -> 0.85
                    c.length >= 4 && c.contains(labelNo) && labelNo.length >= 4 -> 0.8
                    c.length >= 4 && a.pkg.lowercase().contains(c.replace(" ", "")) -> 0.78
                    else -> {
                        val full = sim(c, labelNo)
                        var tokBest = 0.0
                        for (lt in tokens(labelNo)) tokBest = maxOf(tokBest, sim(c, lt) * 0.95)
                        maxOf(full, tokBest)
                    }
                }
                if (sc > s) s = sc
            }
            if (s > bestScore || (s == bestScore && best != null && a.label.length < best.label.length)) {
                bestScore = s; best = a
            }
        }
        return if (best != null && bestScore >= 0.74) best else null
    }

    /**
     * Up to [limit] installed apps whose label looks like [spoken], best first. The chat tool uses
     * this when [matchApp] is not sure: it is better to hand him three real names than to open the
     * wrong app or to claim nothing is installed.
     */
    fun appCandidates(spoken: String, apps: List<AppEntry>, limit: Int = 5): List<AppEntry> {
        val q = n(spoken).removePrefix("ال").trim()
        if (q.isEmpty()) return emptyList()
        val scored = ArrayList<Pair<AppEntry, Double>>()
        for (a in apps) {
            val label = normCached(a.label).removePrefix("ال")
            val sc = when {
                label == q -> 1.0
                label.startsWith(q) -> 0.9
                q.length >= 3 && label.contains(q) -> 0.8
                q.length >= 3 && a.pkg.lowercase().contains(q.replace(" ", "")) -> 0.7
                else -> sim(q, label) * 0.9
            }
            if (sc >= 0.5) scored.add(a to sc)
        }
        scored.sortByDescending { it.second }
        return scored.take(limit).map { it.first }
    }

    // ---------- time helpers ----------

    private fun resolveHour(h: Int, period: String, nowH: Int, nowM: Int, m: Int): Int {
        var hour = h
        if (hour > 23) return hour % 24
        if (period == "pm") { if (hour < 12) hour += 12 }
        else if (period == "am") { if (hour == 12) hour = 0 }
        else if (hour in 1..12) {
            val am = hour % 12
            val pm = am + 12
            val nowMin = nowH * 60 + nowM
            fun ahead(x: Int): Int { val d = x * 60 + m - nowMin; return if (d <= 0) d + 1440 else d }
            hour = if (ahead(am) <= ahead(pm)) am else pm
        }
        return hour
    }

    private fun periodOf(toks: List<String>): String {
        if (toks.any { it in amWords }) return "am"
        if (toks.any { it in pmWords }) return "pm"
        return ""
    }

    private fun parseClock(toks: List<String>, nowH: Int, nowM: Int): Pair<Int, Int>? {
        // "6:30" / "6.30" / "630" as one token
        for ((i, t) in toks.withIndex()) {
            val mt = Regex("^(\\d{1,2})[:.](\\d{2})$").find(t)
            if (mt != null) {
                val h = mt.groupValues[1].toInt(); val m = mt.groupValues[2].toInt()
                if (h > 23 || m > 59) return null
                return resolveHour(h, periodOf(toks), nowH, nowM, m) to m
            }
        }
        val idx = toks.indexOfFirst { it == n("الساعه") }
        val startFrom = if (idx >= 0) idx + 1 else 0
        for (i in startFrom until toks.size) {
            val h = num(toks[i]) ?: continue
            if (h !in 0..24) continue
            var m = 0
            var hour = h
            val rest = toks.drop(i + 1)
            val r0 = rest.getOrNull(0) ?: ""
            val r1 = rest.getOrNull(1) ?: ""
            when {
                r0 == n("ونص") || (r0 == "و" && r1 == n("نص")) || r0 == n("ونصف") -> m = 30
                r0 == n("وربع") || (r0 == "و" && r1 == n("ربع")) -> m = 15
                r0 == n("وتلت") || (r0 == "و" && r1 == n("تلت")) -> m = 20
                r0 == n("الا") && (r1 == n("ربع")) -> { m = 45; hour = h - 1 }
                r0 == n("الا") && (r1 == n("تلت")) -> { m = 40; hour = h - 1 }
                r0 == n("الا") && num(r1) != null -> { m = 60 - num(r1)!!; hour = h - 1 }
                r0.startsWith("و") && num(r0) != null -> m = num(r0)!!
                r0 == "و" && num(r1) != null -> m = num(r1)!!
            }
            if (m !in 0..59) return null
            if (hour < 0) hour = 23
            return resolveHour(hour, periodOf(toks), nowH, nowM, m) to m
        }
        return null
    }

    private fun parseDuration(toks: List<String>): Int? {
        var total = 0
        var found = false
        var i = 0
        while (i < toks.size) {
            val t = toks[i]
            val nextU = toks.getOrNull(i + 1) ?: ""
            fun unitSecs(u: String): Int? = when {
                u.startsWith(n("ثانيه")) || u.startsWith(n("ثواني")) || u.startsWith("ثان") || u == "sec" || u == "seconds" -> 1
                u.startsWith(n("دقيقه")) || u.startsWith(n("دقايق")) || u.startsWith(n("دقائق")) || u == "min" || u == "minutes" -> 60
                u.startsWith(n("ساعه")) || u.startsWith(n("ساعات")) || u == "hour" || u == "hours" -> 3600
                else -> null
            }
            if (t == n("نص") || t == n("نصف")) {
                val u = unitSecs(nextU)
                if (u != null && u >= 60) { total += u / 2; found = true; i += 2; continue }
            }
            if (t == n("ربع")) {
                val u = unitSecs(nextU)
                if (u != null && u >= 3600) { total += 900; found = true; i += 2; continue }
            }
            if (t == n("ساعتين")) { total += 7200; found = true; i++; continue }
            if (t == n("دقيقتين")) { total += 120; found = true; i++; continue }
            if (t == n("ثانيتين")) { total += 2; found = true; i++; continue }
            if (t == n("ساعه") || t == n("دقيقه") || t == n("ثانيه")) {
                val us = unitSecs(t)
                if (us != null) { total += us; found = true; i++; continue }
            }
            val v = num(t)
            if (v != null) {
                val u = unitSecs(nextU)
                if (u != null) { total += v * u; found = true; i += 2; continue }
            }
            if ((t == n("ونص") || t == n("ونصف")) && found) { total += if (total >= 3600) 1800 else 30; i++; continue }
            i++
        }
        return if (found && total > 0) total else null
    }

    private fun isUrlLike(s: String): String? {
        val x = s.trim()
        if (Regex("^https?://\\S+$").matches(x)) return x
        if (Regex("^(www\\.)?[a-z0-9][a-z0-9\\-]*(\\.[a-z0-9\\-]+)*\\.(com|net|org|io|gov|edu|app|dev|co|me|tv|eg|info|ai)(/\\S*)?$").matches(x.lowercase())) return "https://" + x
        return null
    }

    private fun digitsOnly(s: String): String = s.filter { it.isDigit() || it == '+' }

    private fun phoneNumber(toks: List<String>): String? {
        val joined = toks.joinToString("")
        val d = digitsOnly(joined)
        return if (d.filter { it.isDigit() }.length >= 5) d else null
    }

    private fun after(toks: List<String>, markers: Set<String>): List<String>? {
        val i = toks.indexOfFirst { it in markers }
        return if (i >= 0) toks.drop(i + 1) else null
    }

    private fun cleanName(toks: List<String>): String {
        val drop = set("ل", "الي", "لـ", "علي", "ب", "بـ", "ع", "علي", "رقم", "الاستاذ", "الاستاذه", "دكتور")
        var l = toks.filter { it !in drop }
        // glued prefix: "لاحمد" "باحمد" kept as is; strip one leading ل/ب if length > 3
        if (l.size == 1 && l[0].length > 3 && (l[0].startsWith("ل") || l[0].startsWith("ب"))) l = listOf(l[0].substring(1))
        return l.joinToString(" ")
    }

    // ---------- main ----------

    fun parse(text: String, apps: List<AppEntry>, nowH: Int = currentHour(), nowM: Int = currentMinute()): Parsed? {
        val t = n(text)
        if (t.isEmpty()) return null
        val padded = " $t "
        if (connectors.any { padded.contains(n(it).let { c -> " " + c.trim() + " " }) }) return null
        val toksAll = tokens(t)
        val toks = stripFillers(toksAll)
        if (toks.isEmpty()) return null
        val first = toks[0]
        val allVerbs = openVerbs + callVerbs + smsVerbs + searchVerbs + installVerbs
        if (toks.drop(1).any { it.length > 3 && it.startsWith("و") && it.substring(1) in allVerbs }) return null
        val joined = toks.joinToString(" ")

        var p: Parsed? = null

        // timer first: "تايمر 5 دقايق"
        if (toks.any { it in timerWords }) {
            val secs = parseDuration(toks)
            if (secs != null) p = Parsed(Cmd.SetTimer(secs), false)
        }
        // alarm
        if (p == null && toks.any { it in alarmWords }) {
            val clk = parseClock(toks, nowH, nowM)
            if (clk != null) p = Parsed(Cmd.SetAlarm(clk.first, clk.second), false)
        }
        // flashlight
        /* كان `toks.any` على الرسالة كلها: «الضوء ده بيوجع عيني» كان بيولّع الكشاف. دلوقتي لازم
           فعل أمر في أول الرسالة + كلمة الكشاف في أول كلمتين. أي شك ⇒ موديل. */
        val flashAt = toks.indexOfFirst { it in flashWords }
        val flashCmd = flashAt in 0..1 && toks.isNotEmpty() &&
            (toks[0] in offWords || toks[0] in onWords)
        if (p == null && flashCmd) {
            val off = toks[0] in offWords
            p = Parsed(Cmd.Flash(!off), false)
        }
        // volume
        /* نفس العيب: «سمعت صوت ٣ مرات» كان بيحط الصوت ٣٪. دلوقتي فعل أمر في الأول + «الصوت» في
           أول كلمتين، أو «الصوت <رقم>» في رسالة قصيرة. */
        val volAt = toks.indexOfFirst { it in volWords }
        val volCmd = toks.isNotEmpty() && !toks.any { it in settingsWords } && volAt >= 0 && (
            ((toks[0] in volUp || toks[0] in volDown || toks[0] in muteWords || toks[0] in setVerbs) && volAt <= 1) ||
                (volAt == 0 && toks.size <= 3))
        if (p == null && volCmd) {
            val lvl = toks.mapNotNull { if (it.all { c -> c.isDigit() } ) it.toIntOrNull() else null }.firstOrNull()
            p = when {
                toks.any { it in muteWords } -> Parsed(Cmd.Volume("mute", 0), false)
                lvl != null && lvl in 0..100 -> Parsed(Cmd.Volume("set", lvl), false)
                toks.any { it == n("اقصي") || it == n("ماكس") || it == "max" || it == n("اخره") } -> Parsed(Cmd.Volume("max", 100), false)
                toks.any { it in volDown } -> Parsed(Cmd.Volume("down", 0), false)
                toks.any { it in volUp } -> Parsed(Cmd.Volume("up", 0), false)
                else -> null
            }
        }
        // call
        if (p == null && first in callVerbs) {
            val rest = toks.drop(1)
            val num = phoneNumber(rest)
            if (num != null) p = Parsed(Cmd.Call(num, true), true, "هتصل بالرقم $num. أكد؟")
            else {
                val name = cleanName(rest)
                if (name.isNotEmpty()) p = Parsed(Cmd.Call(name, false), true, "هتصل بـ $name. أكد؟")
            }
        }
        // sms
        if (p == null && first in smsVerbs) {
            if (toks.any { it in smsNouns }) {
                val bodyMarkers = set("تقول", "بنص", "نصها", "بكلمه", "وقوله", "وقولو", "قوله", "مكتوب", "كلمه")
                val bi = toks.indexOfFirst { it in bodyMarkers }
                val head = if (bi >= 0) toks.take(bi) else toks
                val origToks = tokens(text.trim())
                val body = if (bi >= 0 && origToks.size >= toks.size - bi - 1) origToks.takeLast(toks.size - bi - 1).joinToString(" ") else ""
                val tgtToks = head.filter { it !in smsNouns && it !in smsVerbs }
                val num = phoneNumber(tgtToks)
                if (num != null) p = Parsed(Cmd.Sms(num, true, body), true, "هفتح رسالة لـ $num" + (if (body.isNotEmpty()) " بنص: $body" else "") + ". أكد؟")
                else {
                    val name = cleanName(tgtToks)
                    if (name.isNotEmpty()) p = Parsed(Cmd.Sms(name, false, body), true, "هفتح رسالة لـ $name" + (if (body.isNotEmpty()) " بنص: $body" else "") + ". أكد؟")
                }
            }
        }
        // search
        /* تعليم الأب (٢٦ ديسمبر): «دور» و«جوجل» كانوا في searchVerbs، فأي رسالة تبدأ بيهم كانت بتفتح
           جوجل وترد «بدور على <النص المطبّع>» — حتى «دور» لوحدها في كلام عادي. الأفعال دي بقت
           محتاجة صيغة أمر واضحة (دور على / دور لي / ابحث عن)، وأي شك ⇒ موديل. */
        val searchNeedsPrep = first == n("دور") || first == n("دورلي") || first == n("جوجل") ||
            first == n("جوجلي") || first == "google"
        val searchHasPrep = toks.size > 1 && (toks[1] == n("على") || toks[1] == n("علي") ||
            toks[1] == n("عن") || toks[1] == n("لي") || toks[1] == n("لى") || toks[1] == n("في"))
        if (p == null && first in searchVerbs && (!searchNeedsPrep || searchHasPrep)) {
            var rest = toks.drop(1)
            var site = ""
            if (rest.size >= 2 && (rest[0] == "في" || rest[0] == "علي" || rest[0] == "علي")) {
                if (rest[1] == n("يوتيوب") || rest[1] == "youtube") { site = "youtube"; rest = rest.drop(2) }
                else if (rest[1] == n("جوجل") || rest[1] == "google") { rest = rest.drop(2) }
            }
            if (rest.isNotEmpty() && (rest[0] == n("عن") || rest[0] == "عن")) rest = rest.drop(1)
            val q = rest.joinToString(" ")
            if (q.isNotEmpty()) {
                val enc = java.net.URLEncoder.encode(text.trim().let { orig ->
                    // keep the user's original spelling of the query words
                    val ot = tokens(orig)
                    ot.takeLast(rest.size).joinToString(" ")
                }, "UTF-8")
                val url = if (site == "youtube") "https://www.youtube.com/results?search_query=$enc" else "https://www.google.com/search?q=$enc"
                p = Parsed(Cmd.Search(q, url), false)
            }
        }
        // url
        if (p == null && first in openVerbs) {
            val rest = toks.drop(1).filter { it != n("موقع") && it != n("لينك") && it != n("رابط") && it != "علي" && it != "ع" }
            if (rest.size == 1) {
                val u = isUrlLike(rest[0])
                if (u != null) p = Parsed(Cmd.Url(u), false)
            }
        }
        // install
        if (p == null && first in installVerbs) {
            val rest = toks.drop(1).filter { it != n("تطبيق") && it != n("برنامج") && it != n("لعبه") && it != "app" }
            if (rest.isNotEmpty() && rest.size <= 4) {
                p = Parsed(Cmd.Install(rest.joinToString(" ")), false)
            }
        }
        // settings
        if (p == null && (first in settingsWords || first in openVerbs)) {
            val rest = toks.drop(1).filter { it !in settingsWords && it != "ال" && it != "علي" && it != "ع" }
            val rj = rest.joinToString(" ")
            if (first in settingsWords && rest.isEmpty()) {
                p = Parsed(Cmd.OpenSettings("android.settings.SETTINGS", "الإعدادات"), false)
            } else if (rj.isNotEmpty()) {
                for ((keys, v) in settingsMap) {
                    if (rj in keys || (n("ال") + rj) in keys) { p = Parsed(Cmd.OpenSettings(v.first, v.second), false); break }
                }
            }
        }
        // folder
        if (p == null && (first in openVerbs || first in folderWords)) {
            val hasFolderWord = toks.any { it in folderWords }
            val rest = toks.drop(1).filter { it !in folderWords && it != "علي" && it != "ع" }
            val rj = rest.joinToString(" ")
            if (hasFolderWord && rj.isNotEmpty()) {
                for ((keys, v) in folders) {
                    if (rj in keys || ("ال" + rj) in keys || rj.removePrefix("ال") in keys.map { it.removePrefix("ال") }) { p = Parsed(Cmd.Folder(v.first, v.second), false); break }
                }
                if (p == null) p = Parsed(Cmd.Reply("مقدرش أفتح فولدر بالاسم ده. أقدر أفتح: التنزيلات، الصور، الكاميرا، المستندات، الموسيقى، الفيديوهات، لقطات الشاشة، الذاكرة."), false)
            } else if (first in openVerbs && rj.isNotEmpty() && !hasFolderWord) {
                for ((keys, v) in folders) {
                    if (v.first != "primary:" && (rj in keys || ("ال" + rj) in keys) && matchApp(rj, apps) == null) { p = Parsed(Cmd.Folder(v.first, v.second), false); break }
                }
            }
        }
        // time
        if (p == null && joined in timeWords) {
            p = Parsed(Cmd.TellTime, false)
        }
        // open app
        if (p == null && first in openVerbs) {
            val rest = toks.drop(1).filter { it != n("تطبيق") && it != n("برنامج") && it != "app" && it != "علي" && it != "ع" && it != "لي" }
            if (rest.isNotEmpty() && rest.size <= 3) {
                val spoken = rest.joinToString(" ")
                val app = matchApp(spoken, apps)
                if (app != null) p = Parsed(Cmd.OpenApp(app.label, app.pkg), false)
                else if (first != n("شغل") && first != n("شغلي") && first != n("شغللي") && rest.size <= 2) {
                    p = Parsed(Cmd.Reply("مش لاقي تطبيق اسمه \"$spoken\" على الموبايل."), false)
                }
            }
        }

        if (p == null) return null
        // RiskGate: money is refused even when the sentence has a command shape.
        val risk = RiskGate.classify(text)
        if (risk == Risk.MONEY) return Parsed(Cmd.Refuse(RiskGate.MONEY_REFUSAL), false)
        return p
    }

    fun isYes(text: String): Boolean {
        val t = n(text)
        return t in set("اه", "ايوه", "ايوا", "اكد", "تمام", "نعم", "ماشي", "اوكي", "ok", "yes", "نفذ", "اكيد", "يلا", "اتصل", "ابعت")
    }

    fun isNo(text: String): Boolean {
        val t = n(text)
        return t in set("لا", "لأ", "الغي", "الغاء", "no", "cancel", "بلاش", "لا شكرا", "سيبك", "وقف")
    }

    private fun currentHour() = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    private fun currentMinute() = Calendar.getInstance().get(Calendar.MINUTE)
}
