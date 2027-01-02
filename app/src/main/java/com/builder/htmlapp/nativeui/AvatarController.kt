package com.builder.htmlapp.nativeui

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
    private var driver: AudioJawDriver? = null

    fun isEnabled(): Boolean = prefs.enabled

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
     * جلسة صوت النطق. لو المحرك بيعلن جلسته، الفك بيتحرك بالصوت الحقيقي؛ لو لأ، الوحش بيكمل بلوب
     * الـWebP. مفيش استثناء بيطلع من هنا.
     */
    fun attachAudioSession(sessionId: Int) {
        detachDriver()
        if (sessionId <= 0) return
        val d = AudioJawDriver(sessionId) { level -> view.jawLevel = level }
        if (d.start()) {
            driver = d
            view.setJawDriven(true)
        }
    }

    fun detachAudioSession() {
        detachDriver()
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
        detachDriver()
        apply()
    }

    fun release() {
        detachDriver()
        view.release()
    }

    private fun detachDriver() {
        driver?.stop()
        driver = null
        view.setJawDriven(false)
        view.jawLevel = 0f
    }

    private fun apply() {
        val s = AvatarState.of(prefs.enabled, foreground, speaking, listening, thinking)
        view.visibility = if (s.visible) View.VISIBLE else View.GONE
        if (!s.running) {
            view.stop()
            return
        }
        view.setState(s.state)
        view.start()
    }
}
