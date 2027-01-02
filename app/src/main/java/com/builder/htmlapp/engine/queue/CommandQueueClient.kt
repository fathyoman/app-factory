package com.builder.htmlapp.engine.queue

import org.json.JSONObject

/**
 * عميل طابور أوامر تليجرام (Cloudflare) بالعقد اللي البوت بناه، حرف بحرف.
 *
 * كل الشبكة من برّه عبر [http]، فالعقد كله (الاقتران، السحب، البلاغ، الذاكرة المشتركة) بيتختبر
 * من غير شبكة ولا أندرويد. اللي هنا: الشكل والقواعد. اللي في [QueueHttp]: الاتصال.
 */
class CommandQueueClient(
    private val baseUrl: String,
    private val token: String,
    private val http: (method: String, url: String, body: String?) -> Pair<Int, String>
) {

    /** أمر واحد من الطابور. */
    data class Command(
        val id: Long,
        val text: String,
        val destructive: Boolean,
        val type: String,
        val query: String,
        val limit: Int,
        /** وسايط النوع المكتوب (زي set_setting: key/value، وrun_skill: id/args) زي ما البوت بعتها. */
        val args: Map<String, String> = emptyMap()
    )

    sealed class Pending {
        data class One(val command: Command) : Pending()
        object Empty : Pending()
        data class Unauthorized(val error: String) : Pending()
        data class Failed(val reason: String) : Pending()
    }

    sealed class Paired {
        data class Ok(val token: String) : Paired()
        data class Refused(val error: String) : Paired()
        data class Failed(val reason: String) : Paired()
    }

    /** ١) الاقتران: كود من تليجرام مقابل توكن الجهاز. */
    fun pair(code: String): Paired {
        val body = JSONObject().put("code", code.trim()).toString()
        val (status, text) = http("POST", url("/pair"), body)
        val o = parse(text) ?: return Paired.Failed("pair " + status)
        if (status == 200 && o.optBoolean("ok", false)) {
            val t = o.optString("token", "").trim()
            return if (t.isEmpty()) Paired.Failed("pair: مفيش توكن في الرد") else Paired.Ok(t)
        }
        if (status == 403) return Paired.Refused(o.optString("error", "bad_or_expired_code"))
        return Paired.Failed("pair " + status + ": " + o.optString("error", ""))
    }

    /** ٢) السحب: أمر واحد أو لا شيء. 403 = التوكن مرفوض، وده مش «مفيش أوامر». */
    fun pending(): Pending {
        val (status, text) = http("GET", url("/pending", "token=" + enc(token)), null)
        val o = parse(text)
        if (status == 403) return Pending.Unauthorized(o?.optString("error", "unauthorized") ?: "unauthorized")
        if (status != 200 || o == null) return Pending.Failed("pending " + status)
        if (!o.optBoolean("ok", false)) return Pending.Failed("pending: " + o.optString("error", "not ok"))
        val c = o.optJSONObject("command") ?: return Pending.Empty
        val cmd = parseCommand(c) ?: return Pending.Failed("pending: أمر من غير رقم أو نص")
        return Pending.One(cmd)
    }

    /** ٣) البلاغ. بيتبعت حتى لو التنفيذ فشل، وإلا الأمر بيفضل معلّق عند البوت. */
    fun result(id: Long, ok: Boolean, output: String): Boolean {
        val body = JSONObject()
            .put("token", token)
            .put("id", id)
            .put("ok", ok)
            .put("output", output.take(OUTPUT_CAP))
            .toString()
        val (status, text) = http("POST", url("/result"), body)
        return status == 200 && (parse(text)?.optBoolean("ok", false) ?: false)
    }

    /** ٤) الذاكرة المشتركة: كل دور في التطبيق بيتكتب عند البوت كمان. */
    fun appTurn(role: String, text: String): Boolean {
        if (role != "user" && role != "assistant") return false
        if (text.isBlank()) return false
        val body = JSONObject().put("token", token).put("role", role).put("text", text.take(TURN_CAP)).toString()
        val (status, resp) = http("POST", url("/app/turn"), body)
        return status == 200 && (parse(resp)?.optBoolean("ok", false) ?: false)
    }

    /** ٥) قراءة السياق المشترك. [limit] أقصاه ٦٠ زي العقد. */
    fun appContext(limit: Int = 24): String? {
        val n = limit.coerceIn(1, 60)
        val (status, text) = http("GET", url("/app/context", "token=" + enc(token) + "&limit=" + n), null)
        if (status != 200) return null
        val o = parse(text) ?: return null
        return if (o.optBoolean("ok", false)) text else null
    }

    /** ٦) الصوت اللي فا اختاره في تليجرام. التطبيق مابيفترضش صوت، بيسأل. */
    fun voiceCurrent(): String? {
        val (status, text) = http("GET", url("/voice/current", "token=" + enc(token)), null)
        if (status != 200) return null
        val o = parse(text) ?: return null
        return if (o.optBoolean("ok", false)) text else null
    }

    /** أمر مكتوب (زي search_books) جوه نص الأمر، أو null لو الأمر كلام حر. */
    fun typed(raw: String): JSONObject? = typedOf(raw)

    private fun url(path: String, query: String = ""): String {
        val base = baseUrl.trimEnd('/') + path
        return if (query.isEmpty()) base else base + "?" + query
    }

    private fun parse(text: String): JSONObject? = try {
        JSONObject(text)
    } catch (t: Throwable) {
        null
    }

    private fun enc(s: String): String = try {
        java.net.URLEncoder.encode(s, "UTF-8")
    } catch (t: Throwable) {
        s
    }

    companion object {
        /** العقد بيقص الرد عند ٣٠٠٠، فبنقص قبله. */
        const val OUTPUT_CAP = 3000
        const val TURN_CAP = 4000

        const val TYPE_SEARCH_BOOKS = "search_books"

        /**
         * أمر من جسم JSON — من `/pending` أو من إطار السوكت، بنفس القواعد عشان المسارين
         * مايفترقوش. النوع ممكن يكون جوّه `type` و`payload` (زي السوكت)، أو جوّه `text` نفسه
         * (زي /pending)، والاتنين بيتقروا.
         */
        fun parseCommand(c: JSONObject): Command? {
            val id = c.optLong("id", 0L)
            val raw = c.optString("text", "").trim()
            val payload = c.optJSONObject("payload")
            val explicit = c.optString("type", "").trim()
            val typed = if (explicit.isEmpty()) typedOf(raw) else null
            val type = explicit.ifEmpty { typed?.optString("type", "")?.trim().orEmpty() }
            val query = (payload?.optString("query", "") ?: typed?.optString("query", "") ?: "").trim()
            val limit = payload?.optInt("limit", 6) ?: typed?.optInt("limit", 6) ?: 6
            /* أمر بحث من غير نص: السؤال نفسه هو النص، وإلا البلاغ بيرجع فاضي. */
            val text = raw.ifEmpty { query }
            if (id <= 0L || text.isEmpty()) return null
            val args = LinkedHashMap<String, String>()
            if (payload != null) {
                for (k in payload.keys()) {
                    val v = payload.opt(k)
                    if (v != null && v != JSONObject.NULL) args[k] = v.toString()
                }
            }
            return Command(id, text, c.optBoolean("destructive", false), type, query, limit, args)
        }

        private fun typedOf(raw: String): JSONObject? {
            val t = raw.trim()
            if (!t.startsWith("{")) return null
            val o = try {
                JSONObject(t)
            } catch (e: Throwable) {
                null
            } ?: return null
            return if (o.optString("type", "").trim().isEmpty()) null else o
        }
    }
}

