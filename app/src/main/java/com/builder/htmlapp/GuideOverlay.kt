package com.builder.htmlapp

import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager

/**
 * The mark that guide mode leaves on the screen: a ring around the control Nova found, with the line
 * that says what it is, for a few seconds, then gone.
 *
 * It lives in a window of type accessibility overlay, which is the only kind this service may add,
 * and it never takes a touch: the press that matters is the person's own.
 */
object GuideOverlay {

    private const val SHOW_MS = 6_000L

    private var view: View? = null
    private val handler = Handler(Looper.getMainLooper())

    @JvmStatic
    fun show(ctx: Context, bounds: Rect, text: String) {
        if (bounds == null || bounds.width() <= 0 || bounds.height() <= 0) return
        val run = Runnable {
            try {
                hideNow()
                val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                val pad = 12
                val v = View(ctx)
                val ring = GradientDrawable()
                ring.setColor(Color.TRANSPARENT)
                ring.setStroke(6, Color.parseColor("#22D3EE"))
                ring.cornerRadius = 24f
                v.background = ring
                v.contentDescription = text
                val lp = WindowManager.LayoutParams(
                    bounds.width() + pad * 2,
                    bounds.height() + pad * 2,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    android.graphics.PixelFormat.TRANSLUCENT
                )
                lp.x = bounds.left - pad
                lp.y = bounds.top - pad
                wm.addView(v, lp)
                view = v
                handler.postDelayed({ hideNow() }, SHOW_MS)
            } catch (t: Throwable) {
                view = null
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) run.run() else handler.post(run)
    }

    @JvmStatic
    fun hideNow() {
        val v = view ?: return
        view = null
        try {
            val ctx = v.context
            val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            wm.removeView(v)
        } catch (t: Throwable) { }
    }
}
