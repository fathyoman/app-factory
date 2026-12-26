package com.builder.htmlapp

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.DocumentsContract
import com.builder.htmlapp.engine.AppEntry
import com.builder.htmlapp.engine.ArabicParser
import com.builder.htmlapp.engine.Cmd
import com.builder.htmlapp.engine.IntentRouter
import com.builder.htmlapp.engine.Parsed
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Runs the deterministic Arabic command parser, then executes the matched command with
 * ordinary Android intents. No root, no accessibility, no model call. The LLM is only used
 * for text that nothing here matched, and a matched command is never passed on to it.
 */
object ArabicRouter {

    @Volatile private var apps: List<AppEntry> = emptyList()
    @Volatile private var appsAt: Long = 0L
    @Volatile private var refreshing = false
    @Volatile private var pending: Parsed? = null
    @Volatile private var pendingAt: Long = 0L
    /* A confirmation belongs to the request that produced it. A bare yes was accepted for any
       pending command for half a minute, so an "اه" meant for something else could send a message. */
    @Volatile private var pendingId: String = ""
    private var idSeq: Long = 0L
    private const val CONFIRM_MS = 10000L
    private const val APPS_TTL_MS = 5 * 60 * 1000L

    private fun loadApps(ctx: Context): List<AppEntry> {
        val pm = ctx.packageManager
        val main = Intent(Intent.ACTION_MAIN, null)
        main.addCategory(Intent.CATEGORY_LAUNCHER)
        val out = ArrayList<AppEntry>()
        for (ri in pm.queryIntentActivities(main, 0)) {
            out.add(AppEntry(ri.loadLabel(pm).toString(), ri.activityInfo.packageName))
        }
        return out
    }

    /** Call once at start-up (background thread): so the first command is not slowed by the app scan. */
    fun warm(ctx: Context) {
        val app = ctx.applicationContext
        Thread(Runnable {
            try { apps = loadApps(app); appsAt = System.currentTimeMillis() } catch (t: Throwable) { }
        }, "nova-apps-warm").start()
    }

    /** The launcher apps (label + package), for the chat tool that opens an app by its name. */
    fun appsFor(ctx: Context): List<AppEntry> = appList(ctx)

    private fun appList(ctx: Context): List<AppEntry> {
        val now = System.currentTimeMillis()
        if (apps.isEmpty()) {
            try { apps = loadApps(ctx); appsAt = now } catch (t: Throwable) { }
        } else if (now - appsAt > APPS_TTL_MS && !refreshing) {
            refreshing = true
            val app = ctx.applicationContext
            Thread(Runnable {
                try { apps = loadApps(app); appsAt = System.currentTimeMillis() } catch (t: Throwable) { }
                refreshing = false
            }, "nova-apps-refresh").start()
        }
        return apps
    }

    /** Returns JSON: {matched, reply, parseMs, execMs, kind}. */
    /* مفيش مسار من غير رقم: التأكيد لازم يحمل رقم السؤال اللي طلبه، وإلا ما ينفّذش حاجة. */
    fun handle(ctx: Context, text: String): String = handle(ctx, text, "")

