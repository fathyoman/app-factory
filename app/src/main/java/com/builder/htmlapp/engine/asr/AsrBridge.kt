package com.builder.htmlapp.engine.asr

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.builder.htmlapp.share.AsrModelInstall
import com.builder.htmlapp.share.NawahAsr
import org.json.JSONObject
import java.util.concurrent.LinkedBlockingQueue

/**
 * The web page's door to the on-device Arabic speech model.
 *
 * Records 16 kHz mono itself (the model's own rate, so nothing is resampled twice) and cuts the
 * recording into segments of at most [AsrFiles.MAX_WINDOW_SECONDS] while it is still running: a
 * full segment goes straight to one transcriber thread and its samples are dropped, so the app
 * never holds the whole utterance and never asks the model for one long pass. Peak cost is the
 * segment being filled plus a few waiting, 640 KB each, against the model's measured 464 MB for
 * one 20 s pass. Consecutive segments share [AsrFiles.WINDOW_OVERLAP_SECONDS] of audio, and the
 * texts are stitched with the repeated words dropped, so a word cut by a boundary is still heard.
 *
 * Refuses to start a download on a metered connection, and always answers with a sentence the
 * page can show. Nothing here falls back to the phone's Google recogniser: if the model is
 * missing the page is told so, with the size, and offers the download.
 *
 * Accuracy is the model's, not a bug: measured on Egyptian audio, 29.5 percent word error on
 * clean speech, 33.9 at 20 dB of noise, 43.0 at 10 dB. A noisy room really is worse, so the
 * "heard but not understood" line asks for the mic to come closer instead of implying it failed.
 */
object AsrBridge {

    const val RATE = 16_000

    /** How many full segments may wait for the transcriber before the recorder drops one. */
    private const val QUEUE_SEGMENTS = 8

    interface Cb {
        fun progress(percent: Int, have: Long, total: Long)
        fun done(ok: Boolean, note: String)
    }

    /** Where a finished transcript goes. The page never blocks waiting for one. */
    interface Sink {
        fun post(json: String)
    }

    /** A recording nobody stops still closes: five minutes, then it transcribes what it has. */
    const val MAX_RECORD_MS = 300_000L

    @Volatile private var inited = false
    /**
     * The first attempt to bring the engine up failed. Kept apart from [inited] so that a poll of
     * [statusJson] cannot rebuild it on every call, while an explicit download or recording still
     * retries: one failure used to disable the recogniser for the rest of the process.
     */
    @Volatile private var initFailed = false
    @Volatile private var sink: Sink? = null
    private val finishing = java.util.concurrent.atomic.AtomicBoolean(false)

    fun setSink(s: Sink?) { sink = s }

    /** Why the last recording refused to start, in Arabic, so the page never shows a silent nothing. */
    @Volatile var lastError: String = ""
        private set

    @Volatile private var appCtx: Context? = null

    /** Remembers the app context only. No engine work here: the engine comes up on first use. */
    fun attach(ctx: Context) {
        if (appCtx == null) appCtx = ctx.applicationContext ?: ctx
    }

    /**
     * Brings the speech engine up for this process, once, on first use.
     *
     * The chat mic is the thing that uses the model, so it must not depend on the floating share
     * path having run first: before this existed, NovaAsr.init lived only in the share setup and
     * the share service, so on a fresh install the chat mic answered "model not ready" forever and
     * the download button reported that the download had not finished.
     */
    private fun initOnce(retry: Boolean = false): Boolean {
        if (inited) return true
        if (initFailed && !retry) return false
        val ctx = appCtx ?: return false
        synchronized(lock) {
            if (!inited) {
                try {
                    NovaAsr.init(AsrModelInstall(ctx), NawahAsr(ctx, NawahAsr.defaultDir(ctx)))
                    initFailed = false
                } catch (t: Throwable) {
                    // Stays unconfigured, and says so: statusJson reports it in plain Arabic.
                    initFailed = true
                    lastError = "محرك التفريغ ما قامش: " + (t.message ?: t.javaClass.simpleName)
                }
                inited = !initFailed
            }
        }
        return inited
    }

