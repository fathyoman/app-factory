package com.builder.htmlapp.nativeui

import android.view.View

/**
 * الرابط بين الوحش والكلام وحياة الشاشة:
 *  - الكلام بدأ → الفم بيتحرك.
 *  - الكلام خلص أو وقف → الفم يقفل.
 *  - الشاشة راحت للخلفية → الأنيميشن بيقف تمامًا والوحش بيتشال.
 *  - المفتاح مقفول → الوحش GONE والمساحة بترجع.
 *
 * نفس الـcallbacks اللي الشات بينطق بيها: `NativeVoice.speak` بيبدأ، و`onDone` بيخلص — مش مؤقّت
 * ومش تخمين.
 */
class AvatarController(private val view: MonsterAvatarView, private val prefs: AvatarPreference) {

    private var foreground = false
    private var speaking = false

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

    /** الشاشة بانت. */
    fun foreground() {
        foreground = true
        apply()
    }

    /** الشاشة اتخبّت: مفيش أنيميشن شغال في الخلفية. */
    fun background() {
        foreground = false
        speaking = false
        apply()
    }

    fun release() {
        view.release()
    }

    private fun apply() {
        val s = AvatarState.of(prefs.enabled, foreground, speaking)
        view.visibility = if (s.visible) View.VISIBLE else View.GONE
        if (!s.running) {
            view.stop()
            return
        }
        view.setTalking(s.talking)
        view.start()
    }
}
