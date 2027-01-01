package com.builder.htmlapp.nativeui

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * [NativeSpeechRateSkills.Rate] فوق TextToSpeech + تخزين في الإعدادات.
 *
 * - الدليل المتاح هو **نتيجة** `setSpeechRate` (SUCCESS/ERROR) — الـSDK مابيديش قارئ عام للسرعة،
 *   فمابنقولش «قريناها»؛ بنقول «المحرك قبل» والقيمة محفوظة.
 * - السرعة بتتخزن في الإعدادات، فالكلام اللي بعد كده ([AndroidVoice]) بيقراها ويطبّقها قبل النطق.
 * - لو المحرك مش جاهز، بنحفظ الرقم وبنقول إن القراءة الراجعة مش متاحة (null) بدل ما ندّعي.
 */
class AndroidSpeechRate(private val ctx: Context) : NativeSpeechRateSkills.Rate {

    companion object {
        private const val PREFS = "nova"
        private const val KEY = "speech_rate"

        /** السرعة المحفوظة، أو 1.0. */
        fun stored(ctx: Context): Float = try {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getFloat(KEY, NativeSpeechRateSkills.NORMAL)
        } catch (t: Throwable) {
            NativeSpeechRateSkills.NORMAL
        }

        fun store(ctx: Context, rate: Float) {
            try {
                ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putFloat(KEY, rate).apply()
            } catch (t: Throwable) {
                /* الحفظ فشل: بنقولها من قراءة المحرك، ومش بنطمّن على التخزين. */
            }
        }
    }

    private var tts: TextToSpeech? = null
    private var ready = false

    private fun engine(): TextToSpeech? {
        tts?.let { if (ready) return it }
        val latch = CountDownLatch(1)
        val t = TextToSpeech(ctx.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            latch.countDown()
        }
        tts = t
        try { latch.await(3, TimeUnit.SECONDS) } catch (e: InterruptedException) { }
        return if (ready) t else null
    }

    override fun set(rate: Float): Float? {
        val target = NativeSpeechRateSkills.nearest(rate)
        val t = engine()
        if (t == null) {
            /* مفيش محرك: بنحفظ الرقم عشان لما يبقى فيه محرك يطبّقه، ومابنقولش إنه اتظبط. */
            store(ctx, target)
            return null
        }
        /* مفيش getSpeechRate عام في الـSDK: الدليل المتاح هو نتيجة setSpeechRate نفسها.
           SUCCESS = المحرك قبل التغيير. بنخزّن القيمة اللي قبلها المحرك، ومابنقولش إننا قريناها. */
        val code = try { t.setSpeechRate(target) } catch (e: Throwable) { TextToSpeech.ERROR }
        if (code != TextToSpeech.SUCCESS) return null
        store(ctx, target)
        return target
    }

    override fun current(): Float? = try {
        stored(ctx)
    } catch (t: Throwable) {
        NativeSpeechRateSkills.NORMAL
    }
}