    private val lock = Any()

    // The recorder: written by the capture thread, read once at stop.
    @Volatile private var recording = false
    private var rec: AudioRecord? = null
    @Volatile private var echoCanceler: AcousticEchoCanceler? = null
    /** The capture thread that owns [rec]; cancel waits for it instead of sleeping. */
    @Volatile private var recThread: Thread? = null
    private var pos = 0             // samples captured in this recording
    private var segStart = 0        // where the segment being filled begins
    private var win = ShortArray(0) // the segment being filled, one model pass long

    // The transcriber: one thread, so the segments keep the order they were spoken in.
    private var queue: LinkedBlockingQueue<ShortArray>? = null
    private var worker: Thread? = null
    private var texts = ArrayList<String>()
    private var lost = 0

    private fun passSamples(): Int = AsrChunker.maxSamples(RATE)

    private fun carrySamples(): Int = AsrChunker.overlapSamples(RATE)

    private fun minFlushSamples(): Int = RATE / 2

    fun statusJson(): String {
        initOnce()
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
        if (!initOnce(retry = true)) { cb.done(false, "التفريغ مش متاح في النسخة دي."); return }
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
            // The same naming the downloader uses, so a failure that escapes the download loop still
            // says what it was instead of one bare class name.
            cb.done(false, "التنزيل وقف: " + com.builder.htmlapp.engine.ModelDownloader.describe(t))
        }
    }

    private const val TOKEN = "asr"

    fun startRecord(): Boolean {
        lastError = ""
        val ctx = appCtx
        if (ctx == null) {
            lastError = "مش قادر أفتح المايك: الصفحة لسه ما اتربطتش بالتطبيق."
            return false
        }
        if (ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED) {
            lastError = "المايك مش مسموح. ادّي Nova إذن الميكروفون من إعدادات الموبايل، وبعدها دوس تاني."
            return false
        }
        initOnce(retry = true)
        // One owner: a new recording closes the old one instead of leaving it holding the mic.
        if (recording) cancel()
        if (!MicOwner.acquire(TOKEN, MicOwner.State.COMMAND_CAPTURE, null, 1500)) {
            lastError = "المايك مشغول: " + MicOwner.lastError
            return false
        }
        return try {
            val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val r = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, RATE * 2)
            )
            if (r.state != AudioRecord.STATE_INITIALIZED) {
                /* The token was taken above: leaving it behind told the panel the recogniser holds a
                   microphone it never opened, and said nothing to the page about why. */
                val st = r.state
                r.release()
                lastError = "المسجّل ما فتحش (state " + st + ")"
                MicOwner.release(TOKEN, "recorder-not-initialised")
                return false
            }
            echoCanceler = try {
                if (AcousticEchoCanceler.isAvailable()) {
                    AcousticEchoCanceler.create(r.audioSessionId)?.also { effect -> effect.enabled = true }
                } else null
            } catch (_: Throwable) { null }
            synchronized(lock) {
                pos = 0
                segStart = 0
                win = ShortArray(passSamples())
                texts = ArrayList()
                lost = 0
            }
            // With no model there is nothing to transcribe; the recording still runs so that
            // "the mic heard nothing" and "the model is not here" stay different answers.
            val q = if (NovaAsr.ready()) LinkedBlockingQueue<ShortArray>(QUEUE_SEGMENTS) else null
            queue = q
            worker = if (q == null) null else Thread({
                while (true) {
                    val seg = try { q.take() } catch (e: InterruptedException) { break }
                    if (seg.isEmpty()) break
                    val part = try { NovaVoiceInput.dictate(seg, RATE) } catch (t: Throwable) { null }
                    if (part != null && part.text.isNotBlank()) {
                        synchronized(lock) { texts.add(part.text) }
                    }
                }
            }, "asr-tr").also { it.start() }
            rec = r
            recording = true
            r.startRecording()
            Thread({
                val tmp = ShortArray(1600)
                /* try/finally, like the live reader: a throw anywhere in the loop used to end this
                   thread without the block below, so the recorder stayed open and the token stayed
                   held - the same hole the live path was fixed for (30 December). */
                try {
                    while (recording) {
                        val n = r.read(tmp, 0, tmp.size)
                        /* A read that fails is the recorder dying, and a zero-length read is a buffer
                           that has nothing for us: the old `continue` spun here at full speed for as
                           long as the recording stayed open. */
                        if (n < 0) { MicOwner.readError(TOKEN, n); break }
                        if (n == 0) {
                            try { Thread.sleep(10) } catch (e: InterruptedException) { break }
                            continue
                        }
                        val full = ArrayList<ShortArray>(1)
                        synchronized(lock) {
                            var off = 0
                            while (off < n) {
                                val room = win.size - (pos - segStart)
                                if (room <= 0) break
                                val k = minOf(n - off, room)
                                System.arraycopy(tmp, off, win, pos - segStart, k)
                                off += k
                                pos += k
                                if (pos - segStart >= win.size) {
                                    // Full pass: hand it over as it is and carry the overlap into
                                    // the next one. The samples are dropped with the old window.
                                    full.add(win)
                                    val carry = carrySamples()
                                    val next = ShortArray(win.size)
                                    System.arraycopy(win, win.size - carry, next, 0, carry)
                                    win = next
                                    segStart = pos - carry
                                }
                            }
                        }
                        for (seg in full) offer(seg)
                    }
                } catch (t: Throwable) {
                    MicOwner.readError(TOKEN, -2)
                } finally {
                    try { r.stop() } catch (t: Throwable) {}
                    try { r.release() } catch (t: Throwable) {}
                    try { echoCanceler?.release() } catch (t: Throwable) {}
                    echoCanceler = null
                    rec = null
                    /* The thread that opened it is the only one that frees it. */
                    MicOwner.clearStopRequested(TOKEN)
                    MicOwner.release(TOKEN, "recorder-end")
                }
            }, "asr-rec").also { recThread = it; MicOwner.attachThread(TOKEN, it) }.start()
            /* How another path stops this capture. Without it the caller only waits out its timeout
               and is told "the mic is busy" while this recording is already on its way out. */
            MicOwner.onStopRequested(TOKEN) {
                recording = false
                try { rec?.stop() } catch (t: Throwable) { }
            }
            watchdog()
            true
        } catch (t: Throwable) {
            lastError = when (t) {
                is SecurityException -> "الموبايل رفض فتح المايك: " + (t.message ?: "من غير سبب")
                else -> "مش قادر أفتح المايك: " + (t.message ?: t.javaClass.simpleName)
            }
            recording = false
            try { echoCanceler?.release() } catch (_: Throwable) {}
            echoCanceler = null
            stopWorker()
            false
        }
    }

    /** Stops the recording and transcribes it on a worker; the answer arrives through the sink. */
    /** Whether the recogniser is holding the microphone right now. */
    fun isRecording(): Boolean = recording

    fun stopAsync() {
        Thread({ deliver(finishBody(false)) }, "asr-stop").start()
    }

    /** Closes the recording and throws it away. Used when the call ends, the mic is muted or the page is hidden. */
    fun cancel() {
        val was = recording
        recording = false
        if (was) {
            /* Wait for the capture thread to actually end and free the recorder. The old 120 ms sleep
               was a guess: a slow read on a busy phone outlived it, and the next capture opened on a
               recorder that was still reading. */
            MicOwner.moveTo(TOKEN, MicOwner.State.STOPPING)
            val t = recThread
            var stillReading = false
            if (t != null && t !== Thread.currentThread()) {
                /* Stop the recorder before waiting: read() on a stopped recorder returns, so the
                   thread ends instead of sitting in a blocking read for the whole grace period. */
                try { rec?.stop() } catch (t2: Throwable) { }
                try { t.join(1500) } catch (e: InterruptedException) { Thread.currentThread().interrupt() }
                if (t.isAlive) {
                    MicOwner.readError(TOKEN, -1000)
                    lastError = "التسجيل ماخلصش في الوقت"
                    stillReading = true
                }
            }
            /* Giving the microphone back while the recorder is still being read is exactly what let
               the next capture open on it. The reading thread frees both when it ends. */
            if (!stillReading) { MicOwner.release(TOKEN, "cancel") }
        }
        stopWorker()
        synchronized(lock) {
            texts = ArrayList()
            lost = 0
            pos = 0
            segStart = 0
            win = ShortArray(0)
        }
    }

    private fun deliver(json: String) {
        try { sink?.post(json) } catch (t: Throwable) {}
    }

    /** The recording outlived its welcome: finish it and say why, rather than holding the mic. */
    private fun watchdog() {
        Thread({
            val began = System.currentTimeMillis()
            while (recording) {
                try { Thread.sleep(1000) } catch (e: InterruptedException) { return@Thread }
                if (recording && System.currentTimeMillis() - began >= MAX_RECORD_MS) {
                    deliver(finishBody(true))
                    return@Thread
                }
            }
        }, "asr-wd").start()
    }

    private fun finishBody(capped: Boolean): String {
        if (!finishing.compareAndSet(false, true)) return answer(false, "في تفريغ شغال بالفعل.", null)
        try { return finishInner(capped) } finally { finishing.set(false) }
    }

    private fun finishInner(capped: Boolean): String {
        if (!recording) return answer(false, "مفيش تسجيل شغال", null)
        recording = false
        try { Thread.sleep(150) } catch (e: InterruptedException) {}
        val tailAndPos = synchronized(lock) {
            val used = pos - segStart
            val t = if (used >= minFlushSamples()) {
                val a = win.copyOfRange(0, used)
                segStart = pos
                a
            } else null
            pos to t
        }
        val captured = tailAndPos.first
        val tail = tailAndPos.second
        if (captured == 0) {
            stopWorker()
            return answer(false, "الميك فتح بس مفيش صوت وصلك. اتأكد إن الميك مش مكتوم وجرب تاني", null)
        }
        val w = worker
        if (w == null) {
            stopWorker()
            return answer(false, "موديل التفريغ مش جاهز، فمفيش تفريغ. اضغط زر التنزيل الأول.", null, offer = true)
        }
        tail?.let { offer(it) }
        try { queue?.put(ShortArray(0)) } catch (e: InterruptedException) {}
        try { w.join(180_000) } catch (e: InterruptedException) {}
        val got: List<String>
        val missed: Int
        synchronized(lock) {
            got = ArrayList(texts)
            missed = lost
        }
        stopWorker()
        if (got.isEmpty()) {
            return answer(false, "سمعت صوت بس مفهمتش كلام. قرّب الميك من بقك واتكلم أوضح، ولو فيه دوشة حواليك قللها", null)
        }
        val text = NovaVoiceInput.stitch(got)
        if (text.isBlank()) {
            return answer(false, "سمعت صوت بس مفهمتش كلام. قرّب الميك من بقك واتكلم أوضح، ولو فيه دوشة حواليك قللها", null)
        }
        var note = if (missed > 0) "فات جزء من التسجيل لأن التفريغ كان بطيء" else ""
        if (capped) note = "التسجيل طال، وقفته عند خمس دقايق. " + note
        return answer(true, note.trim(), text)
    }

    private fun offer(seg: ShortArray) {
        val q = queue ?: return
        if (!q.offer(seg)) synchronized(lock) { lost++ }
    }

    private fun stopWorker() {
        val q = queue
        queue = null
        worker = null
        try { q?.clear() } catch (t: Throwable) {}
    }

    /**
     * offer: the failure was in this path, not in what he said, so the page may offer Google
     * dictation as a button. It is never used automatically: the on-device model exists so that
     * his voice does not leave the phone.
     */
    private fun answer(ok: Boolean, note: String, text: String?, offer: Boolean = false): String {
        val o = JSONObject().put("ok", ok).put("note", note)
        if (text != null) o.put("text", text)
        if (offer) o.put("offer", "google")
        return o.toString()
    }
}