/**
 * تنفيذ أمر من الطابور في التطبيق.
 *
 * قواعد ثابتة:
 *  - `destructive` = true: **مايتنفّذش**. بيتعمل كارت موافقة، والبلاغ بيقول إنه محتاج تأكيد فا في
 *    التطبيق. رسالة تليجرام مش إذن لفعل مدمّر.
 *  - الأمر المكتوب `search_books` بيروح لنفس بحث الكتب اللي الشات بيستخدمه، فالجواب واحد من
 *    المكانين.
 *  - البلاغ بيتبعت في كل الحالات، بنجاح أو فشل.
 */
class CommandRunner(
    private val client: CommandQueueClient,
    private val now: () -> Long,
    private val confirmInApp: (CommandQueueClient.Command) -> Unit,
    private val searchBooks: (String, Int) -> NativeBookQueueAnswer,
    private val runFreeText: (String) -> NativeBookQueueAnswer,
    /** اللي اتنفّذ قبل كده. null = من غير منع تكرار (زي التستات القديمة). */
    private val ran: RanIds? = null,
    /** البلاغ: على السوكت لو مفتوح، وعلى /result لو لأ. null = /result على طول. */
    private val report: ((Long, Boolean, String) -> Boolean)? = null,
    /** إعدادات التطبيق ومهاراته. null = النسخة دي مابتعرّضهمش. */
    private val settings: SettingsPort? = null
) {

    /** اللي بيحصل في أمر واحد. [posted] = البلاغ اتبعت فعلًا. */
    data class Outcome(val ok: Boolean, val output: String, val posted: Boolean)

    /** نتيجة بحث الكتب بشكل مستقل عن الأندرويد. */
    data class NativeBookQueueAnswer(val ok: Boolean, val output: String)

    fun handle(c: CommandQueueClient.Command): Outcome {
        /* نفس الرقم وصل تاني؟ السيرفر بيعيد دفع أمر مابعترلوش نتيجة، فده مش خطأ — بس الأمر
           مايتنفّذش مرتين. بنبلّغ بنفس النتيجة اللي كان عليها، وإلا اللي فشل كان هيتبلّغ «نجح». */
        ran?.outcomeOf(c.id)?.let { before ->
            val text = if (before) "الأمر ده اتنفّذ قبل كده — مش هيتنفّذ تاني."
            else "الأمر ده اتجرّب قبل كده وفشل — مش هيتنفّذ تاني."
            return Outcome(before, text, post(c.id, before, text))
        }
        val (ok, text) = run(c)
        val posted = post(c.id, ok, text)
        ran?.mark(c.id, ok)
        return Outcome(ok, text, posted)
    }

    /** التنفيذ نفسه، من غير بلاغ. */
    private fun run(c: CommandQueueClient.Command): Pair<Boolean, String> {
        if (c.destructive) {
            try {
                confirmInApp(c)
            } catch (t: Throwable) {
            }
            val text = "الأمر ده محتاج تأكيدك في التطبيق — مافيش حاجة اتنفّذت من تليجرام."
            return false to text
        }
        if (settings != null) {
            when (c.type) {
                SettingsCommands.TYPE_GET_SETTINGS -> {
                    val out = SettingsCommands.getSettings(settings, pairingState(), replySource())
                    return out.ok to out.text
                }
                SettingsCommands.TYPE_SET_SETTING -> {
                    val out = SettingsCommands.setSetting(settings, c.args["key"] ?: "", c.args["value"] ?: "")
                    if (out.needsConfirm) {
                        /* اللي بيصرف أو بيمسح أو بيغيّر مصدر الرد: كارت على الموبايل، ومفيش كتابة. */
                        try {
                            confirmInApp(c)
                        } catch (t: Throwable) {
                        }
                    }
                    return out.ok to out.text
                }
                SettingsCommands.TYPE_GET_SKILLS -> {
                    val out = SettingsCommands.getSkills(settings)
                    return out.ok to out.text
                }
                SettingsCommands.TYPE_RUN_SKILL -> {
                    val id = c.args["skill"] ?: c.args["id"] ?: c.text
                    val out = SettingsCommands.runSkill(settings, id, c.args)
                    return out.ok to out.text
                }
            }
        }
        if (c.type == CommandQueueClient.TYPE_SEARCH_BOOKS) {
            val r = try {
                searchBooks(c.query, c.limit)
            } catch (t: Throwable) {
                NativeBookQueueAnswer(false, "البحث في الكتب وقع: " + t.javaClass.simpleName)
            }
            return r.ok to r.output
        }
        /* كلام حر أو نوع مش معروف: نفس مسار أدوات التطبيق. الأمر اللي محتاج موافقة بيرجّع
           ok=false ونص بيقول كده، فالبوت مايدّعيش إنه اتنفّذ. */
        val r = try {
            runFreeText(c.text)
        } catch (t: Throwable) {
            NativeBookQueueAnswer(false, "الأمر وقع قبل ما يخلص: " + t.javaClass.simpleName)
        }
        return r.ok to r.output
    }

    /** حالة الاقتران زي ما الشات والأمر بيشوفوها. */
    private fun pairingState(): String = try {
        if (settings?.pairing() == true) "مقرون" else "مش مقرون"
    } catch (t: Throwable) {
        "مش معروف"
    }

    /** الرد من البوت ولا من موديل التطبيق؟ */
    private fun replySource(): String = try {
        settings?.replySource() ?: "مش معروف"
    } catch (t: Throwable) {
        "مش معروف"
    }

    private fun post(id: Long, ok: Boolean, output: String): Boolean {
        val r = report ?: return client.result(id, ok, output)
        return try {
            r(id, ok, output)
        } catch (t: Throwable) {
            /* البلاغ على السوكت وقع: /result هو الشبكة التانية اللي بتوصل نفس الكلام. */
            client.result(id, ok, output)
        }
    }
}
