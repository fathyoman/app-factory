package com.builder.htmlapp.nativeui

import android.content.Context
import com.builder.htmlapp.engine.asr.AsrBridge
import com.builder.htmlapp.voice.VoiceSpeaker
import org.json.JSONObject

/**
 * الصوت في الشاشة الأصلية: الميك من [AsrBridge] (موديل السمع اللي على الموبايل)، والنطق من
 * [VoiceSpeaker] (محرك أندرويد). مفيش مسار صوت جديد: نفس اللي الطبقة الصوتية في التطبيق بتستخدمه،
 * بس من غير صفحة في النص.
 *
 * الميك بيتاخد من [com.builder.htmlapp.engine.asr.MicOwner] زي أي مسار تاني، فمستحيل يبقى فيه
 * مسجّلين شغالين في نفس الوقت.
 */
class NativeVoice(private val ctx: Context) {

    interface Listener {
        fun onTranscript(text: String)
        fun onProblem(note: String, canOfferGoogle: Boolean)
        fun onListening(on: Boolean)
    }

    private var speaker: VoiceSpeaker? = null
    private var listener: Listener? = null

    /** [l] = null معناها: الشاشة سابت المايك، ومفيش حد مستني نتيجة. */
    fun attach(l: Listener?) {
        listener = l
        if (l == null) {
            AsrBridge.setSink(null)
            return
        }
        AsrBridge.attach(ctx)
        AsrBridge.setSink(object : AsrBridge.Sink {
            override fun post(json: String) = deliver(json)
        })
    }

    fun start(): Boolean {
        val ok = try { AsrBridge.startRecord() } catch (_: Throwable) { false }
        if (!ok) {
            val why = AsrBridge.lastError.ifBlank { "المايك مفتحش." }
            listener?.onProblem(why, false)
        } else {
            listener?.onListening(true)
        }
        return ok
    }

    fun stop() {
        try { AsrBridge.stopAsync() } catch (_: Throwable) {}
    }

    fun cancel() {
        try { AsrBridge.cancel() } catch (_: Throwable) {}
    }

    fun isRecording(): Boolean = try { AsrBridge.isRecording() } catch (_: Throwable) { false }

    /**
     * جلسة الصوت اللي بيتنطق عليها دلوقت، أو -١ لو مش متاحة (المحرك المصري مش بيعلن جلسته).
     * الوحش بيستخدمها عشان يحرك الفك بالصوت الحقيقي؛ من غيرها بيكمل بلوب الـWebP.
     */
    fun audioSessionId(): Int = try { speaker?.audioSessionId() ?: -1 } catch (_: Throwable) { -1 }

    /** الجملة الحالية بالصوت المصري؟ (بيتقرا بعد [speak] على طول — القرار بياخده speak نفسه). */
    fun egyptianSpeaking(): Boolean = try { speaker?.egyptianSpeaking() ?: false } catch (_: Throwable) { false }

    /** مستوى فتح الفك من الـPCM المصري، ٠..١. */
    fun egyptianJawLevel(): Float = try { speaker?.egyptianJawLevel() ?: 0f } catch (_: Throwable) { 0f }

    /** بريق المقطع: شكل الفم مع نفس المستوى. */
    fun egyptianJawBrightness(): Float = try { speaker?.egyptianJawBrightness() ?: 0.45f } catch (_: Throwable) { 0.45f }

    /** الرد بيتنطق بمحرك أندرويد؛ لو المحرك ما قامش، الشات بيكمّل من غير صوت. */
    fun speak(text: String, onDone: () -> Unit = {}) {
        if (text.isBlank()) {
            onDone()
            return
        }
        val s = speaker ?: VoiceSpeaker(ctx).also { it.init(); speaker = it }
        try {
            s.speak(text, onDone)
        } catch (_: Throwable) {
            onDone()
        }
    }

    fun stopSpeaking() {
        try { speaker?.stop() } catch (_: Throwable) {}
    }

    fun shutdown() {
        /* الـsink عام على مستوى التطبيق: لو الشاشة ماتت وهو ماسكها، أول تفريغ جاي بيروح لشاشة
           ميتة. الفك هنا مش في attach(null) بس، لأن destroy بينادي shutdown مباشرة. */
        attach(null)
        stopSpeaking()
        try { speaker?.shutdown() } catch (_: Throwable) {}
        speaker = null
    }

    private fun deliver(json: String) {
        val o = try { JSONObject(json) } catch (_: Throwable) { return }
        val ok = o.optBoolean("ok", false)
        val text = o.optString("text", "").trim()
        val note = o.optString("note", "")
        val offer = o.optString("offer", "") == "google"
        val l = listener ?: return
        if (ok && text.isNotEmpty()) {
            l.onTranscript(text)
        } else {
            l.onProblem(note.ifBlank { "ما سمعتش حاجة." }, offer)
        }
        l.onListening(false)
    }
}
