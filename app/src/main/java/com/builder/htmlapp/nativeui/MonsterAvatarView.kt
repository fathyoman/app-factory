package com.builder.htmlapp.nativeui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import java.util.concurrent.Executors
import kotlin.math.min
import kotlin.math.sin

/**
 * الوحش بتاع نوفا فوق شريط الكتابة.
 *
 * أربع حالات: idle (بيرمش وبيتنفس)، listening (بيهزّ رأسه)، thinking (عيّن نص مقفولة وحركة هادية)،
 * و talking. كلها WebP متحرك شفاف، إلا الكلام: لو فيه صوت حقيقي بيتقاس ([setJawDriven] + [jawLevel])
 * بيرسم ريج طبقات على Canvas والفك بينزل بمقدار الصوت نفسه، فحركة البق تطلع على المقاطع مش على لوب.
 *
 * الأنيميشن الحقيقي (AnimatedImageDrawable) محتاج أندرويد ٩ (API 28)؛ على الأقدم بتظهر أول صورة
 * ثابتة والكود ما بيقعش. الريج شغال على كل الإصدارات لأنه Canvas عادي.
 *
 * ليه من `assets` مش `res/drawable`: من غير R، فالملف بيتقرا ويتقاس في الهارنس زي أي كلاس عادي.
 * وليه base64: المستودع بياخد نص بس، فالصورة بتتخزن نص وتتفكّ لبايتات وقت القراءة.
 */
class MonsterAvatarView(context: Context) : View(context) {

    companion object {
        /* الصور نص base64 لأن المستودع بياخد نص بس (محرر GitHub) والرفع الثنائي بيفشل.
           نفس بايتات الـwebp بالظبط بعد فك الترميز. */
        const val ASSET_IDLE = "avatar/avatar_idle.webp.b64"
        const val ASSET_TALK = "avatar/avatar_talk.webp.b64"
        const val ASSET_LISTEN = "avatar/avatar_listen.webp.b64"
        const val ASSET_THINK = "avatar/avatar_think.webp.b64"
        const val ASSET_GREET = "avatar/avatar_greet.webp.b64"

        /** نسخة أكبر لنفس الحالة: بتتستخدم لو الشل راسم الوحش أعرض من ١٦٠ بكسل. */
        const val HD_SUFFIX = "_hd"
        const val HD_MIN_WIDTH = 160

        /* طبقات الريج: الأساس (فيه فتحة الفم)، الفك، تجويف الفم، والجفون المقفولة. */
        const val RIG_BASE = "avatar/avatar_rig_base.webp.b64"
        const val RIG_JAW = "avatar/avatar_rig_jaw.webp.b64"
        const val RIG_CAVITY = "avatar/avatar_rig_cavity.webp.b64"

        /** الديل طبقة لوحده بتلف حوالين أصلها، زي الفك بالظبط. */
        const val ASSET_TAIL = "avatar/avatar_tail.webp.b64"

        /* الودان والعيون طبقات لوحدها: الودان بتتحرك مع الحالة والصوت، والعين بتزح شوية. */
        const val RIG_EAR_L = "avatar/avatar_rig_ear_l.webp.b64"
        const val RIG_EAR_R = "avatar/avatar_rig_ear_r.webp.b64"
        const val RIG_PUPIL_L = "avatar/avatar_rig_pupil_l.webp.b64"
        const val RIG_PUPIL_R = "avatar/avatar_rig_pupil_r.webp.b64"

        /** المقاس اللي طلبه فا: ٨٤×٩٤dp فوق شريط الكتابة، خلفية شفافة. */
        const val WIDTH_DP = 84
        const val HEIGHT_DP = 94

        /** من صورة الوحش الأصلية (١٠٢٤×١٥٣٦): خط مفصل الفك ونزوله في أوسع فتحة. */
        private const val HINGE_RATIO = 642f / 1536f
        private const val DROP_RATIO = 58f / 1536f
        private const val JAW_TILT_DEG = 5.7f

        /** أصل الديل في صورة الطبقة (١٩٢×٢٨٨): نفس نقطة اتصاله بالجسم في الأصل. */
        private const val TAIL_PIVOT_X = 46.9f
        private const val TAIL_PIVOT_Y = 237.8f

        /** مفصلات الودان في طبقة الريج (١٩٢×٢٨٨): نفس نقط اتصالها في الأصل ١٠٢٤×١٥٣٦. */
        private const val EAR_PIVOT_X_L = 56.25f
        private const val EAR_PIVOT_X_R = 135.75f
        private const val EAR_PIVOT_Y = 97.5f

        /** أقصى زحزحة للعين في طبقة ١٩٢ عرض (يعني ~١٠ بكسل في الأصل). */
        private const val GAZE_PX = 2f

        /** الفك بيعرض شوية مع الفتح، مش ينزل وبس. */
        private const val JAW_WIDTH = 0.06f
    }

