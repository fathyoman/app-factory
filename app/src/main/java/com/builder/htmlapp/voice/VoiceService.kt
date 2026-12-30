package com.builder.htmlapp.voice

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import com.builder.htmlapp.ArabicRouter
import com.builder.htmlapp.MainActivity
import com.builder.htmlapp.engine.asr.MicOwner
import com.builder.htmlapp.engine.asr.NovaAsr
import com.builder.htmlapp.engine.wake.WakeTranscriber
import com.builder.htmlapp.share.AsrModelInstall
import com.builder.htmlapp.share.NawahAsr
import org.json.JSONObject

/**
 * نوفا سامعاك: خدمة أمامية بتخلي الميك مفتوح من غير كلمة تنبيه.
 *
 * الشكل: الميك بيتفتح، [WakeVad][com.builder.htmlapp.engine.wake.WakeVad] بيقول الكلام بدأ
 * وخلص، [NovaAsr] بيحوّله نص، [VoiceGate] بيقرر إذا كان الكلام ده يستاهل، الموزّع
 * ([ArabicRouter]) بيقول أمر معروف ولا لأ، و[VoiceDialog] بيدير سؤال التأكيد. اللي بيسمعه
 * فعلاً بيتنفّذ عبر نفس الطبقة اللي الشات بيستخدمها — مفيش نسخة تانية من الأوامر هنا.
 *
 * ثلاث قواعد بتخلي الخدمة ما تبقاش مصيبة:
 *  - الميك بيتاخد من [MicOwner] وبيرجع بعد كل جملة، فأي جلسة أو تسجيل تاني بياخده في أي وقت.
 *  - مفيش استماع وهي بتتكلم: التسجيل بيقف خالص وقت الرد، ومعه وضع الصوت بيتحول لمسار
 *    المكالمة (اللي فيه إلغاء صدى) عشان صوتها ما يرجعش أمر.
 *  - مفيش سكوت على كلام موجّه ليها (٢٦ ديسمبر): اللي مش متأكدين منه بيتقال تاني وبيتسأل عليه،
 *    واللي مش أمر معروف بيتقال لفتحي إنه مش مفهوم. اللي بيتسكت عليه بس هو اللي مش كلام أصلاً.
 *
 * أندرويد ١٤+: خدمة الميك ما تبدأش من البوت ولا من الخلفية. فبتُبدأ من التطبيق وهو مفتوح
 * (زرار في «تحكم نوفا» أو من الصفحة)، وبعد إعادة التشغيل بنحط إشعار دوسة واحدة يشغّلها.
 */
class VoiceService : Service() {

    companion object {
        const val PREFS = "nova_voice"
        const val KEY_ON = "on"
        const val ACTION_START = "nova.voice.START"
        const val ACTION_STOP = "nova.voice.STOP"

        private const val CHANNEL = "nova_voice"
        private const val NOTIF_ID = 1201

        /** رقم سؤال «سمعتك بتقول كذا، أيوه؟» — مختلف عن أسئلة الموزّع عشان ما يتلخبطوش. */
        private const val CONFIRM_HEARD = "voice.heard"
        private const val TOKEN = "voice-bg"

        /** الفاصل بين نهاية كلام نوفا وفتح الميك تاني، عشان آخر مقطع ما يتسمعش. */
        private const val GAP_MS = 350L

        /** كام مللي زيادة على مهلة السؤال لكل حرف: السؤال الطويل بياخد وقت أطول في النطق. */
        private const val ASK_PER_CHAR_MS = 60L

        /** لو محرك الصوت ما بلّغش إنه خلص، بنفكّ الاستماع بعد المدة دي. */
        private const val SPEAK_WATCHDOG_MS = 20000L

        /** رقم سؤال الواتساب. الموزّع مالوش فيه، والتنفيذ في [VoiceActions]. */
        private const val CONFIRM_WA = "wa"

        @JvmStatic
        fun prefs(c: Context): SharedPreferences = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        @JvmStatic
        fun isOn(c: Context): Boolean = prefs(c).getBoolean(KEY_ON, false)

        /**
         * إشارة «الخدمة بقت شغالة»، بدل ما اللي بينادي ينام ويعدّ نص ثانية.
         *
         * [arm] بتتصفّر قبل [start]، و[onStartCommand] بيرفعها لما الخدمة تبقى شغالة فعلًا.
         * اللي مستني بيتعلّق على الإشارة دي (أو على مهلته) مش على `Thread.sleep` في حلقة.
         */
        @Volatile private var onLatch = java.util.concurrent.CountDownLatch(1)

        @JvmStatic
        fun arm() { onLatch = java.util.concurrent.CountDownLatch(1) }

        @JvmStatic
        fun signalOn() { onLatch.countDown() }

        /** true لو الخدمة رفعت الإشارة في الوقت ده. */
        @JvmStatic
        fun awaitOn(ms: Long): Boolean = try {
            onLatch.await(ms, java.util.concurrent.TimeUnit.MILLISECONDS)
        } catch (t: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }

        /** تشغيل. لازم يتنادى والتطبيق في المقدمة (قاعدة أندرويد ١٤ على خدمة الميك). */
        @JvmStatic
        fun start(c: Context) {
            val i = Intent(c, VoiceService::class.java).setAction(ACTION_START)
            try {
                if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i)
            } catch (t: Throwable) {
                /* من الخلفية: أندرويد بيرفض. الإشعار بيقول لفتحي يدوس. */
                postTapToStart(c)
            }
        }