    /** confirmId is the id this ask returned. An empty one can never confirm a pending command. */
    fun handle(ctx: Context, text: String, confirmId: String): String {
        val j = JSONObject()
        try {
            val t0 = System.nanoTime()
            // confirmation of a pending call / message
            val pend = pending
            if (pend != null) {
                if (System.currentTimeMillis() - pendingAt > CONFIRM_MS) {
                    pending = null
                } else if (confirmId.isEmpty() || confirmId != pendingId) {
                    /* بلا رقم، أو برقم سؤال تاني: دي مش تأكيد للأمر ده. بنلغيه ومش بننفّذ. */
                    pending = null
                } else if (ArabicParser.isYes(text)) {
                    pending = null
                    val t1 = System.nanoTime()
                    val reply = execute(ctx, pend.cmd)
                    return done(j, true, reply, (t1 - t0) / 1e6, (System.nanoTime() - t1) / 1e6, "confirm")
                } else if (ArabicParser.isNo(text)) {
                    pending = null
                    return done(j, true, "تمام، لغيت.", (System.nanoTime() - t0) / 1e6, 0.0, "cancel")
                } else {
                    pending = null
                }
            }
            /* الموديلات: «ظبطي الموديل» / «إيه أحسن موديل عندي» / «نزّلي أحسن موديل» / «حالة الموديل».
               الهوك هنا قبل الموزّع العادي، لأن «نزّلي موديل» كان بيتقري «تنزيل تطبيق» من بلاي ستور.
               أي جملة من غير كلمة «موديل» بترجع null، فباقي الأوامر زي ما هي. */
            val modelReply = com.builder.htmlapp.localbrain.ModelSelf.reply(ctx, text)
            if (modelReply != null) {
                return done(j, true, modelReply, (System.nanoTime() - t0) / 1e6, 0.0, "model")
            }
            val parsed = ArabicParser.parse(text, appList(ctx))
            val t1 = System.nanoTime()
            if (parsed == null) {
                /* جملة فيها أمرين: بتتقسم على حروف العطف وتتنفذ بالقواعد، بدل نداء سحابي كامل. */
                val parts = com.builder.htmlapp.engine.CompoundCommand.parts(text) {
                    ArabicParser.parse(it, appList(ctx)) != null
                }
                if (parts.size > 1) {
                    val replies = ArrayList<String>()
                    for (p in parts) {
                        val one = ArabicParser.parse(p, appList(ctx))
                        if (one == null || one.needsConfirm) { replies.clear(); break }
                        replies.add(execute(ctx, one.cmd))
                    }
                    if (replies.isNotEmpty()) {
                        return done(j, true, replies.joinToString("\n"), (t1 - t0) / 1e6,
                            (System.nanoTime() - t1) / 1e6, "compound")
                    }
                }
                return done(j, false, "", (t1 - t0) / 1e6, 0.0, "none")
            }
            if (parsed.needsConfirm) {
                pending = parsed
                pendingAt = System.currentTimeMillis()
                pendingId = "c" + (++idSeq)
                return done(j, true, parsed.ask + " (قول اه أو لا)", (t1 - t0) / 1e6, 0.0, "ask").replaceFirst("}", ",\"confirmId\":\"" + pendingId + "\"}")
            }
            val reply = execute(ctx, parsed.cmd)
            return done(j, true, reply, (t1 - t0) / 1e6, (System.nanoTime() - t1) / 1e6, parsed.cmd.javaClass.simpleName)
        } catch (e: Throwable) {
            return done(j, false, "", 0.0, 0.0, "error:" + e.javaClass.simpleName)
        }
    }

    private fun done(j: JSONObject, matched: Boolean, reply: String, parseMs: Double, execMs: Double, kind: String): String {
        j.put("matched", matched)
        j.put("reply", reply)
        j.put("parseMs", Math.round(parseMs * 100.0) / 100.0)
        j.put("execMs", Math.round(execMs * 100.0) / 100.0)
        j.put("kind", kind)
        return j.toString()
    }

    private fun start(ctx: Context, i: Intent): Boolean {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try { ctx.startActivity(i); true } catch (t: Throwable) { false }
    }

