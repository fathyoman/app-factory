package com.builder.htmlapp.share

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.builder.htmlapp.NovaAccessibilityService
import com.builder.htmlapp.engine.EdgeGuard
import com.builder.htmlapp.engine.asr.AsrGate
import com.builder.htmlapp.engine.asr.MicOwner
import com.builder.htmlapp.engine.asr.AsrInstaller
import com.builder.htmlapp.engine.asr.AsrInstall
import com.builder.htmlapp.engine.asr.AsrPlan
import com.builder.htmlapp.engine.asr.NovaAsr
import com.builder.htmlapp.share.core.CaptureGuard
import com.builder.htmlapp.share.core.Outbox
import com.builder.htmlapp.share.core.OutboxItem
import com.builder.htmlapp.share.core.OutboxKind
import com.builder.htmlapp.share.core.SessionStats
import com.builder.htmlapp.engine.asr.VoiceRetention
import java.io.File
import kotlin.math.abs

/**
 * One floating bubble, three jobs:
 *   tap        start / stop a live session (screen frames on change + voice chunks on speech)
 *   double tap send the post in front of you right now (link, or a screenshot when no link)
 *   drag       move the bubble
 *
 * A live session keeps running in the foreground service; the bubble turns red and shows
 * how long it has run, how many frames and how many voice chunks went.
 */
class FloatingShareService : Service() {

    companion object {
        const val ACTION_START = "nova.share.START"
        const val ACTION_STOP = "nova.share.STOP"
        const val ACTION_SESSION_ON = "nova.share.SESSION_ON"
        const val ACTION_SESSION_OFF = "nova.share.SESSION_OFF"
        const val ACTION_DRAIN = "nova.share.DRAIN"
        const val EXTRA_RESULT_CODE = "nova.share.RESULT_CODE"
        const val EXTRA_RESULT_DATA = "nova.share.RESULT_DATA"
        const val NOTIF_ID = 2101
        private const val PREFS = "nova_share"
        private const val DOUBLE_TAP_MS = 300L

        /**
         * One line to flip the gestures. true = single tap starts/stops the live session,
         * false = single tap sends the post in front of you and a double tap starts the session.
         * Default false: Fa's first idea was one tap, one post.
         */
        private const val TAP_IS_SESSION = false

        /** The microphone token this session holds while it records. */
        const val SHARE_MIC = "share"
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    private lateinit var store: OutboxStore
    private lateinit var sender: OutboxSender
    private lateinit var asrInstaller: AsrModelInstall

    private var bubble: View? = null
    private var label: TextView? = null
    private var params: WindowManager.LayoutParams? = null

    private var live: LiveSession? = null
    private var audio: AudioSession? = null
    private var projection: MediaProjection? = null

    private var sessionOn = false
    private var paused = false
    private var stats = SessionStats(0L)
    private var lastTapAt = 0L

    private val ticker = object : Runnable {
        override fun run() {
            if (sessionOn) {
                label?.text = stats.line(System.currentTimeMillis())
                handler.postDelayed(this, 1000L)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        store = OutboxStore(this)
        sender = OutboxSender(this)
        asrInstaller = AsrModelInstall(this)
        // One engine for the whole app; Nova's own voice input calls the same NovaAsr.
        NovaAsr.init(asrInstaller, NawahAsr(this, NawahAsr.defaultDir(this)))
        createChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SESSION_ON -> {
                val code = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
                val data = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }
                beginSession(code, data)
            }
            ACTION_SESSION_OFF -> endSession()
            ACTION_DRAIN -> drainOutbox()
            ACTION_STOP -> {
                endSession()
                stopSelf()
                return START_NOT_STICKY
            }
            else -> Unit
        }
        ensureForeground(sessionOn)
        addBubble()
        drainOutbox()
        return START_STICKY
    }

    // ---------------------------------------------------------------- overlay

    private fun addBubble() {
        if (bubble != null) return
        val density = resources.displayMetrics.density
        val size = (56 * density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val circle = TextView(this).apply {
            text = "\u21E7"
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 22f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xF0222B36.toInt())
                setStroke((2 * density).toInt(), 0xFF34C759.toInt())
            }
        }
        root.addView(circle, LinearLayout.LayoutParams(size, size))
        val text = TextView(this).apply {
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 11f
            setBackgroundColor(0xCC000000.toInt())
            setPadding(10, 3, 10, 3)
            visibility = View.GONE
        }
        root.addView(text, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.x = prefs.getInt("x", 24)
        lp.y = prefs.getInt("y", 400)
        attachGestures(root)
        try {
            wm.addView(root, lp)
        } catch (e: Exception) {
            toast(ShareStrings.FAILED)
            return
        }
        bubble = root
        label = text
        params = lp
        paintBubble()
    }

    private fun attachGestures(view: View) {
        /* ١٦dp مش ٨: الدوسة العادية فيها رعشة بسيطة، وكانت بتتحسب سحب فالزرار «مش شغال». */
        val slop = (16 * resources.displayMetrics.density).toInt()
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var dragging = false

        view.setOnTouchListener { _, event ->
            val lp = params ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = lp.x
                    startY = lp.y
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!dragging && (abs(dx) > slop || abs(dy) > slop)) dragging = true
                    if (dragging) {
                        val dm = resources.displayMetrics
                        val clamped = EdgeGuard.clamp(
                            (startX + dx).toInt(),
                            (startY + dy).toInt(),
                            dm.widthPixels,
                            dm.heightPixels
                        )
                        lp.x = clamped.first
                        lp.y = clamped.second
                        try {
                            wm.updateViewLayout(view, lp)
                        } catch (_: Exception) {
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (dragging) {
                        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                            .putInt("x", lp.x)
                            .putInt("y", lp.y)
                            .apply()
                    } else {
                        onTap()
                    }
                    true
                }
                else -> false
            }
        }
    }