    private val decoder = Executors.newSingleThreadExecutor { r ->
        Thread(r, "nova-avatar-decode").apply { isDaemon = true }
    }

    /** الصور المفكوكة، مرة واحدة لكل حالة. */
    private val cache = HashMap<String, Drawable>()
    private var frame: Drawable? = null
    private var animated: AnimatedImageDrawable? = null
    private var state = AvatarState.State.IDLE
    private var running = false

    private var rigBase: Bitmap? = null
    private var rigJaw: Bitmap? = null
    private var rigCavity: Bitmap? = null
    private var rigEarL: Bitmap? = null
    private var rigEarR: Bitmap? = null
    private var rigPupilL: Bitmap? = null
    private var rigPupilR: Bitmap? = null
    private var rigAsked = false
    private var tail: Bitmap? = null
    private var tailAsked = false
    private val tailHandler = Handler(Looper.getMainLooper())
    private val tailTicker = object : Runnable {
        override fun run() {
            if (!running) return
            invalidate()
            tailHandler.postDelayed(this, 33L)
        }
    }
    private var lastHd = false

    /** الفك بيتحرك بالصوت الحقيقي؟ (الكونترولر بيقول أيوه لما يقدر يفتح جلسة الصوت). */
    private var jawDriven = false

    /** مستوى فتح الفك ٠..١، جاي من الصوت الحقيقي. */
    var jawLevel: Float = 0f
        set(value) {
            val v = if (value < 0f) 0f else if (value > 1f) 1f else value
            if (v != field) {
                field = v
                if (rigActive()) invalidate()
            }
        }

    init {
        setBackgroundColor(0x00000000)
        loadTail()
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        load(assetFor(state))
    }

    fun isTalking(): Boolean = state == AvatarState.State.TALKING

    fun currentState(): AvatarState.State = state

    /** متوافق مع اللي كان قبل كده. */
    fun setTalking(value: Boolean) {
        setState(if (value) AvatarState.State.TALKING else AvatarState.State.IDLE)
    }

    fun setState(next: AvatarState.State) {
        if (state == next) return
        state = next
        load(assetFor(next))
        if (next == AvatarState.State.TALKING) loadRig()
        invalidate()
    }

    /** الكونترولر بينادي هنا لما جلسة الصوت تتفتح. */
    fun setJawDriven(on: Boolean) {
        if (jawDriven == on) return
        jawDriven = on
        if (on) loadRig() else jawLevel = 0f
        invalidate()
    }

