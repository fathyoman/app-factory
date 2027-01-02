package com.builder.htmlapp.nativeui

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.View
import android.widget.ImageView
import java.util.concurrent.Executors

/**
 * الوحش بتاع نوفا: صورة WebP متحركة فوق شريط الكتابة.
 *
 * حالتين بس: idle (الفم مقفول) و talking (الفم بيتحرك مع الكلام). الأنيميشن الحقيقي محتاج أندرويد ٩
 * (API 28)؛ على الأقدم بتظهر أول صورة ثابتة والكود ما بيقعش.
 *
 * ليه من `assets` مش `res/drawable`: من غير R، فالملف بيتقرا ويتقاس في الهارنس زي أي كلاس عادي.
 * وفك الفريمات بيتعمل مرة واحدة على خيط خلفي وبيتكاش — مفيش فك على خيط الواجهة مع كل كلمة.
 */
class MonsterAvatarView(context: Context) : ImageView(context) {

    companion object {
        const val ASSET_IDLE = "avatar/avatar_idle.webp"
        const val ASSET_TALK = "avatar/avatar_talk.webp"

        /** المقاس اللي طلبه فا: ٨٤×٩٤dp فوق شريط الكتابة، خلفية شفافة. */
        const val WIDTH_DP = 84
        const val HEIGHT_DP = 94
    }

    private val decoder = Executors.newSingleThreadExecutor { r ->
        Thread(r, "nova-avatar-decode").apply { isDaemon = true }
    }

    /** الصور المفكوكة، مرة واحدة لكل حالة. */
    private val cache = HashMap<String, Drawable>()
    private var animated: AnimatedImageDrawable? = null
    private var talking = false
    private var running = false

    init {
        scaleType = ScaleType.FIT_CENTER
        setBackgroundColor(0x00000000)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        load(if (talking) ASSET_TALK else ASSET_IDLE)
    }

    fun isTalking(): Boolean = talking

    /** بدّل بين idle و talking. آمن تتنده كل ما الكلام يبدأ/يخلص. */
    fun setTalking(value: Boolean) {
        if (talking == value) return
        talking = value
        load(if (value) ASSET_TALK else ASSET_IDLE)
    }

    /** شغّل الأنيميشن (لما الشاشة تبان). */
    fun start() {
        running = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val d = animated ?: return
            if (!d.isRunning) d.start()
        }
    }

    /** وقّف الأنيميشن (الخلفية، أو لما الوحش يتطفي). */
    fun stop() {
        running = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try { animated?.stop() } catch (_: Throwable) { }
        }
    }

    /** نضّف لما الشاشة تتمسح. */
    fun release() {
        stop()
        animated = null
        setImageDrawable(null)
        cache.clear()
        try { decoder.shutdownNow() } catch (_: Throwable) { }
    }

    private fun load(asset: String) {
        cache[asset]?.let { apply(it); return }
        decoder.execute {
            val d = try { decode(asset) } catch (_: Throwable) { null }
            if (d == null) return@execute
            post {
                cache[asset] = d
                /* ممكن الكلام يكون اتغيّر وهو بيفك: بنعرض بس لو الحالة الحالية لسه هي دي. */
                if (asset == (if (talking) ASSET_TALK else ASSET_IDLE)) apply(d)
            }
        }
    }

    private fun apply(d: Drawable) {
        setImageDrawable(d)
        animated = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) d as? AnimatedImageDrawable else null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try { animated?.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE } catch (_: Throwable) { }
        }
        if (running) start()
    }

    /** API 28+: أنيميشن حقيقي. الأقدم: أول إطار بس — صورة ثابتة، مفيش استثناء. */
    private fun decode(asset: String): Drawable? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val src = android.graphics.ImageDecoder.createSource(context.assets, asset)
            return android.graphics.ImageDecoder.decodeDrawable(src)
        }
        return context.assets.open(asset).use { input ->
            BitmapFactory.decodeStream(input)?.let { BitmapDrawable(resources, it) }
        }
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