        @JvmStatic
        fun stop(c: Context) {
            prefs(c).edit().putBoolean(KEY_ON, false).apply()
            try { c.stopService(Intent(c, VoiceService::class.java)) } catch (t: Throwable) { }
        }

        /** بعد إعادة التشغيل: مينفعش نبدأ خدمة ميك، فبنحط دوسة واحدة. */
        @JvmStatic
        fun onBoot(c: Context) {
            if (!isOn(c)) return
            postTapToStart(c)
        }

        /** آخر فشل في الإشعارات، بيتعرض في الحالة عشان «الخدمة واقفة» تبقى ليها سبب. */
        @Volatile private var lastNotifError: String? = null

        private fun postTapToStart(c: Context) {
            try {
                val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                channel(c, nm)
                val open = PendingIntent.getActivity(
                    c, 11, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val n = Notification.Builder(c, CHANNEL)
                    .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                    .setContentTitle("نوفا واقفة")
                    .setContentText("دوس عشان أشغّل السماع الدايم تاني")
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build()
                nm.notify(NOTIF_ID + 1, n)
            } catch (t: Throwable) {
                lastNotifError = t.javaClass.simpleName + ": " + (t.message ?: "")
            }
        }

        private fun channel(c: Context, nm: NotificationManager) {
            if (Build.VERSION.SDK_INT < 26) return
            if (nm.getNotificationChannel(CHANNEL) != null) return
            val ch = NotificationChannel(CHANNEL, "السماع الدايم", NotificationManager.IMPORTANCE_LOW)
            ch.setShowBadge(false)
            nm.createNotificationChannel(ch)
        }

        /** اللي الصفحة وشاشة التحكم بيعرضوه. */
        @JvmStatic
        fun statusJson(c: Context): String {
            val o = JSONObject()
            try {
                o.put("on", isOn(c))
                o.put("mic", MicOwner.snapshot())
                o.put("model", NovaAsr.ready())
                o.put("permission", c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
                /* عشان الشاشة تقدر تقول «الإشعارات مقفولة» بدل ما تفترض إن الخدمة مش شغالة. */
                o.put("notif", Build.VERSION.SDK_INT < 33 || c.checkSelfPermission("android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED)
                lastNotifError?.let { o.put("notifError", it) }
            } catch (t: Throwable) { }
            return o.toString()
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private val mic = VoiceMic()
    private val dialog = VoiceDialog()
    private val speaker by lazy { VoiceSpeaker(this) }

    @Volatile private var running = false
    @Volatile private var speaking = false
    @Volatile private var lastActionAt = 0L
    @Volatile private var lastSpoken = ""
    @Volatile private var lastSpokenAt = 0L
    @Volatile private var lastHeard = ""
    /** Which reply owns the audio mode and the speaking flag; an older reply's watchdog is ignored. */
    private var speakGen = 0
    @Volatile private var pendingWa: VoiceWhatsApp.Match? = null

    /** نوفا سألت «أومال إيه؟» ومستنية التصحيح. */
    @Volatile private var awaitingCorrection = false

    /** اللي سمعناه واحنا مش متأكدين، مستني «أيوه» من فتحي. */
    @Volatile private var pendingHeard: String? = null
    private var loop: Thread? = null
    private var audioModeBefore = AudioManager.MODE_INVALID
    /** Whether the loudspeaker was ours to change, and what it was before we touched it. */
    private var speakerTouched = false
    private var speakerBefore = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        speaker.init()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent != null && ACTION_STOP == intent.action) {
            prefs().edit().putBoolean(KEY_ON, false).apply()
            shutdown()
            return START_NOT_STICKY
        }
        prefs().edit().putBoolean(KEY_ON, true).apply()
        /* الإذن الأول، والنوع بعده. على أندرويد ١٤، startForeground بنوع microphone من غير
           RECORD_AUDIO بيرمي SecurityException وبيقتل الخدمة قبل ما حد يعرف السبب. */
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            /* من غير إذن مفيش سماع. START_STICKY هنا كان بيرجّع الخدمة كل شوية فتطلع إشعار
               جديد كل ٤ ثواني من غير أي فايدة، والعلامة كانت بتفضل «شغالة» وهي مش شغالة. */
            note("محتاج إذن المايك عشان أسمعك")
            prefs().edit().putBoolean(KEY_ON, false).apply()
            main.postDelayed({ shutdown() }, 4000)
            return START_NOT_STICKY
        }
        val refused = foreground()
        if (refused != null) {
            /* أندرويد رفض خدمة ميك من غير واجهة: بنقول السبب وبنقول لفتحي يدوس. */
            note(refused)
            postTapToStart(this)
            shutdown()
            return START_NOT_STICKY
        }
        startLoop()
        /* الإشارة بعد ما الخدمة بقت شغالة فعلًا، مش بعد ما النداء رجع. */
        signalOn()
        return START_STICKY
    }

    /** null معناها «اشتغلت»؛ أي حاجة تانية هي سبب الرفض، وبيتنطق ويتكتب في الإشعار. */
    private fun foreground(): String? {
        val n = notification("سامعاك")
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIF_ID, n)
            }
            return null
        } catch (e: SecurityException) {
            "محتاج إذن المايك عشان أسمعك"
        } catch (t: Throwable) {
            when (t.javaClass.simpleName) {
                "ForegroundServiceStartNotAllowedException" ->
                    "أندرويد رفض يشغّلني في الخلفية — دوس على الإشعار"
                else -> "مش قادر أشتغل في الخلفية: " + (t.message ?: t.javaClass.simpleName)
            }
        }
    }

    private fun startLoop() {
        if (running) return
        running = true
        /* How another path ends this capture instead of waiting out its own timeout. The loop sits
           inside a read for up to a whole waiting window (WakeVad.START_MS), and while it does, every
           other caller - the chat mic, a dictation, a live session - spent its whole timeout and was
           told "the microphone is busy" (30 December). The recorder is still freed by the loop. */
        MicOwner.onStopRequested(TOKEN) { mic.stop() }
        val t = Thread({ loop() }, "nova-voice")
        loop = t
        t.start()
    }

    /**
     * محرك السمع: التنزيل والتجهيز. بتتنادى قبل الحلقة وكل دورة وهي مش جاهزة، عشان لو النت رجع
     * أو المساحة فضيت الخدمة ترجع تسمع لوحدها بدل ما تقعد ميتة.
     */
    private fun ensureModel() {
        if (NovaAsr.ready()) return
        try {
            note("بجهز السمع…")
            NovaAsr.ensureModel(
                { p -> note("بنزّل موديل السمع " + p + "%") },
                { st -> note(if (NovaAsr.ready()) "سامعاك" else "موديل السمع مش جاهز: " + st) }
            )
        } catch (t: Throwable) {
            note("محرك السمع مش قايم: " + (t.message ?: t.javaClass.simpleName))
        }
    }

    private fun loop() {
        try {
            NovaAsr.init(AsrModelInstall(this), NawahAsr(this, NawahAsr.defaultDir(this)))
        } catch (t: Throwable) {
            note("محرك السمع مش قايم")
        }
        ensureModel()
        while (running) {
            /* من غير موديل مفيش تفريغ: الميك يتفتح على الفاضي وكل جملة تتبلع. فبنفحص كل دورة،
               وبنحاول التنزيل تاني (شبكة رجعت / مساحة فضيت) بدل ما نقعد ساكتين. */
            if (!NovaAsr.ready()) {
                ensureModel()
                sleep(5000)
                continue
            }
            if (speaking) { sleep(120); continue }
            /* مكالمة شغالة: الميك مش بتاعنا، وكلام المكالمة مش أوامر. بنسيبها لحد ما تخلص. */
            if (inCall()) { sleep(400); continue }
            if (!MicOwner.isFree()) { sleep(250); continue }
            if (!MicOwner.acquire(TOKEN, MicOwner.State.WAKE_LISTENING, Thread.currentThread(), 600)) {
                sleep(400)
                continue
            }
            val pcm = try {
                mic.reset()
                mic.readUtterance()
            } catch (t: Throwable) {
                /* الميك نفسه بيسجّل سببه؛ هنا بنوصّله للمستخدم بدل ما نبلعه. */
                note("الميك: " + (mic.lastError ?: t.javaClass.simpleName))
                null
            } finally {
                MicOwner.release(TOKEN, "voice-utterance")
            }
            if (pcm == null || pcm.isEmpty()) continue
            try {
                handle(pcm)
            } catch (t: Throwable) {
                note("حصلت مشكلة: " + (t.message ?: t.javaClass.simpleName))
            }
        }
    }

    /** جملة واحدة من الميك لحد التنفيذ. */
    private fun handle(pcm: ByteArray) {
        if (!NovaAsr.ready()) return
        val samples = VoiceAgc.normalize(WakeTranscriber.toShorts(pcm))
        val t = NovaAsr.transcribe(samples, VoiceMic.RATE) ?: run {
            /* الميك سمع حاجة بس الموديل ما طلّعش نص. السكوت هنا كان هو العيب: بنقول سمعنا
               حاجة وما فهمناهاش، وبنطلب الإعادة بدل ما نبلعها. */
            speak("سمعت صوت بس ما فهمتوش. قولها تاني.")
            return
        }
        val ms = (pcm.size / 2) * 1000L / VoiceMic.RATE
        val now = System.currentTimeMillis()
        val d = VoiceGate.decide(t.text, t.confidence, ms, now, lastActionAt, lastSpoken, lastSpokenAt)
        when (d) {
            is VoiceGate.Decision.Drop -> return
            is VoiceGate.Decision.Ask -> {
                /* مش متأكدين من التفاصيل: بنقول اللي سمعناه ونسأل، ولو قال أيوه بنمشيه على نفس
                   مسار الأمر. الشك بقى سؤال، مش سكوت. */
                pendingHeard = d.text
                val q = "سمعتك بتقول «" + d.text + "»، أيوة؟"
                askAfter(q, CONFIRM_HEARD)
                return
            }
            is VoiceGate.Decision.Heard -> Unit
        }
        val text = d.text
        lastHeard = text
        /* لو نوفا لسه سائلة «أومال إيه؟»، الجملة اللي بعدها هي التصحيح نفسه، مش أمر جديد. */
        if (awaitingCorrection) {
            awaitingCorrection = false
            lastActionAt = System.currentTimeMillis()
            route(text)
            return
        }
        when (val act = dialog.consider(text, true, now)) {
            is VoiceDialog.Act.Answer -> {
                if (!act.yes) {
                    pendingWa = null
                    pendingHeard = null
                    speak("تمام، لغيت.")
                    return
                }
                val heard = pendingHeard
                if (act.confirmId == CONFIRM_HEARD && heard != null) {
                    pendingHeard = null
                    lastActionAt = System.currentTimeMillis()
                    route(heard)
                    return
                }
                val wa = pendingWa
                if (act.confirmId == CONFIRM_WA && wa != null) {
                    pendingWa = null
                    lastActionAt = System.currentTimeMillis()
                    speak(VoiceActions.whatsapp(this, wa))
                    return
                }
                val reply = ArabicRouter.handle(this, "أيوه", act.confirmId)
                lastActionAt = System.currentTimeMillis()
                speak(VoiceAsk.done(JSONObject(reply).optString("reply")))
            }
            is VoiceDialog.Act.Handle -> route(act.text)
            else -> { }
        }
    }

    /** كلام عدّى البوابة: واتساب، وإلا الموزّع. */
    private fun route(text: String) {
        /* قبل أي أمر: هو ده تصحيح للي فات؟ «لأ مش ده» مش أمر، و«قصدي كذا» هو الأمر الصح. */
        val recent = lastActionAt > 0 && System.currentTimeMillis() - lastActionAt < VoiceFollowUp.WINDOW_MS
        when (val f = VoiceFollowUp.read(text, recent)) {
            is VoiceFollowUp.Action.AskWhat -> {
                awaitingCorrection = true
                speak(VoiceFollowUp.askWhat())
                return
            }
            is VoiceFollowUp.Action.Corrected -> {
                awaitingCorrection = false
                route(f.text)
                return
            }
            is VoiceFollowUp.Action.Fresh -> Unit
        }
        val wa = VoiceWhatsApp.match(text)
        if (wa != null) {
            pendingWa = wa
            val q = VoiceAsk.whatsapp(wa.target, wa.body)
            askAfter(q, CONFIRM_WA)
            return
        }
        val j = JSONObject(ArabicRouter.handle(this, text, ""))
        if (!j.optBoolean("matched")) {
            /* الكلام عدّى البوابة بس الموزّع ما عرفوش. كان بيسكت، وده اللي فتحي شتم عليه:
               بنقول اللي سمعناه ونطلب إعادة. */
            speak("سمعتك بتقول «" + text + "» — مش فاهم أوامر فيها. قولها تاني.")
            return
        }
        val reply = j.optString("reply")
        if (j.optString("kind") == "ask") {
            val id = j.optString("confirmId")
            val q = VoiceAsk.question(reply)
            askAfter(q, id)
            return
        }
        lastActionAt = System.currentTimeMillis()
        speak(VoiceAsk.done(reply))
    }

    /**
     * تسأل [question] وتفتح سؤال التأكيد [id] بعد ما الكلام يخلص — وليس قبله. المهلة بتزيد
     * مع طول السؤال ([ASK_PER_CHAR_MS] للحرف)، عشان سؤال طويل ما يخلصش قبل ما فتحي يرد.
     */
    private fun askAfter(question: String, id: String) {
        speak(question) {
            val timeout = VoiceDialog.TIMEOUT_MS + question.length * ASK_PER_CHAR_MS
            dialog.asked(question, id, System.currentTimeMillis(), timeout)
        }
    }

    private fun speak(text: String, onDone: (() -> Unit)? = null) {
        val s = text.trim()
        if (s.isEmpty()) {
            onDone?.invoke()
            return
        }
        lastSpoken = s
        lastSpokenAt = System.currentTimeMillis()
        speaking = true
        enterCallAudio()
        note(s)
        /* The reply that owns the mode and the flag. The watchdog of an older reply used to fire in
           the middle of a newer one, clear `speaking` and put the audio mode back: the loop then
           opened the microphone while Nova was still talking, and she answered her own voice. */
        val g = ++speakGen
        speaker.speak(s) {
            main.postDelayed({
                if (g != speakGen) { return@postDelayed }
                leaveCallAudio()
                speaking = false
                onDone?.invoke()
            }, GAP_MS)
        }
        main.postDelayed({
            if (g != speakGen) { return@postDelayed }
            if (speaking) {
                leaveCallAudio()
                speaking = false
            }
        }, SPEAK_WATCHDOG_MS)
    }

    /* وضع المكالمة بيشغّل مسار الصوت اللي فيه إلغاء صدى، فصوت نوفا نفسه ما يرجعش في الميك. */

    /**
     * فيه مكالمة حقيقية شغالة؟ بنعرفها من وضع الصوت: النظام بيحط MODE_IN_CALL للمكالمات،
     * و MODE_IN_COMMUNICATION لما إحنا بنتكلم. فحالتنا مش مكالمة، وأي حاجة تانية بتبقى مكالمة.
     */
    private fun inCall(): Boolean = try {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        when (am.mode) {
            /* مكالمة تليفون. */
            AudioManager.MODE_IN_CALL, AudioManager.MODE_RINGTONE -> true
            /*
             * مكالمات واتساب وتيليجرام بتحط MODE_IN_COMMUNICATION مش MODE_IN_CALL، فكانت
             * بتعدّي. بس إحنا كمان بنحط نفس الوضع وقت ما نوفا بتتكلم ([enterCallAudio])،
             * وعشان كده [speaking] بيتفحص قبلنا — لو إحنا اللي بنتكلم، دي مش مكالمة حد تاني.
             */
            AudioManager.MODE_IN_COMMUNICATION -> !speaking
            else -> false
        }
    } catch (t: Throwable) {
        false
    }

    private fun enterCallAudio() {
        try {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (am.mode == AudioManager.MODE_IN_CALL) return
            if (audioModeBefore == AudioManager.MODE_INVALID) audioModeBefore = am.mode
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            /* Call audio plays into the earpiece. Nothing here turned the loudspeaker on, so the
               answer was spoken into his ear at earpiece level and he heard nothing while the log
               said the reply had started (30 December). The mode stays for echo cancellation; the
               output goes to the loudspeaker, and both are put back afterwards. */
            if (!speakerTouched) {
                speakerBefore = try { am.isSpeakerphoneOn } catch (t: Throwable) { false }
                speakerTouched = true
            }
            am.isSpeakerphoneOn = true
        } catch (t: Throwable) { }
    }

    private fun leaveCallAudio() {
        try {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (am.mode == AudioManager.MODE_IN_CALL) return
            if (speakerTouched) {
                try { am.isSpeakerphoneOn = speakerBefore } catch (t: Throwable) { }
                speakerTouched = false
            }
            if (audioModeBefore != AudioManager.MODE_INVALID) am.mode = audioModeBefore
            audioModeBefore = AudioManager.MODE_INVALID
        } catch (t: Throwable) { }
    }

    private fun notification(text: String): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        channel(this, nm)
        val open = PendingIntent.getActivity(
            this, 12, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 13, Intent(this, VoiceService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("نوفا سامعاك")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(0, "إيقاف", stop).build())
            .build()
    }

    /** تحديث الإشعار بدون ما نغرق النظام: نفس الرقم، ومفيش صوت. */
    private fun note(text: String) {
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIF_ID, notification(text))
        } catch (t: Throwable) { }
    }

    private fun prefs(): SharedPreferences = prefs(this)

    private fun sleep(ms: Long) {
        try { Thread.sleep(ms) } catch (e: InterruptedException) { Thread.currentThread().interrupt() }
    }

    private fun shutdown() {
        running = false
        mic.close()
        loop?.interrupt()
        loop = null
        try { MicOwner.release(TOKEN, "voice-stop") } catch (t: Throwable) { }
        leaveCallAudio()
        try { speaker.shutdown() } catch (t: Throwable) { }
        stopForeground(true)
        stopSelf()
    }

    override fun onDestroy() {
        running = false
        mic.close()
        loop?.interrupt()
        loop = null
        try { MicOwner.release(TOKEN, "voice-destroy") } catch (t: Throwable) { }
        leaveCallAudio()
        try { speaker.shutdown() } catch (t: Throwable) { }
        super.onDestroy()
    }
}
