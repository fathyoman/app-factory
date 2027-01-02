package com.builder.htmlapp.nativeui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import java.util.Random

/**
 * الوحش بتاع نوفا فوق شريط الكتابة.
 *
 * بيت رسم من طبقات (rig) على Canvas: الأساس، الفك، تجويف الفم، الودان، البؤبؤ، والجفون.
 * كل حاجة بتتحرك من الكود بمعدل الفريمات بتاع الشاشة، مش من صور متحركة، فالحالات بتتلاقى
 * ببعضها بدل ما تقطع، والتعبيرات (فرحان/متفاجئ/زعلان/جاد) بتتضاف على نفس الحالة.
 *
 * الطبقات ثلاث نسخ: ١٢٨×١٤٤ للحجم الصغير، ٢٥٦×٢٨٨ للشاشات الكثيفة، و٥١٢×٥٧٦ للحجم الكبير.
 * الاختيار بعرض الـView، والنسخة الكبيرة اختيارية.
 *
 * الأصل نص base64 لأن المستودع بياخد نص بس، وبيتفكّ لبايتات وقت القراءة.
 */
class MonsterAvatarView(context: Context) : View(context) {

    companion object {
        /** المقاس اللي طلبه فا: ٨٤×٩٤dp فوق شريط الكتابة، خلفية شفافة. */
        const val WIDTH_DP = 84
        const val HEIGHT_DP = 94

        /** عتبات اختيار النسخة: بالبكسل مش بالـdp، لأن الكثافة هي اللي بتحدد الوضوح. */
        const val TIER_FULL_MIN_WIDTH = 360
        const val TIER_HD_MIN_WIDTH = 150

        const val TIER_FULL = "_full"
        const val TIER_HD = "_hd"
        const val TIER_SMALL = ""

        /** أسماء الطبقات زي ما هي في assets/avatar. */
        val LAYERS = listOf(
            "tail", "base", "jaw", "cavity", "ear_l", "ear_r", "pupil_l", "pupil_r", "lid_l", "lid_r"
        )

        fun assetName(layer: String, tier: String): String = "avatar/avatar_rig_$layer$tier.webp.b64"

        /* كل النسب دي في مساحة تصميم ١٠٢٤×١١٥٢ (نفس كادر الحالات المتحركة). */
        private const val DESIGN_W = 1024f
        private const val DESIGN_H = 1152f
        private const val HINGE_Y = 658f
        private const val DROP = 58f
        private const val JAW_TILT_DEG = 5.7f
        private const val JAW_WIDTH = 0.07f
        /* الديل مفصلها عند اتصالها بالجسم، وبتلف حواليه زي الفك. */
        private const val TAIL_PIVOT_X = 205f
        private const val TAIL_PIVOT_Y = 1000f
        private const val EAR_L_X = 300f
        private const val EAR_R_X = 724f
        private const val EAR_Y = 536f
        private const val GAZE_MAX = 10f
        private const val LID_TRAVEL = 124f
        private const val PUPIL_L_X = 414f
        private const val PUPIL_L_Y = 524f
        private const val PUPIL_R_X = 644f
        private const val PUPIL_R_Y = 537f

        /** سرعة اللحاق بالوضع الهدف: كل ما أعلى، الانتقال بين الحالات أسرع. */
        private const val EASE = 9f

        /** طول حركة اللمس. */
        private const val TAP_MS = 520L

        /** طول حركة الترحيب وحركة الخطأ. */
        private const val GREET_MS = 1250L
        private const val ERROR_MS = 850L
    }

    /** كل أرقام الوضع في مساحة التصميم. الافتراضي = ساكت ساكن. */
    private data class Pose(
        val jaw: Float = 0f,
        val wide: Float = 0f,
        val lidL: Float = 0f,
        val lidR: Float = 0f,
        val round: Float = 0f,
        val gazeX: Float = 0f,
        val gazeY: Float = 0f,
        val pupilScale: Float = 1f,
        val earL: Float = 0f,
        val earR: Float = 0f,
        val tilt: Float = 0f,
        val bob: Float = 0f
    )