    /** دوسة واحدة = «شوف معايا» تشتغل/تقف. دوستين سراع = مشاركة اللي قدامه (زي ما كان). */
    private fun onTap() {
        val now = SystemClock.uptimeMillis()
        val second = now - lastTapAt < DOUBLE_TAP_MS
        if (second) {
            lastTapAt = 0L
            handler.removeCallbacksAndMessages(TOGGLE_TOKEN)
            if (TAP_IS_SESSION) oneShotCapture() else toggleSession()
            return
        }
        lastTapAt = now
        handler.postAtTime(
            { if (lastTapAt == now) toggleSeeWithMe() },
            TOGGLE_TOKEN,
            now + DOUBLE_TAP_MS
        )
    }

    /**
     * الحلقة اللي فتحي طلبها: دوسة على الزرار العايم → نوفا تقرا الشاشة، تكلّمه، وتنفّذ، وتفضل
     * سامعة. دوسة تانية تقفلها. الحالة بتترسم على الزرار نفسه.
     */
    private fun toggleSeeWithMe() {
        val see = com.builder.htmlapp.see.SeeWithMeService
        if (see.isOn(this)) {
            stopService(Intent(this, see::class.java))
            toast("«شوف معايا» قفلت")
            paintBubble()
            handler.postDelayed({ paintBubble() }, 200)
            return
        }
        /* المايك بيتنقل: مشاركة شغالة بتسيب المايك الأول، وإلا «شوف معايا» تبقى صامتة. */
        if (sessionOn) endSession()
        if (NovaAccessibilityService.instance == null) {
            toast("«شوف معايا» محتاجة تفعيل خدمة نوفا مرة واحدة من إعدادات تسهيل الاستخدام")
            try {
                startActivity(
                    Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Throwable) { }
            return
        }
        val i = Intent(this, see::class.java)
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
        } catch (_: Throwable) {
            toast("مقدرتش أشغّل «شوف معايا» — الخدمة ما بدأتش")
            paintBubble()
            return
        }
        /* التوست بيقول الحالة الحقيقية بعد ما الخدمة تبدأ، مش وعد قبلها. */
        handler.postDelayed({
            val on = try { see.isOn(this) } catch (_: Throwable) { false }
            toast(if (on) "«شوف معايا» شغالة — اتكلم عادي" else "الخدمة ما اشتغلتش، شوف الإشعار")
            paintBubble()
        }, 600)
        paintBubble()
    }

    private val TOGGLE_TOKEN = Any()

