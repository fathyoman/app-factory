package com.builder.htmlapp.engine.queue

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.builder.htmlapp.engine.keys.KeystoreSecretBox
import com.builder.htmlapp.engine.keys.SharedPrefsRawPrefs
import com.builder.htmlapp.net.NovaNet

/**
 * الاقتران بدوسة واحدة، على أندرويد: بيطلب تذكرة، بيفتح تليجرام، وبيسأل لحد ما التوكن يوصل.
 *
 * فا مابيكتبش حاجة: بيدوس زرار في الإعدادات، تليجرام بيفتح على البوت، وهو بيدوس Start، والتطبيق
 * بياخد التوكن ويخزنه مشفّر.
 *
 * السؤال بيقف على: اتقرن، انتهت (410)، التوكن مش معروف (404)، أو هو ساب الشاشة ([cancel]).
 * والفشل المؤقت (شبكة) بيكمّل لحد [MAX_FAILURES] بعدين بيقف ويقول السبب — مفيش لف مالهوش آخر.
 */
object OneTapPairingAndroid {

    private const val TAG = "NovaPair"

    @Volatile
    private var thread: Thread? = null

    @Volatile
    private var running = false

    /** بيبدأ الاقتران. [onUpdate] بيتنادى من خيط الخلفية: الشاشة بتعمل runOnUiThread. */
    fun begin(ctx: Context, onUpdate: (String) -> Unit) {
        val app = ctx.applicationContext
        if (running) return
        if (NovaNet.isOffline(app)) {
            onUpdate("الوضع بدون نت شغال، والاقتران محتاج نت.")
            return
        }
        running = true
        val t = Thread({
            try {
                run(app, onUpdate)
            } catch (e: Throwable) {
                onUpdate("الاقتران وقف: " + (e.message ?: e.javaClass.simpleName))
            } finally {
                running = false
                thread = null
            }
        }, "nova-pair-one-tap")
        thread = t
        t.start()
    }

    /** الشاشة اتقفلت أو هو مشي: السؤال بيقف. */
    fun cancel() {
        running = false
        try { thread?.interrupt() } catch (_: Throwable) {}
        thread = null
    }

    fun busy(): Boolean = running

    private fun run(app: Context, onUpdate: (String) -> Unit) {
        val pairing = DevicePairing(
            SharedPrefsRawPrefs(app, DevicePairing.PREFS),
            KeystoreSecretBox(DevicePairing.ALIAS)
        ) { base, token -> CommandQueueClient(base, token, QueueHttp.transport()) }
        val base = pairing.baseUrl()
        val one = OneTapPairing(base, QueueHttp.transport())

        val started = one.start()
        if (started is OneTapPairing.Started.Failed) {
            onUpdate("مقدرتش أبدأ الاقتران: " + started.why)
            return
        }
        val ticket = (started as OneTapPairing.Started.Ok).ticket
        if (!openTelegram(app, ticket.deepLink)) {
            onUpdate("مقدرتش أفتح تليجرام. افتح البوت وابعت الكود بنفسك من «استخدم الكود».")
            return
        }
        onUpdate("فتحت تليجرام: دوس Start، وبعدها ارجع هنا — أنا بستنى.")

        val deadline = System.currentTimeMillis() + ticket.expiresIn * 1000L
        var failures = 0
        while (running && System.currentTimeMillis() < deadline) {
            val st = one.status(ticket.pairToken)
            when (st) {
                is OneTapPairing.Status.Bound -> {
                    if (pairing.storeToken(st.token)) {
                        onUpdate("اتقرن. الأوامر اللي بتبعتها في تليجرام هتتنفّذ هنا.")
                        CommandPollerAndroid.start(app)
                    } else {
                        onUpdate("التوكن وصل بس ماحفظش مشفّر — مش هحفظه باين. جرّب تاني.")
                    }
                    return
                }
                is OneTapPairing.Status.Expired -> {
                    onUpdate("التذكرة دي انتهت صلاحيتها (١٥ دقيقة). دوس الزرار تاني.")
                    return
                }
                is OneTapPairing.Status.Unknown -> {
                    onUpdate("البوت مش عارف التذكرة دي. دوس الزرار تاني.")
                    return
                }
                is OneTapPairing.Status.Pending -> {
                    failures = 0
                    Log.i(TAG, "لسه مستني")
                }
                is OneTapPairing.Status.Failed -> {
                    failures++
                    Log.i(TAG, "سؤال فشل: " + st.why)
                    if (failures >= MAX_FAILURES) {
                        onUpdate("بطلت أسأل: " + st.why)
                        return
                    }
                }
            }
            try {
                Thread.sleep(OneTapPairing.POLL_MS)
            } catch (e: InterruptedException) {
                return
            }
        }
        if (running) onUpdate("التذكرة انتهت وأنا بستنى. دوس الزرار تاني.")
    }

    private fun openTelegram(app: Context, link: String): Boolean {
        if (!OneTapPairing.isTelegramLink(link)) return false
        return try {
            val i = Intent(Intent.ACTION_VIEW, Uri.parse(link))
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            app.startActivity(i)
            true
        } catch (t: Throwable) {
            Log.i(TAG, "open: " + (t.message ?: t.javaClass.simpleName))
            false
        }
    }

    /** فشل شبكة ورا بعض: بعد ده بنقف ونقول السبب بدل ما نسأل للأبد. */
    private const val MAX_FAILURES = 15
}
