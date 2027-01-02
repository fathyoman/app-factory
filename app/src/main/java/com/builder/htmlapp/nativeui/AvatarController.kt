package com.builder.htmlapp.nativeui

import android.os.Handler
import android.os.Looper
import android.view.View

/**
 * الرابط بين الوحش والكلام والحياة:
 *  - الكلام بدأ → الفم بيتحرك (ولو فيه جلسة صوت، الفك بيتحرك بالصوت الحقيقي).
 *  - الكلام خلص أو وقف → الفم يقفل.
 *  - المايك شغال → بيسمع. مستني رد → بيفكر.
 *  - الشاشة راحت للخلفية → الأنيميشن بيقف تمامًا والوحش بيتشال.
 *  - المفتاح مقفول → الوحش GONE والمساحة بترجع.
 *
 * نفس الـcallbacks اللي الشات بينطق بيها: `NativeVoice.speak` بيبدأ، و`onDone` بيخلص — مش مؤقّت
 * ومش تخمين.
 */
class AvatarController(private val view: MonsterAvatarView, private val prefs: AvatarPreference) {

    private var foreground = false
    private var speaking = false
    private var listening = false
    private var thinking = false
    private var jaw: JawSource? = null
    private var greeting = false
    private val main = Handler(Looper.getMainLooper())
    private val greetEnd = Runnable {
        greeting = false
        apply()
    }

    companion object {
        /** طول حركة الترحيب: ١٩ إطار على ١٦ إطار/ثانية. */
        const val GREET_MS = 1250L
    }

    fun isEnabled(): Boolean = prefs.enabled

    /**
     * حركة ترحيب مرة واحدة لما يفتح الشات، وبعدها يستقر على idle. أي كلام أو سماع بيقطعها.
     */
    fun greet() {
        greeting = true
        apply()
        main.removeCallbacks(greetEnd)
        main.postDelayed(greetEnd, GREET_MS)
    }

    fun setEnabled(enabled: Boolean) {
        prefs.enabled = enabled
        apply()
    }

    fun speechStarted() {
        speaking = true
        apply()
    }

    fun speechDone() {
        speaking = false
        apply()
    }

    /** المايك فتح. */
    fun listeningStarted() {
        listening = true
        apply()
    }

    /** المايك قفل أو النتيجة وصلت. */
    fun listeningStopped() {
        listening = false
        apply()
    }

    /** الشات بيشتغل على رد. */
    fun thinkingStarted() {
        thinking = true
        apply()
    }

    /** الرد وصل (أو الطلب خلص). */
    fun thinkingStopped() {
        thinking = false
        apply()
    }

    /**
     * محرك أندرويد: جلسة صوته. لو الجلسة متاحة الفك بيتحرك بالصوت الحقيقي، ولو لأ الوحش بيكمل بلوب
     * الـWebP. مفيش استثناء بيطلع من هنا.
     */
    fun attachAudioSession(sessionId: Int) {
        detachJaw()
        if (sessionId <= 0) return
        val d = AudioJawDriver(sessionId) { level -> view.jawLevel = level }
        if (d.start()) {
            jaw = d
            view.setJawDriven(true)
        }
    }

    /**
     * الصوت المصري: المحرك بيرسم الـAudioTrack بنفسه ومش بيعلن جلسته، فالمستوى بييجي من الـPCM اللي
     * بيتشغّل فعلًا — أدق من أي Visualizer.
     */
    fun attachPcmJaw(source: () -> Float) {
        detachJaw()
        val d = PcmJawDriver(source) { level -> view.jawLevel = level }
        if (d.start()) {
            jaw = d
            view.setJawDriven(true)
        }
    }

    fun detachAudioSession() {
        detachJaw()
    }

    /** الشاشة بانت. */
    fun foreground() {
        foreground = true
        apply()
    }

    /** الشاشة اتخبّت: مفيش أنيميشن شغال في الخلفية. */
    fun background() {
        foreground = false
        speaking = false
        listening = false
        thinking = false
        greeting = false
        main.removeCallbacks(greetEnd)
        detachJaw()
        apply()
    }

    fun release() {
        main.removeCallbacks(greetEnd)
        detachJaw()
        view.release()
    }

    private fun detachJaw() {
        jaw?.stop()
        jaw = null
        view.setJawDriven(false)
        view.jawLevel = 0f
    }

    private fun apply() {
        val s = AvatarState.of(prefs.enabled, foreground, speaking, listening, thinking, greeting)
        view.visibility = if (s.visible) View.VISIBLE else View.GONE
        if (!s.running) {
            view.stop()
            return
        }
        view.setState(s.state)
        view.start()
    }
}