    private fun paintBubble() {
        val root = bubble as? LinearLayout ?: return
        val circle = root.getChildAt(0) as? TextView ?: return
        val density = resources.displayMetrics.density
        /* «شوف معايا» شغالة = أحمر ونقطة. مشاركة = نفس الأحمر. مقفولة = أخضر وسهم. */
        val seeOn = try { com.builder.htmlapp.see.SeeWithMeService.isOn(this) } catch (_: Throwable) { false }
        val hot = sessionOn || seeOn
        circle.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (hot) 0xF0B3261E.toInt() else 0xF0222B36.toInt())
            setStroke((2 * density).toInt(), if (hot) 0xFFFF5252.toInt() else 0xFF34C759.toInt())
        }
        circle.text = if (hot) "\u25CF" else "\u21E7"
        label?.visibility = if (hot) View.VISIBLE else View.GONE
        label?.text = if (seeOn) "شوف معايا" else if (sessionOn) stats.line(System.currentTimeMillis()) else ""
    }

    // ---------------------------------------------------------------- session

    private fun toggleSession() {
        if (sessionOn) {
            endSession()
            toast(ShareStrings.SESSION_OFF)
        } else {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                toast(ShareStrings.SESSION_NEEDS_10)
                return
            }
            if (!ShareLaunch.canDrawOverlays(this)) {
                toast(ShareStrings.FAILED)
                return
            }
            startActivity(
                Intent(this, ShareConsentActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    private fun beginSession(resultCode: Int, data: Intent?) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || data == null) {
            toast(ShareStrings.SESSION_NO_CONSENT)
            return
        }
        // Say it before the session starts, so a missing microphone is a sentence and not a crash.
        if (!ShareLaunch.hasMic(this)) toast(ShareStrings.MIC_NEEDED)
        ensureForeground(true)
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val proj = try {
            manager.getMediaProjection(resultCode, data)
        } catch (e: Exception) {
            null
        }
        if (proj == null) {
            toast(ShareStrings.SESSION_NO_CONSENT)
            ensureForeground(false)
            return
        }
        projection = proj
        val dm = resources.displayMetrics
        val w = (dm.widthPixels / 2).coerceAtLeast(360)
        val h = (dm.heightPixels / 2).coerceAtLeast(640)
        live = LiveSession(
            this, proj, w, h, dm.densityDpi,
            { bytes, caption -> onScreenFrame(bytes, caption) },
            { msg -> log(msg) }
        ).also { it.start() }

        /* المايك واحد: الجلسة بتاخده من MicOwner باسمها، ومبتفتحش مسجل لو حد تاني ماسكه
           (وضع «شوف معايا» مثلاً). الصوت جزء من الجلسة، والشاشة بتكمل لو المايك مشغول. */
        if (!ShareLaunch.hasMic(this)) {
            toast(ShareStrings.MIC_NEEDED)
        } else if (!MicOwner.acquire(SHARE_MIC, MicOwner.State.LIVE_SESSION, null, 1500)) {
            toast("المايك مشغول (" + MicOwner.snapshot() + ")، الجلسة شغالة من غير صوت.")
        } else {
            /* The session can be stopped from outside through the owner, so a second caller ends it
               instead of spending its whole timeout and reporting a busy microphone. */
            MicOwner.onStopRequested(SHARE_MIC) { audio?.stop() }
            audio = AudioSession(
                this,
                store.dir,
                { file, durationMs, pcm -> onVoiceChunk(file, durationMs, pcm) },
                { msg -> toast(msg) }
            ).also { it.start() }
        }
        ensureAsrModel()
        sessionOn = true
        paused = false
        stats = SessionStats(System.currentTimeMillis())
        paintBubble()
        ensureForeground(true)
        handler.removeCallbacks(ticker)
        handler.post(ticker)
        toast(ShareStrings.SESSION_ON)
    }

    private fun endSession() {
        sessionOn = false
        paused = false
        handler.removeCallbacks(ticker)
        audio?.stop()
        audio = null
        MicOwner.release(SHARE_MIC, "share-session-end")
        live?.stop()
        live = null
        projection = null
        paintBubble()
        ensureForeground(false)
    }

    private fun onScreenFrame(bytes: ByteArray, caption: String) {
        val pkg = foregroundPackage()
        if (CaptureGuard.decide(pkg, packageName) is CaptureGuard.Decision.Block) {
            pauseForPrivacy()
            return
        }
        resumeFromPrivacy()
        val now = System.currentTimeMillis()
        val name = "live-%013d.jpg".format(now)
        val file = store.payloadFile(name)
        try {
            file.writeBytes(bytes)
        } catch (_: Exception) {
            return
        }
        val item = OutboxItem(
            id = Outbox.newId(now, store.load()),
            createdAt = now,
            kind = OutboxKind.IMAGE,
            imagePath = name,
            excerpt = caption,
            sourcePackage = pkg
        )
        val sent = sender.sendNow(item)
        handler.post {
            stats = stats.withFrame(if (sent) bytes.size.toLong() else 0L)
            paintBubble()
        }
    }

    private fun onVoiceChunk(file: File, durationMs: Long, pcm: ShortArray) {
        val pkg = foregroundPackage()
        if (CaptureGuard.decide(pkg, packageName) is CaptureGuard.Decision.Block) {
            file.delete()
            pauseForPrivacy()
            return
        }
        val plan = NovaAsr.planForSending(NovaAsr.transcribe(pcm, AudioSession.SAMPLE_RATE))
        val bytes = when (plan) {
            is AsrPlan.TextOnly -> {
                sender.sendText(plan.text)
                // the audio stays on the phone on purpose
                0L
            }
            is AsrPlan.TextAndAudio -> {
                sender.sendText(plan.text)
                if (sender.sendVoice(file, plan.text)) file.length() else 0L
            }
            is AsrPlan.AudioOnly -> {
                if (sender.sendVoice(file, "")) file.length() else 0L
            }
        }
        if (plan !is AsrPlan.TextOnly) file.delete()
        pruneVoiceFiles()
        handler.post {
            stats = stats.withChunk(bytes)
            paintBubble()
        }
    }

    /**
     * Fa's call: the speech model downloads on first use, it is not in the APK. Until it lands
     * the session still records and sends audio, and the bubble says why it is not transcribed.
     */
    private fun ensureAsrModel() {
        if (NovaAsr.ready()) return
        val initial = NovaAsr.state()
        handler.post { label?.visibility = View.VISIBLE; label?.text = AsrInstaller.logLine(initial, audioLeaves = true) }
        Thread {
            NovaAsr.ensureModel(
                { percent ->
                    handler.post {
                        label?.visibility = View.VISIBLE
                        label?.text = "موديل التفريغ بينزل " + percent + "٪؛ الصوت بيتبعت زي ما هو."
                    }
                },
                { done: AsrInstall ->
                    handler.post {
                        label?.visibility = View.VISIBLE
                        label?.text = if (done.ready) "التفريغ الصوتي جاهز ✓" else AsrInstaller.logLine(done)
                    }
                }
            )
        }.start()
    }

    private fun pruneVoiceFiles() {
        val files = store.dir.listFiles { f -> f.name.endsWith(".ogg") }?.map { Pair(it.name, it.length()) } ?: return
        for (name in VoiceRetention.toDelete(files)) {
            store.payloadFile(name).delete()
        }
    }

    private fun foregroundPackage(): String =
        NovaAccessibilityService.instance?.captureForegroundPackage().orEmpty()

    private fun pauseForPrivacy() {
        if (paused) return
        paused = true
        live?.setPaused(true)
        audio?.setMuted(true)
        handler.post {
            label?.visibility = View.VISIBLE
            label?.text = ShareStrings.PAUSED_SENSITIVE
            toast(ShareStrings.PAUSED_SENSITIVE)
        }
    }

    private fun resumeFromPrivacy() {
        if (!paused) return
        paused = false
        live?.setPaused(false)
        audio?.setMuted(false)
        handler.post { toast(ShareStrings.RESUMED) }
    }

    // ---------------------------------------------------------------- one shot

    private fun oneShotCapture() {
        Thread {
            val result = ShareCapture.capture(this)
            val message = when (result) {
                is CaptureResult.QueuedLink -> ShareStrings.SENT_LINK
                is CaptureResult.QueuedImage -> ShareStrings.SENT_SHOT
                is CaptureResult.Blocked -> ShareStrings.BLOCKED_SENSITIVE
                is CaptureResult.Failed -> result.reason
            }
            drainOutbox()
            handler.post { toast(message) }
        }.start()
    }

    private fun drainOutbox() {
        Thread {
            try {
                sender.drain()
            } catch (_: Exception) {
            }
        }.start()
    }

    // ---------------------------------------------------------------- service plumbing

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(ShareStrings.NOTIF_CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(ShareStrings.NOTIF_CHANNEL, ShareStrings.NOTIF_TITLE, NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun buildNotification(live: Boolean): Notification {
        val launch = packageManager.getLaunchIntentForPackage(packageName)
            ?: Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.parse("package:" + packageName))
        val open = PendingIntent.getActivity(this, 0, launch, PendingIntent.FLAG_IMMUTABLE)
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, ShareStrings.NOTIF_CHANNEL)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setSmallIcon(android.R.drawable.ic_menu_share)
            .setContentTitle(ShareStrings.NOTIF_TITLE)
            .setContentText(if (live) ShareStrings.NOTIF_TEXT_LIVE else ShareStrings.NOTIF_TEXT_IDLE)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    private fun ensureForeground(live: Boolean) {
        val notification = buildNotification(live)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification)
            return
        }
        var type = 0
        if (live) {
            type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            // Android 14 refuses a microphone foreground service without RECORD_AUDIO and takes the
            // service down with it, so the type is only claimed when the permission is really there.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && ShareLaunch.hasMic(this)) {
                type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
        }
        if (type == 0) {
            startForeground(NOTIF_ID, notification)
            return
        }
        try {
            startForeground(NOTIF_ID, notification, type)
        } catch (t: Throwable) {
            // The session still runs without sound; the owner gets a line instead of a dead bubble.
            log("foreground type " + type + " refused: " + t.javaClass.simpleName + " " + (t.message ?: ""))
            try {
                startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            } catch (t2: Throwable) {
                startForeground(NOTIF_ID, notification)
            }
            toast(ShareStrings.MIC_NEEDED)
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun log(message: String) {
        android.util.Log.w("NovaShare", message)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        endSession()
        bubble?.let {
            try {
                wm.removeView(it)
            } catch (_: Exception) {
            }
        }
        bubble = null
        super.onDestroy()
    }
}