    private val decoder = Executors.newSingleThreadExecutor { r ->
        Thread(r, "nova-avatar-decode").apply { isDaemon = true }
    }

    private val layers = HashMap<String, Bitmap>()
    private var tier = TIER_SMALL
    private var askedTier: String? = null
    @Volatile private var released = false

    private var state = AvatarState.State.IDLE
    private var running = false
    private var stateSince = System.currentTimeMillis()
    private var lastFrameAt = 0L

    private var jawDriven = false

    /** شكل الفم من الصوت: الفتحة والعرض والتقوير. بيتحدّث من مشغّل الصوت كل ٣٣ مللي. */
    var mouthShape: MouthShape = MouthShape()
        set(value) {
            field = value
            jawLevel = value.open
        }

    /** لمسة على الوحش: حركة قصيرة فوق أي حالة، من غير ما تلمس الآلة. */
    private var tapAt = 0L

    /** لمّة خلفية ناعمة وقت الكلام: مرسومة في الـView، مش في الأصول. */
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var glow: RadialGradient? = null

    /** رمش عشوائي: مفيش إيقاع ثابت يبان آلي على مدى محادثة طويلة. */
    private val rnd = Random()
    private var nextBlinkAt = 0L
    private var blinkAt = 0L
    private var expression = AvatarExpression.NONE
    private var reaction = AvatarReaction.NONE
    private var reactionSince = 0L

    private var pose = Pose()
    private var current = Pose()

    /**
     * متوافق مع اللي كان قبل كده: الفك بيتحرك بالصوت الحقيقي لما الكونترولر يوصّل مصدر المستوى.
     * الريج بقى شغال في كل الأحوال، فالفлаг ده بس بيصفّر المستوى لما المصدر يتفصل.
     */
    fun setJawDriven(on: Boolean) {
        jawDriven = on
        if (!on) jawLevel = 0f
    }

    /** مستوى فتح الفك ٠..١، جاي من الصوت الحقيقي. */
    var jawLevel: Float = 0f
        set(value) {
            val v = if (value < 0f) 0f else if (value > 1f) 1f else value
            field = v
        }

    init {
        setBackgroundColor(0x00000000)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        loadTier()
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
        stateSince = System.currentTimeMillis()
        if (next != AvatarState.State.TALKING) jawLevel = 0f
        invalidate()
    }

    /**
     * التعبير المرتبط بالرد: الشات بيقول الوحش يبان فرحان ولا زعلان، ويفضل كده لحد ما يتغيّر
     * أو الحالة تتغيّر. [AvatarExpression.NONE] بيرجّعه لشكل الحالة.
     */
    fun setExpression(next: AvatarExpression) {
        if (expression == next) return
        expression = next
        invalidate()
    }

    fun currentExpression(): AvatarExpression = expression

    /**
     * حركة قصيرة مرة واحدة: [AvatarReaction.WAITING] بتفضل ماسكة طول ما الشات مستني رد
     * (بتتقفل بـ [clearReaction])، و[AvatarReaction.ERROR] بتخلص لوحدها.
     */
    fun playReaction(next: AvatarReaction) {
        reaction = next
        reactionSince = System.currentTimeMillis()
        invalidate()
    }

    fun currentReaction(): AvatarReaction = reaction

    fun clearReaction() {
        if (reaction == AvatarReaction.NONE) return
        reaction = AvatarReaction.NONE
        invalidate()
    }

    fun start() {
        if (running) return
        running = true
        lastFrameAt = 0L
        invalidate()
    }

    fun stop() {
        running = false
    }

    fun release() {
        if (released) return
        released = true
        stop()
        layers.values.forEach { try { it.recycle() } catch (_: Throwable) { } }
        layers.clear()
        try { decoder.shutdownNow() } catch (_: Throwable) { }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        buildGlow()
        if (tierFor(w) != tier) loadTier()
    }

