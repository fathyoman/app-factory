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
    /** التعبير بيرجع لشكل الحالة لوحده بعد شوية، عشان ما يفضلش معلّق على رد قديم. */
    private val exprEnd = Runnable { view.setExpression(AvatarExpression.NONE) }

    companion object {
        /** طول حركة الترحيب: ١٩ إطار على ١٦ إطار/ثانية. */
        const val GREET_MS = 1250L

        /** التعبير بيفضل ظاهر قد إيه بعد الرد. */
        const val EXPRESSION_MS = 4000L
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

    /**
     * رد وصل: الشات بيقول نص الرد، والوحش بياخد تعبير مناسب. لو الرد فشل، دي حركة خطأ قصيرة
     * بدل التعبير.
     */
    fun replyArrived(text: String, failed: Boolean) {
        if (failed) {
            view.playReaction(AvatarReaction.ERROR)
            return
        }
        if (view.currentReaction() == AvatarReaction.WAITING) view.clearReaction()
        view.setExpression(AvatarExpression.forReply(text))
        main.removeCallbacks(exprEnd)
        main.postDelayed(exprEnd, EXPRESSION_MS)
    }

    /** الشات مستني رد: وش الانتظار ماسك طول ما الطلب شغال. */
    fun waiting(on: Boolean) {
        if (on) {
            view.playReaction(AvatarReaction.WAITING)
        } else if (view.currentReaction() == AvatarReaction.WAITING) {
            view.clearReaction()
        }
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
        val d = AudioJawDriver(sessionId) { shape -> view.mouthShape = shape }
        if (d.start()) {
            jaw = d
            view.setJawDriven(true)
        }
    }

    /**
     * الصوت المصري: المحرك بيرسم الـAudioTrack بنفسه ومش بيعلن جلسته، فالمستوى بييجي من الـPCM اللي
     * بيتشغّل فعلًا — أدق من أي Visualizer.
     */
    fun attachPcmJaw(source: () -> Float, brightness: () -> Float = { 0.45f }) {
        detachJaw()
        val d = PcmJawDriver(source, brightness) { shape -> view.mouthShape = shape }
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
        main.removeCallbacks(exprEnd)
        view.clearReaction()
        view.setExpression(AvatarExpression.NONE)
        detachJaw()
        apply()
    }

    fun release() {
        main.removeCallbacks(greetEnd)
        main.removeCallbacks(exprEnd)
        detachJaw()
        view.release()
    }

    private fun detachJaw() {
        jaw?.stop()
        jaw = null
        view.setJawDriven(false)
        view.jawLevel = 0f
        view.mouthShape = MouthShape()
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
