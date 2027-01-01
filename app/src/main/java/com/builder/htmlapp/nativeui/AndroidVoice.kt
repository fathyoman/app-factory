package com.builder.htmlapp.nativeui

import android.content.Context
import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * [NativeSpeechSkills.Voice] فوق TextToSpeech.
 *
 * بنستنى `onStart` بمهلة [NativeSpeechSkills.START_TIMEOUT_MS]، وبنستنى `onDone` بمهلة قصيرة
 * زيادة عشان نقدر نقول «بدأ وخلص» لو النص قصير. اللي مبيوصلش في المهلة بيتقال زي ما هو:
 * «اتبعت بس مش متأكد إنه بدأ» — مش «اتكلم».
 *
 * المحرك بيتعمل مرة واحدة ويفضل (TTS جديد لكل نداء بيتعب الموبايل).
 */
class AndroidVoice(private val ctx: Context) : NativeSpeechSkills.Voice {

    private var tts: TextToSpeech? = null
    private var ready = false
    private var engineMissing = false
    private var seq = 0

    private fun engine(): TextToSpeech? {
        if (engineMissing) return null
        val cur = tts
        if (cur != null) return if (ready) cur else null
        val latch = CountDownLatch(1)
        val t = TextToSpeech(ctx.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (!ready) engineMissing = true
            latch.countDown()
        }
        tts = t
        try { latch.await(3, TimeUnit.SECONDS) } catch (e: InterruptedException) { }
        if (!ready) { engineMissing = true; return null }
        try {
            val ar = Locale("ar")
            if (t.isLanguageAvailable(ar) >= TextToSpeech.LANG_AVAILABLE) t.language = ar
        } catch (e: Throwable) { }
        return t
    }

    override fun say(text: String): NativeSpeechSkills.Said {
        val t = engine() ?: return NativeSpeechSkills.Said.NoVoice
        val started = AtomicBoolean(false)
        val done = AtomicBoolean(false)
        val errorCode = AtomicInteger(-1)
        val startLatch = CountDownLatch(1)
        val doneLatch = CountDownLatch(1)
        val id = "nova-" + (++seq)

        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                started.set(true)
                startLatch.countDown()
            }

            override fun onDone(utteranceId: String?) {
                done.set(true)
                startLatch.countDown()
                doneLatch.countDown()
            }

            @Deprecated("النسخة القديمة من أندرويد")
            override fun onError(utteranceId: String?) {
                errorCode.set(-1)
                startLatch.countDown()
                doneLatch.countDown()
            }

            override fun onError(utteranceId: String?, code: Int) {
                errorCode.set(code)
                startLatch.countDown()
                doneLatch.countDown()
            }
        })

        /* السرعة المحفوظة بتتطبّق قبل النطق: «سرّع صوتك» يفضل شغال في الكلام اللي بعده. */
        try { t.setSpeechRate(AndroidSpeechRate.stored(ctx)) } catch (e: Throwable) { }

        val queued = try {
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                TextToSpeech.QUEUE_FLUSH
            } else {
                TextToSpeech.QUEUE_FLUSH
            }
            t.speak(text, mode, android.os.Bundle(), id) == TextToSpeech.SUCCESS
        } catch (e: Throwable) {
            false
        }
        if (!queued) return NativeSpeechSkills.Said.Failed(-1)

        try { startLatch.await(NativeSpeechSkills.START_TIMEOUT_MS, TimeUnit.MILLISECONDS) } catch (e: InterruptedException) { }
        if (errorCode.get() != -1) return NativeSpeechSkills.Said.Failed(errorCode.get())
        if (!started.get()) return NativeSpeechSkills.Said.NotStarted
        /* لو خلص بسرعة بنقوله؛ لو لسه بينطق مابنستناش أكتر من المهلة. */
        try { doneLatch.await(500, TimeUnit.MILLISECONDS) } catch (e: InterruptedException) { }
        return NativeSpeechSkills.Said.Started(done.get())
    }
}