    /** لمّة دايرية من غير أصول: بتتحسب مرة عند المقاس وبتتلوّن كل فريم. */
    private fun buildGlow() {
        if (width <= 0 || height <= 0) return
        val r = maxOf(width, height) * 0.62f
        glow = try {
            RadialGradient(
                width / 2f, height * 0.42f, r,
                intArrayOf(Color.argb(150, 110, 205, 255), Color.argb(0, 110, 205, 255)),
                floatArrayOf(0.22f, 1f),
                Shader.TileMode.CLAMP
            )
        } catch (_: Throwable) {
            null
        }
    }

    private fun tierFor(w: Int): String = when {
        w >= TIER_FULL_MIN_WIDTH -> TIER_FULL
        w >= TIER_HD_MIN_WIDTH -> TIER_HD
        else -> TIER_SMALL
    }

    /**
     * يحمل أعلى جودة متاحة كاملة. لو ملف واحد في النسخة المطلوبة ناقص أو تالف، ينزل تلقائيًا
     * للنسخة الأقل بدل ما يعرض وحش ناقص (رأس من غير عين أو فك مثلًا).
     */
    private fun loadTier() {
        if (released) return
        val want = tierFor(width)
        if (askedTier == want && layers.isNotEmpty()) return
        askedTier = want
        val candidates = when (want) {
            TIER_FULL -> listOf(TIER_FULL, TIER_HD, TIER_SMALL)
            TIER_HD -> listOf(TIER_HD, TIER_SMALL)
            else -> listOf(TIER_SMALL)
        }
        try {
            decoder.execute {
                var loaded: HashMap<String, Bitmap>? = null
                var loadedTier = want
                for (candidate in candidates) {
                    if (released) break
                    val attempt = HashMap<String, Bitmap>()
                    for (name in LAYERS) {
                        val bitmap = try { decodeBitmap(assetName(name, candidate)) } catch (_: Throwable) { null }
                        if (bitmap != null) attempt[name] = bitmap
                    }
                    if (LAYERS.all { attempt.containsKey(it) }) {
                        loaded = attempt
                        loadedTier = candidate
                        break
                    }
                    attempt.values.forEach { try { it.recycle() } catch (_: Throwable) { } }
                }
                post {
                    val ready = loaded
                    if (released || askedTier != want || ready == null) {
                        ready?.values?.forEach { try { it.recycle() } catch (_: Throwable) { } }
                        return@post
                    }
                    layers.values.forEach { try { it.recycle() } catch (_: Throwable) { } }
                    layers.clear()
                    layers.putAll(ready)
                    tier = loadedTier
                    invalidate()
                }
            }
        } catch (_: Throwable) {
            // ممكن الـView يكون اتعمله release بالفعل؛ ممنوع فشل التحميل يوقع الشات.
        }
    }

