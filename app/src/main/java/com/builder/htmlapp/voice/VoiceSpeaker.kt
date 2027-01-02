package com.builder.htmlapp.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * صوت نوفا في الطبقة الصوتية: تكلّم جملة، وقول لي لما تخلص.
 *
 * ليه مش [com.builder.htmlapp.speech.NovaSpeech]؟ ده محرك الصفحة: بياخد Sink بيكلم WebView،
 * وبيشغّل سلسلة مقاطع (Piper/KemeTone) بتنزّل صوت من الشبكة أو من موديل لازم يكون متحمّل.
 * في الخدمة اللي شغالة والميك مفتوح، محتاجين حاجة مضمونة وشغالة من غير تنزيل: محرك الصوت بتاع
 * أندرويد نفسه، والعربي موجود عليه في موبايل فتحي. اللي بيوصل هنا هو نفس الكلام اللي الشات
 * بيقوله، والمحرك ممكن يتبدل من غير ما الطبقة اللي فوق تعرف.
 *
 * [speak] بترجع false لو المحرك لسه بيقوم، والجملة بتتحفظ وتتنطق أول ما يقوم.
 */
class VoiceSpeaker(context: Context) {

    companion object {
        /** قد إيه نستنى محرك الصوت يقوم قبل ما نعتبر الكلام مستحيل. */
        const val INIT_WATCHDOG_MS = 2500L

        const val FALLBACK_NOTE = "بصوت الموبايل (المصري مش جاهز)"
    }

    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())

    private var tts: TextToSpeech? = null
    @Volatile private var ready = false
    @Volatile private var speaking = false
    @Volatile private var pendingText: String? = null
    @Volatile private var pendingDone: (() -> Unit)? = null
    @Volatile private var done: (() -> Unit)? = null
    private var seq = 0
    /** Why the engine could not be used, for the panel: empty when it works. */
    @Volatile var lastError: String = ""
        private set
    private var initAttempts = 0
    /** فاضي = آخر جملة بالصوت المصري. غير كده بيقول إنها بصوت الموبايل، عشان الرجوع مايبقاش في صمت. */
    @Volatile var voiceNote: String = ""
        private set

    /** آخر جملة طلعت بالصوت المصري (NativeArz) ولا بمحرك أندرويد؟ الوحش بيحتاج يعرف عشان الفك. */
    @Volatile private var egyptian = false

    fun init() {
        /* الصوت المصري بيتحمّل من دلوقتي، فأول رد يطلع بيه. */
        arz("warm", app)
        if (tts != null) return
        tts = TextToSpeech(app) { status ->
            if (status != TextToSpeech.SUCCESS) {
                /*
                 * ٢٦ ديسمبر (مراجعة): كان بيسيب tts مش null و ready false، فمفيش إعادة محاولة
                 * أبدًا وكل نداء speak بيرجع false من غير callback — والخدمة تقفل الميك لحد
                 * الووتشدوج (٢٠ ثانية). بقى: المحرك الفاشل بيتشال، والمستني بيتقال له إن الكلام
                 * مستحيل عشان الطبقة تكمّل بدل ما تعلّق.
                 */
                ready = false
                try { tts?.shutdown() } catch (t: Throwable) { }
                tts = null
                lastError = "محرك الصوت ما قامش"
                drainPending()
                retryInit()
                return@TextToSpeech
            }
            val engine = tts
            initAttempts = 0
            try {
                applyArabic(engine)
                /* USAGE_MEDIA, like every other reply path in Nova (NovaSpeech, KemeTone), so one
                   stream decides the volume and the mute for every answer the app speaks. */
                engine?.setAudioAttributes(
                    android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) { speaking = true }
                    override fun onDone(utteranceId: String?) { finish() }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) { finish() }
                    override fun onError(utteranceId: String?, errorCode: Int) { finish() }
                })
            } catch (t: Throwable) {
                /* محرك صوت مش متاح: الطبقة تفضل شغالة، بس من غير رد صوتي. */
            }
            ready = true
            val queued = pendingText
            val cb = pendingDone
            pendingText = null
            pendingDone = null
            if (queued != null) speakSystem(queued, cb)
        }
    }

    /**
     * Picks a language the engine will actually speak.
     *
     * The old version asked [TextToSpeech.isLanguageAvailable] and then assigned the answer without
     * looking at what came back: an engine that reports Arabic available and then refuses to set it
     * spoke nothing, while every reply was reported as started. Now the answer that counts is the one
     * [TextToSpeech.setLanguage] returns, and the next candidate is tried when it refuses.
     */
    private fun applyArabic(engine: TextToSpeech?): Boolean {
        val e = engine ?: return false
        /* مصري الأول، وبعده عربي عام، وبعده لغة الجهاز: أحسن من إننا نسكت. */
        for (loc in listOf(Locale("ar", "EG"), Locale("ar"), Locale.getDefault())) {
            val st = try { e.setLanguage(loc) } catch (t: Throwable) { TextToSpeech.LANG_NOT_SUPPORTED }
            if (st != TextToSpeech.LANG_MISSING_DATA && st != TextToSpeech.LANG_NOT_SUPPORTED) {
                lastError = ""
                return true
            }
        }
        lastError = "محرك الصوت مش عارف يتكلم عربي"
        return false
    }

    /** A failed engine is retried a few times instead of staying dead for the life of the service. */
    private fun retryInit() {
        if (initAttempts >= 3) { return }
        initAttempts++
        main.postDelayed({ if (tts == null) init() }, 3000L)
    }

    fun isReady(): Boolean = ready

    fun isSpeaking(): Boolean = speaking

    /**
     * تنطق [text] وبتنادي [onDone] لما تخلص (أو لو فشلت). false معناها إن الجملة اتحفظت لحد
     * ما المحرك يقوم.
     */
    fun speak(text: String, onDone: (() -> Unit)? = null): Boolean {
        val t = text.trim()
        if (t.isEmpty()) {
            onDone?.let { main.post(it) }
            return true
        }
        if (speakEgyptian(t, onDone)) return true
        return speakSystem(t, onDone)
    }

    /**
     * الصوت المصري اللي فتحي اختاره (tiny-voca). NativeArz بيتنسخ من native-tts/ وقت البناء، فبنناديه
     * بالانعكاس زي «شوف معايا». false = مش جاهز، وصوت أندرويد هو اللي بيتكلم.
     */
    private fun speakEgyptian(t: String, onDone: (() -> Unit)?): Boolean {
        val finished = Runnable {
            main.post {
                speaking = false
                val err = arz("serviceError", app) as? String ?: ""
                if (err.isEmpty()) onDone?.invoke() else speakSystem(t, onDone)
            }
        }
        speaking = true
        val ok = arz("speakText", app, t, finished) == true
        egyptian = ok
        if (ok) voiceNote = "" else speaking = false
        return ok
    }

    private fun arz(name: String, vararg args: Any): Any? = try {
        val method = Class.forName("com.builder.htmlapp.NativeArz").methods.first {
            it.name == name && it.parameterTypes.size == args.size &&
                java.lang.reflect.Modifier.isStatic(it.modifiers)
        }
        method.invoke(null, *args)
    } catch (e: Throwable) {
        null
    }

    private fun speakSystem(t: String, onDone: (() -> Unit)?): Boolean {
        egyptian = false
        voiceNote = FALLBACK_NOTE
        val engine = tts
        if (engine == null || !ready) {
            pendingText = t
            pendingDone = onDone
            /* لو المحرك مش جاي أصلاً، ما نسيبهاش معلّقة: بعد [INIT_WATCHDOG_MS] بنقول للنداء
               إن الكلام مستحيل، و[VoiceService] بيفتح الميك تاني بدل ما يفضل مقفول. */
            main.postDelayed({ if (!ready) drainPending() }, INIT_WATCHDOG_MS)
            return false
        }
        done = onDone
        speaking = true
        val id = "nv" + (++seq)
        val rc = try {
            engine.speak(t, TextToSpeech.QUEUE_FLUSH, null, id)
        } catch (e: Throwable) {
            TextToSpeech.ERROR
        }
        if (rc != TextToSpeech.SUCCESS) finish()
        return rc == TextToSpeech.SUCCESS
    }

    private fun finish() {
        speaking = false
        val cb = done
        done = null
        cb?.let { main.post(it) }
    }

    /** الكلام مش ممكن: بنفرّغ المستني بدل ما نسيبه معلّق. */
    private fun drainPending() {
        val cb = pendingDone
        pendingText = null
        pendingDone = null
        cb?.let { main.post(it) }
    }

    /**
     * جلسة صوت محرك أندرويد، أو -١ لو المحرك لسه ما قامش أو بيستخدم محرك مخصص.
     * بتتقرا بعد أول نطق، فالجملة اللي بعدها بتاخد الفك المتحرك بالصوت الحقيقي.
     */
    fun audioSessionId(): Int {
        return try {
            val m = tts?.javaClass?.getMethod("getAudioSessionId") ?: return -1
            (m.invoke(tts) as? Int) ?: -1
        } catch (_: Throwable) { -1 }
    }

    /** الجملة الحالية بالصوت المصري؟ */
    fun egyptianSpeaking(): Boolean = egyptian

    /**
     * مستوى فتح الفك ٠..١ من الـPCM اللي الصوت المصري بيشغّله دلوقت.
     *
     * المحرك المصري بيرسم الـAudioTrack بنفسه ومش بيعلن جلسته، فمفيش Visualizer يتعلّق بيها.
     * بدل كده NativeArz بيحسب المستوى من البلوك اللي راس التشغيل واقف عليه — أدق من الفيزر لأنه
     * نفس الصوت اللي بيتشغّل مش تسجيل له.
     */
    fun egyptianJawLevel(): Float = try {
        (arz("jawLevel") as? Float) ?: 0f
    } catch (_: Throwable) {
        0f
    }

    /**
     * بريق المقطع ٠..١ لنفس البلوك اللي المستوى بيتقرا منه: بيقول شكل الفم (عريض/مدوّر) مش فتحته.
     * المحرك بيحسبه من نفس الـPCM، فمفيش قراءة صوت تانية.
     */
    fun egyptianJawBrightness(): Float = try {
        (arz("mouthBright") as? Float) ?: 0.45f
    } catch (_: Throwable) {
        0.45f
    }

    fun stop() {
        arz("stopService", app)
        try { tts?.stop() } catch (t: Throwable) { }
        speaking = false
        done = null
    }

    fun shutdown() {
        stop()
        try { tts?.shutdown() } catch (t: Throwable) { }
        tts = null
        ready = false
    }
}
