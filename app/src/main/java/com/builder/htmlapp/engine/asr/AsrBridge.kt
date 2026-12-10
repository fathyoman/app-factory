package com.builder.htmlapp.engine.asr

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import org.json.JSONObject

/**
 * The web page's door to the on-device Arabic speech model.
 *
 * Records 16 kHz mono itself (the model's own rate, so nothing is resampled twice), refuses to
 * start a download on a metered connection, and always answers with a sentence the page can show.
 * Nothing here falls back to the phone's Google recogniser: if the model is missing the page is
 * told so, with the size, and offers the download.
 */
object AsrBridge {

    const val RATE = 16_000
    private const val MAX_SECONDS = 60

    interface Cb {
        fun progress(percent: Int, have: Long, total: Long)
        fun done(ok: Boolean, note: String)
    }

    private val lock = Any()
    @Volatile private var recording = false
    private var buf = ShortArray(RATE * MAX_SECONDS)
    private var used = 0
    private var rec: AudioRecord? = null

    fun statusJson(): String {
        return try {
            val st = NovaAsr.state()
            JSONObject()
                .put("state", st.state.name)
                .put("percent", st.percent)
                .put("have", st.haveBytes)
                .put("total", AsrFiles.totalBytes)
                .put("ready", NovaAsr.ready())
                .put("reason", AsrInstaller.logLine(st))
                .toString()
        } catch (t: Throwable) {
            JSONObject().put("state", "ERROR").put("percent", 0)
                .put("have", 0).put("total", AsrFiles.totalBytes).put("ready", false)
                .put("reason", "حالة التفريغ مش معروفة").toString()
        }
    }

    fun metered(ctx: Context): Boolean = try {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val n = cm.activeNetwork
        if (n == null) false else {
            val c = cm.getNetworkCapabilities(n)
            c == null || !c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        }
    } catch (t: Throwable) {
        false
    }

    /** Downloads whatever is missing. Blocks until it finishes; call it off the UI thread. */
    fun download(cb: Cb) {
        try {
            NovaAsr.ensureModel(
                { p ->
                    val st = NovaAsr.state()
                    cb.progress(p, st.haveBytes, AsrFiles.totalBytes)
                },
                { st ->
                    cb.done(st.state == AsrState.READY, AsrInstaller.logLine(st))
                }
            )
        } catch (t: Throwable) {
            cb.done(false, "التنزيل وقف: " + (t.message ?: t.toString()))
        }
    }

    fun startRecord(): Boolean {
        if (recording) return true
        return try {
            val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val r = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, RATE * 2)
            )
            if (r.state != AudioRecord.STATE_INITIALIZED) { r.release(); return false }
            synchronized(lock) { used = 0 }
            rec = r
            recording = true
            r.startRecording()
            Thread({
                val tmp = ShortArray(1600)
                while (recording) {
                    val n = r.read(tmp, 0, tmp.size)
                    if (n > 0) {
                        synchronized(lock) {
                            val room = buf.size - used
                            if (room > 0) {
                                val k = minOf(n, room)
                                System.arraycopy(tmp, 0, buf, used, k)
                                used += k
                            }
                        }
                    }
                }
                try { r.stop() } catch (t: Throwable) {}
                try { r.release() } catch (t: Throwable) {}
                rec = null
            }, "asr-rec").start()
            true
        } catch (t: Throwable) {
            recording = false
            false
        }
    }

    /** Stops the recording and returns the transcript as JSON. Never silent: every branch has a sentence. */
    fun stopAndTranscribe(): String {
        if (!recording) return JSONObject().put("ok", false).put("note", "مفيش تسجيل شغال").toString()
        recording = false
        try { Thread.sleep(150) } catch (e: InterruptedException) {}
        val s = synchronized(lock) {
            val a = ShortArray(used)
            System.arraycopy(buf, 0, a, 0, used)
            a
        }
        if (s.isEmpty()) return JSONObject().put("ok", false).put("note", "الميك فتح بس مفيش صوت وصلك. اتأكد إن الميك مش مكتوم وجرب تاني").toString()
        if (!NovaAsr.ready()) {
            return JSONObject().put("ok", false)
                .put("note", "موديل التفريغ مش جاهز، فمفيش تفريغ. اضغط زر التنزيل الأول.").toString()
        }
        return try {
            val r = NovaVoiceInput.dictate(s, RATE)
            if (r.text.isNullOrBlank()) {
                JSONObject().put("ok", false).put("note", r.note.ifBlank { "سمعت صوت بس مفهمتش كلام. اتكلم أقرب للميك وأوضح" }).toString()
            } else {
                JSONObject().put("ok", true).put("text", r.text).put("note", r.note).toString()
            }
        } catch (t: Throwable) {
            JSONObject().put("ok", false).put("note", "التفريغ فشل: " + (t.message ?: t.toString())).toString()
        }
    }
}
