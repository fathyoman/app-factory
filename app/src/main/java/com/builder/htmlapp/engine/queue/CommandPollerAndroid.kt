package com.builder.htmlapp.engine.queue

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.builder.htmlapp.engine.SelfImage
import com.builder.htmlapp.engine.Persona
import com.builder.htmlapp.engine.keys.KeystoreSecretBox
import com.builder.htmlapp.engine.keys.SharedPrefsRawPrefs
import com.builder.htmlapp.nativeui.NativeAgent
import com.builder.htmlapp.nativeui.NativeBookSkills
import com.builder.htmlapp.nativeui.NativeBrain
import com.builder.htmlapp.nativeui.NativePrompt
import com.builder.htmlapp.net.NovaNet
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * طابور أوامر تليجرام على أندرويد: خيط واحد جوه خدمة «نوفا حية»، والسوكت هو المصدر.
 *
 * ليه جوه الخدمة الأمامية: الخدمة هي الحاجة الوحيدة اللي بتفضل حية لما التطبيق يتقفل، وعندها
 * الإشعار الدايم. خيط الطابور بيموت معاها، والخدمة بتبدأه تاني لما تقوم (وعند إعادة التشغيل من
 * الـBootReceiver). فالوعد اللي بيتقال لصاحبه: طالما «نوفا شغالة» في الإشعار، الأوامر بتوصل.
 *
 * البطارية: السوكت اتصال واحد وخيط واقف في قراءة، يعني صفر طلبات وهو ساكت. لما يقع، البولينج
 * بيشتغل بفاصل ٦٠ ثانية (١٤٤٠ طلب في اليوم) لحد ما يرجع.
 */
object CommandPollerAndroid {

    private const val TAG = "NovaQueue"
    private const val CHANNEL = "queue"
    private const val NOTIF_APPROVAL = 1301

    @Volatile
    private var thread: Thread? = null

    @Volatile
    private var source: SocketSource? = null

    @Volatile
    private var lastEvent: String = ""

    private fun pairing(ctx: Context): DevicePairing = DevicePairing(
        SharedPrefsRawPrefs(ctx, DevicePairing.PREFS),
        KeystoreSecretBox(DevicePairing.ALIAS),
        { base, token -> CommandQueueClient(base, token, QueueHttp.transport()) }
    )

    /** مقرون؟ الشاشة بتسأل قبل ما تختار بين «إقران» و«افصل». */
    fun isPaired(ctx: Context): Boolean = pairing(ctx.applicationContext).state().paired

    /** سطر واحد للشاشة: مقرون ولا لأ، والسوكت شغال ولا بنسأل، وآخر أمر. */
    fun statusLine(ctx: Context): String {
        val st = pairing(ctx.applicationContext).state()
        if (!st.paired) return "مش مقرون — " + st.why
        val net = source?.state ?: "واقف"
        val tail = if (lastEvent.isBlank()) "" else " · آخر حاجة: " + lastEvent
        return "مقرون · " + net + tail
    }

    /** اقتران: بيتحفظ مشفّر، وبعدها الطابور بيقوم لوحده. */
    fun pair(ctx: Context, code: String): String {
        val app = ctx.applicationContext
        val msg = pairing(app).pair(code)
        if (pairing(app).state().paired) {
            stop()
            start(app)
        }
        return msg
    }

    /** فصل: التوكن بيتمسح والخيط بيقف. */
    fun forget(ctx: Context): String {
        stop()
        return pairing(ctx.applicationContext).forget()
    }

    fun start(ctx: Context) {
        val app = ctx.applicationContext
        if (thread != null) return
        if (NovaNet.isOffline(app)) {
            lastEvent = "بدون نت، الطابور واقف"
            return
        }
        val p = pairing(app)
        val client = p.queueClient() ?: run {
            lastEvent = "مش مقرون"
            return
        }
        val socketUrl = p.socketUrl() ?: return
        val polling = PollingSource(client)
        val sock = SocketSource(
            open = { TlsWsLink(socketUrl) },
            client = client,
            fallback = polling,
            alive = { thread != null },
            log = { line -> Log.i(TAG, line) }
        )
        val runner = CommandRunner(
            client = client,
            now = { System.currentTimeMillis() },
            confirmInApp = { c -> notifyApproval(app, c) },
            searchBooks = { query, limit -> bookSearch(app, query, limit) },
            runFreeText = { raw -> freeText(app, raw) },
            ran = RanIds(PrefsRanStore(app)),
            report = { id, ok, out -> sock.report(id, ok, out) }
        )
        val loop = QueueLoop(
            source = sock,
            runner = runner,
            idleMs = QueueLoop.IDLE_MS,
            busyMs = QueueLoop.BUSY_MS,
            failedMs = QueueLoop.FAILED_MS,
            sleep = { ms -> try { Thread.sleep(ms) } catch (e: InterruptedException) { } },
            stillWanted = { thread != null },
            onEvent = { e -> lastEvent = e }
        )
        source = sock
        val t = Thread({
            try {
                loop.run()
            } catch (t: Throwable) {
                Log.i(TAG, "queue stopped: " + (t.message ?: t.javaClass.simpleName))
            } finally {
                thread = null
            }
        }, "nova-queue")
        thread = t
        t.start()
    }