    fun start() {
        running = true
        if (tail != null) tailHandler.post(tailTicker)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val d = animated ?: return
            if (!d.isRunning) d.start()
        }
    }

    fun stop() {
        running = false
        tailHandler.removeCallbacks(tailTicker)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try { animated?.stop() } catch (_: Throwable) { }
        }
    }

    fun release() {
        stop()
        tailHandler.removeCallbacks(tailTicker)
        tail = null
        animated = null
        frame = null
        setImageDrawable(null)
        cache.clear()
        rigBase = null
        rigJaw = null
        rigCavity = null
        rigEarL = null
        rigEarR = null
        rigPupilL = null
        rigPupilR = null
        try { decoder.shutdownNow() } catch (_: Throwable) { }
    }

    private fun setImageDrawable(d: Drawable?) {
        frame = d
        invalidate()
    }

    /** صورة الحالة بالمقاس المناسب لعرض الـView: ١٢٨×١٤٤ للصغير و١٩٢×٢١٦ للكبير. */
    private fun assetFor(s: AvatarState.State): String {
        val base = when (s) {
            AvatarState.State.TALKING -> "avatar_talk"
            AvatarState.State.LISTENING -> "avatar_listen"
            AvatarState.State.THINKING -> "avatar_think"
            AvatarState.State.GREETING -> "avatar_greet"
            AvatarState.State.IDLE -> "avatar_idle"
        }
        return "avatar/" + base + (if (hd()) HD_SUFFIX else "") + ".webp.b64"
    }

    private fun hd(): Boolean = width >= HD_MIN_WIDTH

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (hd() != lastHd) {
            lastHd = hd()
            load(assetFor(state))
        }
    }

    private fun load(asset: String) {
        cache[asset]?.let { apply(it); return }
        decoder.execute {
            val d = try { decode(asset) } catch (_: Throwable) { null }
            if (d == null) return@execute
            post {
                cache[asset] = d
                /* ممكن الحالة اتغيّرت وهو بيفك: بنعرض بس لو الحالة الحالية لسه هي دي. */
                if (asset == assetFor(state)) apply(d)
            }
        }
    }

    private fun apply(d: Drawable) {
        /* من غير الـcallback ده الأنيميشن مايتحركش: الـdrawable بيطلب إعادة رسم من الـView. */
        d.callback = this
        frame = d
        animated = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) d as? AnimatedImageDrawable else null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            /* الترحيب حركة مرة واحدة، والباقي بيلف. */
            val repeat = if (state == AvatarState.State.GREETING) 0 else AnimatedImageDrawable.REPEAT_INFINITE
            try { animated?.repeatCount = repeat } catch (_: Throwable) { }
        }
        if (running) start()
        invalidate()
    }

    /** طبقات الريج بتتفك مرة واحدة، وبس لما نحتاجها. */
    private fun loadTail() {
        if (tailAsked) return
        tailAsked = true
        decoder.execute {
            val b = try { decodeBitmap(ASSET_TAIL) } catch (_: Throwable) { null }
            post { tail = b; invalidate() }
        }
    }

    private fun loadRig() {
        if (rigAsked) return
        rigAsked = true
        decoder.execute {
            val b = try { decodeBitmap(RIG_BASE) } catch (_: Throwable) { null }
            val j = try { decodeBitmap(RIG_JAW) } catch (_: Throwable) { null }
            val c = try { decodeBitmap(RIG_CAVITY) } catch (_: Throwable) { null }
            val el = try { decodeBitmap(RIG_EAR_L) } catch (_: Throwable) { null }
            val er = try { decodeBitmap(RIG_EAR_R) } catch (_: Throwable) { null }
            val pl = try { decodeBitmap(RIG_PUPIL_L) } catch (_: Throwable) { null }
            val pr = try { decodeBitmap(RIG_PUPIL_R) } catch (_: Throwable) { null }
            post {
                rigBase = b
                rigJaw = j
                rigCavity = c
                rigEarL = el
                rigEarR = er
                rigPupilL = pl
                rigPupilR = pr
                invalidate()
            }
        }
    }

    /** الريج للكلام بس، ولما الصوت الحقيقي متاح. */
    private fun rigActive(): Boolean =
        jawDriven && state == AvatarState.State.TALKING && rigBase != null && rigJaw != null

    override fun onDraw(canvas: Canvas) {
        val base = rigBase
        val jaw = rigJaw
        if (rigActive() && base != null && jaw != null) {
            drawRig(canvas, base, jaw)
            drawTail(canvas)
            return
        }
        val d = frame ?: return
        d.setBounds(0, 0, width, height)
        d.draw(canvas)
        drawTail(canvas)
    }

    /**
     * الريج: تجويف الفم، الأساس (فيه فتحة)، والفك فوقهم — الفك بينزل بمقدار [jawLevel] وبيلف حوالين
     * مفصله بنفس نسبة الصورة الأصلية. فوقهم تنفس خفيف عشان مايبقاش مجمّد.
     */
    private fun drawRig(canvas: Canvas, base: Bitmap, jaw: Bitmap) {
        if (base.width <= 0 || base.height <= 0) return
        val sc = min(width.toFloat() / base.width, height.toFloat() / base.height)
        val ox = (width - base.width * sc) / 2f
        val t = System.currentTimeMillis() / 1000f
        val breath = sin(t * 1.6f) * 1.4f
        /* الصوت بيزوّد ميل الراس وهزتها، فالكلام بيبان له وزن. */
        val bob = breath - jawLevel * 1.6f
        val tilt = sin(t * 0.9f) * 1.1f + jawLevel * 2.2f
        val oy = (height - base.height * sc) / 2f + bob

        canvas.save()
        canvas.rotate(tilt, width / 2f, height / 2f)
        canvas.translate(ox, oy)
        canvas.scale(sc, sc)

        val ear = 3.2f * jawLevel
        rigEarL?.let {
            canvas.save()
            canvas.rotate(-ear, EAR_PIVOT_X_L, EAR_PIVOT_Y)
            canvas.drawBitmap(it, 0f, 0f, null)
            canvas.restore()
        }
        rigEarR?.let {
            canvas.save()
            canvas.rotate(ear, EAR_PIVOT_X_R, EAR_PIVOT_Y)
            canvas.drawBitmap(it, 0f, 0f, null)
            canvas.restore()
        }

        rigCavity?.let { canvas.drawBitmap(it, 0f, 0f, null) }
        canvas.drawBitmap(base, 0f, 0f, null)

        val hingeY = HINGE_RATIO * base.height
        canvas.save()
        canvas.translate(0f, DROP_RATIO * base.height * jawLevel)
        canvas.rotate(-JAW_TILT_DEG * jawLevel, base.width / 2f, hingeY)
        canvas.scale(1f + JAW_WIDTH * jawLevel, 1f, base.width / 2f, hingeY)
        canvas.drawBitmap(jaw, 0f, 0f, null)
        canvas.restore()

        val gaze = sin(t * 0.7f) * GAZE_PX
        rigPupilL?.let { canvas.drawBitmap(it, gaze, 0f, null) }
        rigPupilR?.let { canvas.drawBitmap(it, gaze, 0f, null) }

        canvas.restore()
    }

    /**
     * الديل: بيتلف حوالين أصله بزاوية حسب الحالة — هدوء في السماع والتفكير، رجة أسرع في الترحيب،
     * ميل خفيف مع الكلام، وتمايل بطيء في السكون. الحركة من الكود مش متحركة في الفريمات.
     */
    private fun drawTail(canvas: Canvas) {
        val t = tail ?: return
        if (t.width <= 0 || t.height <= 0) return
        val sc = min(width.toFloat() / t.width, height.toFloat() / t.height)
        val ox = (width - t.width * sc) / 2f
        val oy = (height - t.height * sc) / 2f
        canvas.save()
        canvas.translate(ox, oy)
        canvas.scale(sc, sc)
        canvas.rotate(tailAngle(), TAIL_PIVOT_X, TAIL_PIVOT_Y)
        canvas.drawBitmap(t, 0f, 0f, null)
        canvas.restore()
    }

    private fun tailAngle(): Float {
        val t = System.currentTimeMillis() / 1000f
        return when (state) {
            AvatarState.State.GREETING -> 9f * sin(t * 14f)
            AvatarState.State.TALKING -> 4f * sin(t * 4.4f)
            AvatarState.State.LISTENING, AvatarState.State.THINKING -> 1.5f * sin(t * 1.2f)
            AvatarState.State.IDLE -> 3.5f * sin(t * 1.8f)
        }
    }

    /** API 28+: أنيميشن حقيقي. الأقدم: أول إطار بس — صورة ثابتة، مفيش استثناء. */
    private fun decode(asset: String): Drawable? {
        val bytes = readBytes(asset) ?: return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            /* المصدر من ByteBuffer: نفس اللي بيقرا الملف، بس من الذاكرة بعد فك base64. */
            val src = android.graphics.ImageDecoder.createSource(java.nio.ByteBuffer.wrap(bytes))
            return android.graphics.ImageDecoder.decodeDrawable(src)
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { BitmapDrawable(resources, it) }
    }

    private fun decodeBitmap(asset: String): Bitmap? {
        val bytes = readBytes(asset) ?: return null
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }

    /** الأصل نص base64 — بيتفكّ هنا لبايتات الصورة. */
    private fun readBytes(asset: String): ByteArray? = try {
        val text = context.assets.open(asset).use { it.readBytes().toString(Charsets.UTF_8) }
        android.util.Base64.decode(text, android.util.Base64.DEFAULT)
    } catch (_: Throwable) {
        null
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == View.VISIBLE) {
            if (running) start()
        } else {
            stop()
        }
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }
}