    private fun execute(ctx: Context, cmd: Cmd): String {
        return when (cmd) {
            is Cmd.OpenApp -> {
                /* البوابة الواحدة، مش startActivity مباشرة. */
                if (com.builder.htmlapp.engine.AppLaunchGate.launch(ctx, cmd.pkg)) "فتحت " + cmd.label
                else "معرفتش أفتح " + cmd.label + " (مش مسموح أو مش متثبت)"
            }
            is Cmd.OpenSettings -> {
                if (start(ctx, Intent(cmd.action))) "فتحت إعدادات " + cmd.label
                else if (start(ctx, Intent(android.provider.Settings.ACTION_SETTINGS))) "فتحت الإعدادات"
                else "معرفتش أفتح الإعدادات"
            }
            is Cmd.Flash -> flash(ctx, cmd.on)
            is Cmd.Volume -> volume(ctx, cmd)
            is Cmd.Call -> call(ctx, cmd)
            is Cmd.Sms -> sms(ctx, cmd)
            is Cmd.SetAlarm -> alarm(ctx, cmd)
            is Cmd.SetTimer -> timer(ctx, cmd)
            is Cmd.Url -> if (start(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(cmd.url)))) "فتحت " + cmd.url else "معرفتش أفتح اللينك"
            /* تعليم الأب (٢٦ ديسمبر): النص اللي في cmd.query مطبّع (ة→ه، أ→ا) فكان بيرجع مكسور.
               بنقول إن البحث فتح من غير ما نعيد نص المستخدم. */
            is Cmd.Search -> if (start(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(cmd.url)))) "فتحت البحث" else "معرفتش أفتح البحث"
            is Cmd.Folder -> folder(ctx, cmd)
            is Cmd.Install -> install(ctx, cmd)
            is Cmd.TellTime -> SimpleDateFormat("hh:mm a", Locale("ar")).format(Date())
            is Cmd.Reply -> cmd.text
            is Cmd.Refuse -> cmd.text
        }
    }

    private fun flash(ctx: Context, on: Boolean): String {
        return try {
            val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            var id: String? = null
            for (c in cm.cameraIdList) {
                val ch = cm.getCameraCharacteristics(c)
                val has = ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE)
                val facing = ch.get(CameraCharacteristics.LENS_FACING)
                if (has == true && facing == CameraCharacteristics.LENS_FACING_BACK) { id = c; break }
            }
            if (id == null) "مفيش فلاش في الموبايل ده"
            else { cm.setTorchMode(id, on); if (on) "ولعت الكشاف" else "طفيت الكشاف" }
        } catch (t: Throwable) {
            "معرفتش أتحكم في الكشاف (" + t.javaClass.simpleName + ")"
        }
    }

    private fun volume(ctx: Context, c: Cmd.Volume): String {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val st = AudioManager.STREAM_MUSIC
        val max = am.getStreamMaxVolume(st)
        return try {
            when (c.mode) {
                "up" -> { am.adjustStreamVolume(st, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI); "رفعت الصوت" }
                "down" -> { am.adjustStreamVolume(st, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI); "وطيت الصوت" }
                "mute" -> { am.adjustStreamVolume(st, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI); "كتمت الصوت" }
                "max" -> { am.setStreamVolume(st, max, AudioManager.FLAG_SHOW_UI); "الصوت على الآخر" }
                else -> {
                    val v = Math.round(max * c.level / 100.0).toInt()
                    am.setStreamVolume(st, v, AudioManager.FLAG_SHOW_UI)
                    "الصوت بقى " + c.level + " بالمية"
                }
            }
        } catch (t: Throwable) {
            "معرفتش أغير الصوت (" + t.javaClass.simpleName + ")"
        }
    }

    /* internal عشان الطبقة الصوتية تستخدم نفس البحث في جهات الاتصال بدل ما تبقى فيه نسختين. */
    internal fun findContact(ctx: Context, name: String): Pair<String, String>? {
        if (ctx.checkSelfPermission("android.permission.READ_CONTACTS") != PackageManager.PERMISSION_GRANTED) return null
        val want = IntentRouter.normalize(name)
        var best: Pair<String, String>? = null
        var bestRank = 0
        val cur = ctx.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
            null, null, null
        ) ?: return null
        try {
            while (cur.moveToNext()) {
                val dn = cur.getString(0) ?: continue
                val num = cur.getString(1) ?: continue
                val n = IntentRouter.normalize(dn)
                val rank = when {
                    n == want -> 3
                    n.startsWith(want) || n.split(" ").any { it == want } -> 2
                    n.contains(want) -> 1
                    else -> 0
                }
                if (rank > bestRank) { bestRank = rank; best = Pair(dn, num) }
            }
        } finally { cur.close() }
        return best
    }

    private fun call(ctx: Context, c: Cmd.Call): String {
        var number = c.target
        var who = c.target
        if (!c.isNumber) {
            if (ctx.checkSelfPermission("android.permission.READ_CONTACTS") != PackageManager.PERMISSION_GRANTED) {
                return "محتاج صلاحية جهات الاتصال عشان أدور على " + c.target
            }
            val f = findContact(ctx, c.target) ?: return "مش لاقي " + c.target + " في جهات الاتصال"
            who = f.first; number = f.second
        }
        // ACTION_DIAL opens the dialer with the number filled. Android needs CALL_PHONE to dial silently; Nova does not hold it on purpose.
        return if (start(ctx, Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number))))) "فتحت الطالب على " + who + ". دوس اتصال." else "معرفتش أفتح الطالب"
    }

    private fun sms(ctx: Context, c: Cmd.Sms): String {
        var number = c.target
        var who = c.target
        if (!c.isNumber) {
            if (ctx.checkSelfPermission("android.permission.READ_CONTACTS") != PackageManager.PERMISSION_GRANTED) {
                return "محتاج صلاحية جهات الاتصال عشان أدور على " + c.target
            }
            val f = findContact(ctx, c.target) ?: return "مش لاقي " + c.target + " في جهات الاتصال"
            who = f.first; number = f.second
        }
        val i = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(number)))
        if (c.body.isNotEmpty()) i.putExtra("sms_body", c.body)
        // The message is only composed. Sending stays a tap by the user (no SEND_SMS permission on purpose).
        return if (start(ctx, i)) "جهزت الرسالة لـ " + who + ". دوس إرسال." else "معرفتش أفتح الرسائل"
    }

    private fun alarm(ctx: Context, c: Cmd.SetAlarm): String {
        val i = Intent(AlarmClock.ACTION_SET_ALARM)
        i.putExtra(AlarmClock.EXTRA_HOUR, c.hour)
        i.putExtra(AlarmClock.EXTRA_MINUTES, c.minute)
        i.putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        val label = String.format(Locale.US, "%02d:%02d", c.hour, c.minute)
        if (start(ctx, i)) return "ظبطت المنبه على " + label
        val j = Intent(AlarmClock.ACTION_SET_ALARM)
        j.putExtra(AlarmClock.EXTRA_HOUR, c.hour)
        j.putExtra(AlarmClock.EXTRA_MINUTES, c.minute)
        return if (start(ctx, j)) "فتحت المنبه على " + label + ". دوس حفظ." else "معرفتش أفتح تطبيق الساعة"
    }

    private fun timer(ctx: Context, c: Cmd.SetTimer): String {
        val i = Intent(AlarmClock.ACTION_SET_TIMER)
        i.putExtra(AlarmClock.EXTRA_LENGTH, c.seconds)
        i.putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        val m = c.seconds / 60
        val s = c.seconds % 60
        val label = if (c.seconds >= 3600) (c.seconds / 3600).toString() + " ساعة " + ((c.seconds % 3600) / 60) + " دقيقة" else if (s == 0) m.toString() + " دقيقة" else c.seconds.toString() + " ثانية"
        if (start(ctx, i)) return "ظبطت تايمر " + label
        val j = Intent(AlarmClock.ACTION_SET_TIMER)
        j.putExtra(AlarmClock.EXTRA_LENGTH, c.seconds)
        return if (start(ctx, j)) "فتحت التايمر " + label + ". دوس ابدأ." else "معرفتش أفتح التايمر"
    }

    private fun folder(ctx: Context, c: Cmd.Folder): String {
        return try {
            val uri = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", c.docId)
            val i = Intent(Intent.ACTION_VIEW)
            i.setDataAndType(uri, "vnd.android.document/directory")
            if (start(ctx, i)) "فتحت فولدر " + c.label
            else if (c.docId == "primary:Download" && start(ctx, Intent("android.intent.action.VIEW_DOWNLOADS"))) "فتحت التنزيلات"
            else "معرفتش أفتح الفولدر ده. جرب من تطبيق الملفات."
        } catch (t: Throwable) {
            "معرفتش أفتح الفولدر (" + t.javaClass.simpleName + ")"
        }
    }

    private fun install(ctx: Context, c: Cmd.Install): String {
        val q = Uri.encode(c.query)
        if (start(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=$q&c=apps")))) return "فتحت بلاي ستور على " + c.query + ". دوس تثبيت، أندرويد مش بيسمح بتثبيت بصمت."
        if (start(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/search?q=$q&c=apps")))) return "فتحت بحث بلاي ستور على " + c.query + ". دوس تثبيت."
        return "معرفتش أفتح بلاي ستور"
    }
}