    private fun decodeBitmap(asset: String): Bitmap? {
        val text = context.assets.open(asset).use { it.readBytes().toString(Charsets.UTF_8) }
        val bytes = android.util.Base64.decode(text, android.util.Base64.DEFAULT)
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val base = layers["base"] ?: return
        if (base.width <= 0 || base.height <= 0) return

        val now = System.currentTimeMillis()
        val dt = if (lastFrameAt == 0L) 0.016f else ((now - lastFrameAt).coerceIn(1L, 120L) / 1000f)
        lastFrameAt = now

        val t = now / 1000f
        pose = targetPose(t, now)
        val k = 1f - exp(-EASE * dt)
        current = lerp(current, pose, k)

        /* لمّة خلف الوحش وهو بيتكلم، قوّتها من فتحة الفم نفسها. */
        if (state == AvatarState.State.TALKING) {
            val g = glow
            if (g != null) {
                glowPaint.shader = g
                glowPaint.alpha = (60 + 130 * current.jaw).toInt().coerceIn(0, 200)
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), glowPaint)
            }
        }

        val bw = base.width.toFloat()
        val bh = base.height.toFloat()
        val kk = bw / DESIGN_W
        val sc = min(width / bw, height / bh)
        val ox = (width - bw * sc) / 2f
        val oy = (height - bh * sc) / 2f

        canvas.save()
        /* الميل حوالين نص الرسم، والهزة على المحور الرأسي، عشان الراس ما تخرجش من الكادر. */
        canvas.translate(width / 2f, height / 2f)
        canvas.rotate(current.tilt)
        canvas.translate(-width / 2f, -height / 2f)
        canvas.translate(ox, oy + current.bob * kk)
        canvas.scale(sc, sc)

        /* الديل ورا كل حاجة: بيتلف حوالين مفصله، والحركة من الحالة والتعبير. */
        layers["tail"]?.let {
            canvas.save()
            canvas.rotate(tailAngle(t), TAIL_PIVOT_X * kk, TAIL_PIVOT_Y * kk)
            canvas.drawBitmap(it, 0f, 0f, null)
            canvas.restore()
        }

        /* الودان ورا الراس. */
        layers["ear_l"]?.let {
            canvas.save()
            canvas.rotate(current.earL, EAR_L_X * kk, EAR_Y * kk)
            canvas.drawBitmap(it, 0f, 0f, null)
            canvas.restore()
        }
        layers["ear_r"]?.let {
            canvas.save()
            canvas.rotate(current.earR, EAR_R_X * kk, EAR_Y * kk)
            canvas.drawBitmap(it, 0f, 0f, null)
            canvas.restore()
        }

        layers["cavity"]?.let { canvas.drawBitmap(it, 0f, 0f, null) }
        canvas.drawBitmap(base, 0f, 0f, null)

        /* الفك: بينزل بمقدار الصوت، بيلف حوالين مفصله، وبيعرض شوية مع الفتح. */
        layers["jaw"]?.let { jaw ->
            val hingeY = HINGE_Y * kk
            canvas.save()
            canvas.translate(0f, DROP * kk * current.jaw)
            canvas.rotate(-JAW_TILT_DEG * current.jaw, bw / 2f, hingeY)
            canvas.scale(
                1f + current.wide - current.round * 0.10f,
                1f + current.round * 0.06f,
                bw / 2f, hingeY
            )
            canvas.drawBitmap(jaw, 0f, 0f, null)
            canvas.restore()
        }

        /* البؤبؤ: بيزح مع النظرة وبيصغر في الاندهاش. */
        val gx = current.gazeX.coerceIn(-GAZE_MAX, GAZE_MAX) * kk
        val gy = current.gazeY.coerceIn(-GAZE_MAX, GAZE_MAX) * kk
        layers["pupil_l"]?.let {
            canvas.save()
            canvas.translate(gx, gy)
            canvas.scale(current.pupilScale, current.pupilScale, PUPIL_L_X * kk, PUPIL_L_Y * kk)
            canvas.drawBitmap(it, 0f, 0f, null)
            canvas.restore()
        }
        layers["pupil_r"]?.let {
            canvas.save()
            canvas.translate(gx, gy)
            canvas.scale(current.pupilScale, current.pupilScale, PUPIL_R_X * kk, PUPIL_R_Y * kk)
            canvas.drawBitmap(it, 0f, 0f, null)
            canvas.restore()
        }

        /* الجفون فوق العين: lid=١ مقفول، و٠ مفتوح (بتطلع لفوق بره العين). */
        layers["lid_l"]?.let {
            canvas.save()
            canvas.translate(0f, -LID_TRAVEL * (1f - current.lidL) * kk)
            canvas.drawBitmap(it, 0f, 0f, null)
            canvas.restore()
        }
        layers["lid_r"]?.let {
            canvas.save()
            canvas.translate(0f, -LID_TRAVEL * (1f - current.lidR) * kk)
            canvas.drawBitmap(it, 0f, 0f, null)
            canvas.restore()
        }

        canvas.restore()

        if (running) postInvalidateOnAnimation()
    }

    private fun lerp(a: Pose, b: Pose, k: Float) = Pose(
        jaw = a.jaw + (b.jaw - a.jaw) * k,
        wide = a.wide + (b.wide - a.wide) * k,
        round = a.round + (b.round - a.round) * k,
        lidL = a.lidL + (b.lidL - a.lidL) * k,
        lidR = a.lidR + (b.lidR - a.lidR) * k,
        gazeX = a.gazeX + (b.gazeX - a.gazeX) * k,
        gazeY = a.gazeY + (b.gazeY - a.gazeY) * k,
        pupilScale = a.pupilScale + (b.pupilScale - a.pupilScale) * k,
        earL = a.earL + (b.earL - a.earL) * k,
        earR = a.earR + (b.earR - a.earR) * k,
        tilt = a.tilt + (b.tilt - a.tilt) * k,
        bob = a.bob + (b.bob - a.bob) * k
    )

    /** وضع الحالة الأساسي، وبعده التعبير، وبعده الحركة القصيرة. */
    private fun targetPose(t: Float, now: Long): Pose {
        var p = statePose(t, now)
        p = applyExpression(p)
        p = applyReaction(p, t, now)
        p = applyTap(p, now)
        return p
    }

    private fun statePose(t: Float, now: Long): Pose {
        val blink = blinkLid(now)
        return when (state) {
            AvatarState.State.TALKING -> {
                /* لو مفيش صوت حقيقي موصول، الفم بيتحرك بلوب كلام مصطنع بدل ما يقفل. */
                val shape = mouthShape
                val level = if (jawDriven) shape.open else synthTalk(t)
                Pose(
                jaw = level,
                wide = if (jawDriven) shape.wide * 0.12f - shape.round * 0.08f else JAW_WIDTH * level,
                round = if (jawDriven) shape.round else 0f,
                bob = -level * 4f,
                tilt = sin(t * 0.9f) * 1.1f + level * 2.2f,
                earL = -3.4f * level + sin(t * 1.3f) * 0.8f,
                earR = 3.4f * level - sin(t * 1.3f) * 0.8f,
                gazeX = sin(t * 0.6f) * 3f,
                gazeY = 1f
                )
            }
            AvatarState.State.LISTENING -> Pose(
                lidL = blink * 0.9f + 0.10f,
                lidR = blink * 0.9f + 0.10f,
                tilt = sin(t * 1.5f) * 1.6f,
                bob = -abs(sin(t * 1.5f)) * 3f,
                gazeY = 2f,
                earL = -3f,
                earR = 3f
            )
            AvatarState.State.THINKING -> Pose(
                lidL = 0.34f + blink * 0.6f,
                lidR = 0.34f + blink * 0.6f,
                tilt = sin(t * 0.62f) * 3.4f,
                gazeX = sin(t * 1.05f) * 8f + sin(t * 2.2f) * 2.5f,
                gazeY = -5f + sin(t * 1.6f) * 2f,
                earL = sin(t * 0.9f) * 2.5f,
                earR = -sin(t * 0.9f) * 2.5f,
                jaw = 0.04f
            )
            AvatarState.State.GREETING -> {
                val p = ((now - stateSince).toFloat() / GREET_MS).coerceIn(0f, 1f)
                val hop = sin(min(1f, p / 0.35f) * Math.PI.toFloat()) * 8f
                val wag = sin(p * Math.PI.toFloat() * 9f) * (1f - p) * 22f
                Pose(
                    jaw = 0.30f * sin(min(1f, p / 0.5f) * Math.PI.toFloat()),
                    wide = 0.06f,
                    bob = -hop,
                    tilt = sin(p * Math.PI.toFloat() * 6f) * (1f - p * 2.2f).coerceAtLeast(0f) * 3f,
                    earL = wag,
                    earR = -wag,
                    lidL = 0.25f,
                    lidR = 0.25f,
                    gazeX = sin(p * Math.PI.toFloat() * 2f) * 4f
                )
            }
            AvatarState.State.IDLE -> Pose(
                lidL = blink,
                lidR = blink,
                // تنفّس هادي بدل نطة دورية واضحة، مع حركة دقيقة غير متزامنة للأذنين.
                bob = sin(t * 0.72f) * 1.25f + sin(t * 0.19f) * 0.55f,
                tilt = sin(t * 0.31f) * 0.55f + sin(t * 0.13f) * 0.25f,
                // نظرات صغيرة متداخلة تمنع إحساس حركة البندول الآلية.
                gazeX = idleGazeX(t),
                gazeY = idleGazeY(t),
                earL = sin(t * 0.53f) * 0.8f,
                earR = -sin(t * 0.47f + 0.8f) * 0.8f
            )
        }
    }

    /**
     * زاوية الديل بالدرجات. الحركة من الحالة: رجة سريعة وواسعة في الترحيب، أهدى في الكلام،
     * تمايل بطيء في السكون، أبطأ في الانتظار، وساكنة خالص في الوجه الجاد.
     */
    private fun tailAngle(t: Float): Float {
        val stateAngle = when (state) {
            AvatarState.State.GREETING -> 13f * sin(t * 9f)
            AvatarState.State.TALKING -> 5f * sin(t * 3.2f) + 3f * current.jaw
            AvatarState.State.LISTENING -> 3.5f * sin(t * 1.1f)
            AvatarState.State.THINKING -> 3f * sin(t * 0.9f)
            AvatarState.State.IDLE -> 5f * sin(t * 0.55f)
        }
        val expr = when (expression) {
            AvatarExpression.HAPPY -> 6f * sin(t * 4.2f)
            AvatarExpression.SURPRISED -> 2f * sin(t * 6f)
            AvatarExpression.SAD -> 1.5f * sin(t * 0.8f)
            AvatarExpression.SERIOUS -> 0f
            AvatarExpression.NONE -> 0f
        }
        /* الجاد بيسكّت الديل، والانتظار بيهدّيه. */
        val still = expression == AvatarExpression.SERIOUS
        val damp = if (reaction == AvatarReaction.WAITING) 0.55f else 1f
        if (still) return 0f
        return (stateAngle + expr) * damp
    }

    /** نظرات سكون مركّبة وبطيئة؛ amplitudes صغيرة حتى لا تبدو العينان كأنهما بندول. */
    private fun idleGazeX(t: Float): Float =
        (sin(t * 0.17f) * 2.0f + sin(t * 0.071f + 1.7f) * 1.5f +
            sin(t * 0.43f + 0.4f) * 0.65f).coerceIn(-4.5f, 4.5f)

    private fun idleGazeY(t: Float): Float =
        (sin(t * 0.11f + 0.8f) * 0.9f + sin(t * 0.29f) * 0.35f).coerceIn(-1.8f, 1.8f)

    /**
     * حركة احتياطية للفم فقط عند غياب مصدر الصوت الحقيقي.
     * نبضات مقطعية مع فترات إغلاق قصيرة أقرب للكلام من موجة جيبية مستمرة.
     * عند وجود PCM/AudioSession لا تُستخدم هذه الدالة إطلاقًا.
     */
    private fun synthTalk(t: Float): Float {
        val phase = (t * 2.15f) % 1f
        val syllable = when {
            phase < 0.12f -> 0.10f
            phase < 0.36f -> 0.30f + 0.58f * abs(sin((phase - 0.12f) / 0.24f * Math.PI.toFloat()))
            phase < 0.49f -> 0.06f
            phase < 0.78f -> 0.22f + 0.48f * abs(sin((phase - 0.49f) / 0.29f * Math.PI.toFloat()))
            else -> 0.035f
        }
        val variation = 0.88f + 0.12f * sin(t * 0.73f + 0.6f)
        return (syllable * variation).coerceIn(0f, 0.82f)
    }

    /**
     * رمش بفواصل عشوائية (١٫٦–٥٫٢ ثانية) بدل إيقاع ثابت، وسيبها زي ما هي في الطول.
     * سايب الرمشة الواحدة زي ما هي؛ اللي اتغيّر إن ميعادها مش منتظم.
     */
    private fun blinkLid(now: Long): Float {
        if (state == AvatarState.State.TALKING) return 0f
        if (nextBlinkAt == 0L) nextBlinkAt = now + 1200 + rnd.nextInt(2600)
        if (blinkAt > 0L) {
            val q = (now - blinkAt) / 190f
            if (q >= 1f) {
                blinkAt = 0L
                nextBlinkAt = now + 1600 + rnd.nextInt(3600)
            } else {
                return sin(q * Math.PI.toFloat())
            }
        }
        if (now >= nextBlinkAt) {
            blinkAt = now
            return 0f
        }
        return 0f
    }

    private fun applyExpression(p: Pose): Pose = when (expression) {
        AvatarExpression.NONE -> p
        AvatarExpression.HAPPY -> p.copy(
            lidL = maxOf(p.lidL, 0.38f), lidR = maxOf(p.lidR, 0.38f),
            // لا نفتح الفم لمجرد انتهاء الرد؛ الفك يتبع الصوت فقط أثناء الكلام.
            jaw = if (state == AvatarState.State.TALKING) p.jaw else 0f,
            wide = if (state == AvatarState.State.TALKING) 0.10f else 0f,
            earL = -4f, earR = 4f, tilt = p.tilt - 1.2f
        )
        AvatarExpression.SURPRISED -> p.copy(
            lidL = 0f, lidR = 0f, pupilScale = 0.68f,
            jaw = maxOf(p.jaw, 0.5f), wide = -0.04f,
            earL = -12f, earR = 12f, tilt = p.tilt + 3f, bob = p.bob - 3f
        )
        AvatarExpression.SAD -> p.copy(
            lidL = 0.5f, lidR = 0.5f,
            gazeY = -4f, jaw = 0.06f, wide = -0.10f,
            earL = 8f, earR = -8f, tilt = p.tilt + 6f, bob = p.bob + 2f
        )
        AvatarExpression.SERIOUS -> p.copy(
            lidL = 0.28f, lidR = 0.72f,
            gazeX = -6f, jaw = 0f, wide = -0.05f,
            earL = 2f, earR = -2f, tilt = p.tilt - 4f
        )
    }

    private fun applyReaction(p: Pose, t: Float, now: Long): Pose = when (reaction) {
        AvatarReaction.NONE -> p
        AvatarReaction.WAITING -> p.copy(
            lidL = 0.45f, lidR = 0.45f,
            gazeX = 6f, gazeY = -6f,
            tilt = p.tilt - 3f, jaw = 0.05f,
            earL = -4f, earR = 4f,
            bob = p.bob + sin(t * 2.4f) * 2f
        )
        AvatarReaction.ERROR -> {
            val q = ((now - reactionSince).toFloat() / ERROR_MS).coerceIn(0f, 1f)
            if (q >= 1f) {
                reaction = AvatarReaction.NONE
                p
            } else {
                val env = sin(q * Math.PI.toFloat())
                p.copy(
                    lidL = 0.85f * env, lidR = 0.85f * env,
                    tilt = p.tilt + sin(q * Math.PI.toFloat() * 5f) * 4f * env,
                    earL = 10f * env, earR = -10f * env,
                    wide = -0.08f * env,
                    jaw = maxOf(p.jaw, 0.10f * env)
                )
            }
        }
    }

    /** لمسة: نطة صغيرة وودان مرفوعة ورمشة عين فرحانة، وبتتكرر مع كل لمسة من غير ما تلمس الحالة. */
    private fun applyTap(p: Pose, now: Long): Pose {
        if (tapAt <= 0L) return p
        val q = (now - tapAt).toFloat() / TAP_MS
        if (q >= 1f) {
            tapAt = 0L
            return p
        }
        val env = sin(q * Math.PI.toFloat())
        return p.copy(
            bob = p.bob - 6f * env,
            earL = p.earL - 10f * env,
            earR = p.earR + 10f * env,
            lidL = p.lidL + (0.75f - p.lidL) * env,
            lidR = p.lidR + (0.75f - p.lidR) * env,
            jaw = maxOf(p.jaw, 0.22f * env),
            wide = p.wide + 0.05f * env,
            tilt = p.tilt + sin(q * Math.PI.toFloat() * 4f) * 2.5f * env
        )
    }

    /** أي لمسة = حركة قصيرة واحدة؛ التكرار بيعيد تشغيلها من غير ما يغيّر الحالة أو التعبير. */
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                tapAt = System.currentTimeMillis()
                if (!running) start()
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP -> {
                performClick()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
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
