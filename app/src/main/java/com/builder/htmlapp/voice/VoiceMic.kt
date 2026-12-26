package com.builder.htmlapp.voice

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import com.builder.htmlapp.engine.wake.WakeVad
import java.io.ByteArrayOutputStream

/**
 * الميك في الخلفية: جملة واحدة كل مرة، ١٦ كيلو هرتز مونو، وآخرها بيتقرر بالصوت مش بساعة.
 *
 * اللي هنا هو الـI/O بس: فتح الـAudioRecord، قراية ٤٠ مللي في المرة، ولزق الـpre-roll قدام
 * أول مقطع. بداية الكلام ونهايته من [WakeVad.Segmenter] (Kotlin نقي ومتختبر)، وإلغاء صدى
 * الصوت من [AcousticEchoCanceler] عشان صوت نوفا نفسها ما يرجعش أمر.
 *
 * الميك مش بيتاخد من هنا: [com.builder.htmlapp.engine.asr.MicOwner] هو اللي بيدّي الإذن، وفتح
 * تسجيل تاني من غير إذنه هو بالظبط الباج اللي المالك ده موجود عشانه.
 */
class VoiceMic {

    companion object {
        /** نفس معدل الـsegmenter والمحدّد السمعي. */
        const val RATE = 16000

        /** ٤٠ مللي = الإطار اللي عتبات [WakeVad] اتظبطت عليه. */
        private const val CHUNK = 1280

        /** ثانية كاملة قبل بداية الكلام. */
        private const val PREROLL_BYTES = 32000
    }

    @Volatile private var stopWanted = false

    /** الميك المفتوح، بيفضل مفتوح بين الجمل. */
    private var rec: AudioRecord? = null
    private var aec: AcousticEchoCanceler? = null
    private var ns: NoiseSuppressor? = null
    private var agc: AutomaticGainControl? = null

    /** آخر فشل حقيقي في الميك، بيتقرا في تقرير الحالة بدل ما يتشال في صمت. */
    @Volatile var lastError: String? = null
        private set

    /** قفل الميك خالص لما الخدمة تقف. */
    fun close() {
        stopWanted = true
        closeRecord()
    }

    /** وقّف التسجيل الحالي عند أول قراية جاية. */
    fun stop() { stopWanted = true }

    /** ينفع نبدأ من جديد بعد stop؟ */
    fun reset() { stopWanted = false }

    /**
     * جملة واحدة. null معناها «مفيش كلام قبل ما الوقت يخلص» أو إننا اتوقفنا — والحالتين مش
     * خطأ، مجرد دورة فاضية.
     */
    fun readUtterance(): ByteArray? {
        if (stopWanted) return null
        val rec = openOnce() ?: return null
        val seg = WakeVad.segmenter(RATE)
        val preroll = VoicePreroll(PREROLL_BYTES)
        val out = ByteArrayOutputStream(PREROLL_BYTES)
        var started = false
        val buf = ByteArray(CHUNK)
        try {
            rec.startRecording()
            while (!stopWanted) {
                val n = rec.read(buf, 0, buf.size)
                if (n <= 0) break
                val chunk = ByteArray(n)
                System.arraycopy(buf, 0, chunk, 0, n)
                val step = seg.feed(chunk)
                if (seg.heardSpeech()) {
                    if (!started) {
                        /* أول مقطع فيه صوت: اللي قبله بيتحط قدامه، وبعده التسجيل بيكمل عادي. */
                        started = true
                        val pre = preroll.flush()
                        if (pre.isNotEmpty()) out.write(pre, 0, pre.size)
                    }
                    out.write(chunk, 0, chunk.size)
                } else {
                    preroll.push(chunk)
                }
                if (step is WakeVad.Step.Done) break
                if (seg.timedOut()) return null
            }
            return if (started) out.toByteArray() else null
        } catch (t: Throwable) {
            lastError = "read: " + t.javaClass.simpleName + ": " + (t.message ?: "")
            /* قراية فشلت: الميك مش موثوق، فبنقفله عشان الدورة الجاية تفتح واحد جديد. */
            closeRecord()
            return null
        } finally {
            try { rec.stop() } catch (t: Throwable) { }
        }
    }

    /**
     * One `AudioRecord` for the life of the service, not one per sentence.
     *
     * Opening the device and its three audio effects on every utterance is what makes a background
     * listener cost battery: each open is a hardware power-up and the effects re-attach each time.
     * The record is now opened once, kept between sentences, and reopened only after a failure.
     */
    private fun openOnce(): AudioRecord? {
        val existing = rec
        if (existing != null && existing.state == AudioRecord.STATE_INITIALIZED) return existing
        closeRecord()
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val size = maxOf(min, CHUNK * 4)
        val fresh = open(size) ?: return null
        aec = enableAec(fresh.audioSessionId)
        ns = enableNs(fresh.audioSessionId)
        agc = enableAgc(fresh.audioSessionId)
        rec = fresh
        return fresh
    }

    private fun closeRecord() {
        try { rec?.release() } catch (t: Throwable) { }
        rec = null
        try { aec?.release() } catch (t: Throwable) { }
        try { ns?.release() } catch (t: Throwable) { }
        try { agc?.release() } catch (t: Throwable) { }
        aec = null
        ns = null
        agc = null
    }

    private fun open(size: Int): AudioRecord? {
        /* VOICE_RECOGNITION: بيمسك الكلام من بعيد أحسن من MIC، وبيستخدم مسار المعالجة الصوتية
           في الموبايل (نفس اللي المساعدين بيستخدموه). لو الجهاز رفض، بنرجع لـMIC بدل ما نقف. */
        for (source in intArrayOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC)) {
            try {
                val rec = AudioRecord.Builder()
                    .setAudioSource(source)
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(RATE)
                            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(size)
                    .build()
                if (rec.state == AudioRecord.STATE_INITIALIZED) return rec
                try { rec.release() } catch (t: Throwable) { }
            } catch (t: Throwable) {
                /* جرّب المصدر اللي بعده. */
            }
        }
        return null
    }

    private fun enableAec(session: Int): AcousticEchoCanceler? = try {
        if (AcousticEchoCanceler.isAvailable()) {
            AcousticEchoCanceler.create(session)?.also { it.enabled = true }
        } else null
    } catch (t: Throwable) { null }

    private fun enableNs(session: Int): NoiseSuppressor? = try {
        if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(session)?.also { it.enabled = true } else null
    } catch (t: Throwable) { null }

    /**
     * The platform's own gain stage, when the device has one. It sits before the samples reach the
     * recogniser, so a sentence said from across the room arrives at the same level as one said up
     * close. [VoiceAgc] still runs on the utterance afterwards: many devices report the effect as
     * available and do nothing, and a quiet recording must not depend on that.
     */
    private fun enableAgc(session: Int): AutomaticGainControl? = try {
        if (AutomaticGainControl.isAvailable()) {
            AutomaticGainControl.create(session)?.also { it.enabled = true }
        } else null
    } catch (t: Throwable) { null }
}
