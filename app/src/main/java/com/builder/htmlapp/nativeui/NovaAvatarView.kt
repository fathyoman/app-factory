package com.builder.htmlapp.nativeui

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.os.Handler
import android.os.Looper

/**
 * Small local Nova avatar. The two WebP frames are loaded from app assets; no network,
 * camera, microphone or additional permission is needed. Audio playback drives the mouth loop.
 */
internal class NovaAvatarView(context: Context) : LinearLayout(context) {
    enum class State { IDLE, LISTENING, THINKING, SPEAKING }

    private val image = ImageView(context)
    private val caption = TextView(context)
    private val handler = Handler(Looper.getMainLooper())
    private var openFrame = false
    private var enlarged = false
    private var current: State? = null
    private val openBitmap = load("nova-avatar-open.webp")
    private val closedBitmap = load("nova-avatar-closed.webp")
    private val mouthTick = object : Runnable {
        override fun run() {
            if (current != State.SPEAKING) return
            openFrame = !openFrame
            showFrame()
            handler.postDelayed(this, 145L)
        }
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        setPadding(dp(8), dp(2), dp(8), dp(2))
        image.scaleType = ImageView.ScaleType.CENTER_CROP
        image.setBackgroundColor(Color.TRANSPARENT)
        addView(image, LayoutParams(dp(66), dp(66)))
        caption.textSize = 12f
        caption.setTextColor(Color.rgb(80, 105, 115))
        caption.setTypeface(caption.typeface, Typeface.BOLD)
        caption.setPadding(dp(10), 0, dp(8), 0)
        addView(caption, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        contentDescription = "أفاتار نوفا"
        setOnClickListener {
            enlarged = !enlarged
            val size = if (enlarged) 104 else 66
            image.layoutParams = image.layoutParams.apply {
                width = dp(size)
                height = dp(size)
            }
        }
        showFrame()
        setState(State.IDLE)
    }

    fun setState(next: State) {
        if (current == next) return
        current = next
        handler.removeCallbacks(mouthTick)
        when (next) {
            State.IDLE -> { caption.text = "نوفا معاك"; openFrame = false; showFrame() }
            State.LISTENING -> { caption.text = "سامعاك…"; openFrame = false; showFrame() }
            State.THINKING -> { caption.text = "بفكر…"; openFrame = false; showFrame() }
            State.SPEAKING -> {
                caption.text = "بتكلم…"
                openFrame = true
                showFrame()
                handler.postDelayed(mouthTick, 145L)
            }
        }
    }

    private fun showFrame() {
        val frame = if (openFrame) openBitmap ?: closedBitmap else closedBitmap ?: openBitmap
        if (frame != null) image.setImageBitmap(frame)
        else {
            image.setImageDrawable(null)
            image.setBackgroundColor(Color.rgb(218, 242, 247))
            image.contentDescription = "🧌"
        }
    }

    private fun load(name: String) = try {
        context.assets.open(name).use { BitmapFactory.decodeStream(it) }
    } catch (_: Throwable) { null }

    fun dispose() { handler.removeCallbacks(mouthTick); current = null }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()
}
