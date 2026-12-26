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

    fun init() {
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
                drainPending()
                return@TextToSpeech
            }
            val engine = tts
            try {
                val lang = pickArabic(engine)
                engine?.language = lang
                engine?.setAudioAttributes(
                    android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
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
            if (queued != null) speak(queued, cb)
        }
    }

    private fun pickArabic(engine: TextToSpeech?): Locale {
        val e = engine ?: return Locale("ar")
        /* مصري الأول، وبعده عربي عام، وبعده لغة الجهاز: أحسن من إننا نسكت. */
        for (loc in listOf(Locale("ar", "EG"), Locale("ar"), Locale.getDefault())) {
            val st = try { e.isLanguageAvailable(loc) } catch (t: Throwable) { TextToSpeech.LANG_NOT_SUPPORTED }
            if (st == TextToSpeech.LANG_AVAILABLE || st == TextToSpeech.LANG_COUNTRY_AVAILABLE ||
                st == TextToSpeech.LANG_COUNTRY_VAR_AVAILABLE) {
                return loc
            }
        }
        return Locale.getDefault()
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

    fun stop() {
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