    fun stop() {
        val t = thread
        thread = null
        try { source?.close() } catch (_: Throwable) {}
        source = null
        try { t?.interrupt() } catch (_: Throwable) {}
    }

    /** بحث الكتب بنفس المسار اللي الشات بيستخدمه: نفس الفهرس، ونفس صياغة الرد. */
    private fun bookSearch(app: Context, query: String, limit: Int): CommandRunner.NativeBookQueueAnswer {
        val r = NativeBookSkills.queueSearch(
            { q -> com.builder.htmlapp.brain.BrainAnswer.answer(app, q) },
            query,
            limit
        )
        return CommandRunner.NativeBookQueueAnswer(r.ok, r.output)
    }

    /**
     * الكلام الحر: نفس حلقة الوكيل اللي الشات بيستخدمها (الموديل بيختار الأدوات)، بنفس الشخصية.
     * النص اللي راجع هو ردها بالحرف — مفيش صياغة زيادة هنا.
     */
    private fun freeText(app: Context, raw: String): CommandRunner.NativeBookQueueAnswer {
        val system = try {
            NativePrompt.compose(Persona.block(), SelfImage.text(app))
        } catch (t: Throwable) {
            ""
        }
        val latch = CountDownLatch(1)
        var answer: NativeBrain.Answer? = null
        try {
            NativeAgent.reply(app, system, raw) { a ->
                answer = a
                latch.countDown()
            }
        } catch (t: Throwable) {
            return CommandRunner.NativeBookQueueAnswer(false, "الأمر مابُدِش: " + (t.message ?: t.javaClass.simpleName))
        }
        /* سقف الانتظار: أمر تليجرام مالوش يستنى للأبد، والرد المتأخر بيتكتب في اللوج بدل ما يضيع. */
        latch.await(FREE_TEXT_WAIT_S, TimeUnit.SECONDS)
        return when (val a = answer) {
            is NativeBrain.Answer.Ok ->
                if (a.text.isBlank()) CommandRunner.NativeBookQueueAnswer(false, "الرد رجع فاضي.")
                else CommandRunner.NativeBookQueueAnswer(true, a.text)
            is NativeBrain.Answer.Failed ->
                CommandRunner.NativeBookQueueAnswer(false, "مقدرتش أنفّذ: " + a.reason + " (" + a.kind + ")")
            null -> CommandRunner.NativeBookQueueAnswer(
                false,
                "الأمر أخد أكتر من " + FREE_TEXT_WAIT_S + " ثانية من غير رد — مافيش نتيجة أقولها."
            )
        }
    }

    /**
     * أمر مدمّر: إشعار، ومش بينفّذ. رسالة تليجرام مش إذن لفعل مدمّر، والقرار بيتاخد في التطبيق.
     */
    private fun notifyApproval(app: Context, c: CommandQueueClient.Command) {
        try {
            val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, "أوامر محتاجة تأكيد", NotificationManager.IMPORTANCE_DEFAULT)
                )
            }
            val open = app.packageManager.getLaunchIntentForPackage(app.packageName)
            val pi = if (open == null) null else PendingIntent.getActivity(
                app, 0, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(app, CHANNEL)
            else Notification.Builder(app)
            b.setContentTitle("أمر من تليجرام محتاج تأكيدك")
                .setContentText(c.text.take(120))
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setAutoCancel(true)
            if (pi != null) b.setContentIntent(pi)
            nm.notify(NOTIF_APPROVAL, b.build())
        } catch (t: Throwable) {
            /* الإشعار مش الطريق الوحيد: البلاغ نفسه بيقول للبوت إن الأمر محتاج تأكيد. */
        }
    }

    /** أرقام الأوامر اللي اتنفّذت: عشان إعادة التشغيل ماتبقاش سبب لتنفيذ أمر تاني. */
    private class PrefsRanStore(ctx: Context) : RanStore {
        private val prefs = ctx.applicationContext.getSharedPreferences(DevicePairing.PREFS, Context.MODE_PRIVATE)

        override fun load(): List<String> = try {
            prefs.getString(KEY_RAN, "")?.split(",")?.filter { it.isNotBlank() } ?: emptyList()
        } catch (t: Throwable) {
            emptyList()
        }

        override fun save(rows: List<String>) {
            try {
                prefs.edit().putString(KEY_RAN, rows.joinToString(",")).apply()
            } catch (t: Throwable) {
            }
        }

        private companion object {
            const val KEY_RAN = "ran"
        }
    }

    /** سقف انتظار الرد الحر. الموديل المحلي على الموبايل بياخد ثواني، مش دقايق. */
    private const val FREE_TEXT_WAIT_S = 120L
}
