
package com.builder.htmlapp

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.Log
import com.builder.htmlapp.engine.OcrEngine

/** Debug-only: renders known text into a bitmap and runs OcrEngine on it. Results go to logcat tag NOVA_OCR. */
class OcrSelfTestReceiver : BroadcastReceiver() {

    override fun onReceive(ctx: Context, intent: Intent) {
        val pending = goAsync()
        if (intent.action == "com.builder.htmlapp.OCR_CMD") {
            Thread {
                try {
                    // debug only: allow the Settings app for this test, then run the real /ocr command
                    ctx.getSharedPreferences("nova_policy", Context.MODE_PRIVATE).edit()
                        .putString("allowed", "com.android.settings").commit()
                    val out = NovaCommands.dispatch(ctx, null, "/ocr")
                    Log.i(TAG, "OCR_CMD_RESULT: " + out.replace("\n", " | "))
                } catch (t: Throwable) {
                    Log.e(TAG, "OCR_CMD_ERROR: $t")
                } finally {
                    Log.i(TAG, "OCR_CMD_DONE")
                    pending.finish()
                }
            }.start()
            return
        }
        if (intent.action == "com.builder.htmlapp.DSL_CMD") {
            Thread {
                try {
                    // debug only: allow the Settings app, then dump the screen through ScreenDsl
                    ctx.getSharedPreferences("nova_policy", Context.MODE_PRIVATE).edit()
                        .putString("allowed", "com.android.settings").commit()
                    val svc = NovaAccessibilityService.instance
                    val r = svc?.dumpScreen()
                    if (r == null) {
                        Log.e(TAG, "DSL_ERROR: dumpScreen null (service off or app not allowed)")
                    } else {
                        Log.i(TAG, "DSL_META: pkg=" + r.foregroundPackage + " nodes=" + r.nodes.size + " truncated=" + r.truncated)
                        for (line in r.text.split("\n").take(40)) Log.i(TAG, "DSL_RESULT: " + line)
                    }
                } catch (t: Throwable) {
                    Log.e(TAG, "DSL_ERROR: $t")
                } finally {
                    Log.i(TAG, "DSL_DONE")
                    pending.finish()
                }
            }.start()
            return
        }
        if (intent.action == "com.builder.htmlapp.NANO_OCR_SELFTEST") {
            Thread {
                try {
                    /* «نوفا يشوف»: صفحة عربية مرسومة على الجهاز، بتتقرا بالموديل اللي في الـAPK، من
                       غير نت. الأرقام اللي بتطلع هنا هي الزمن الحقيقي على معالج الجهاز. */
                    val page = renderPage()
                    val nano = com.builder.htmlapp.ocr.NanoOcr(ctx)
                    Log.i(TAG, "NANO_READY: " + nano.ready() + " why=" + nano.why())
                    val r = nano.read(page)
                    if (r == null) {
                        Log.e(TAG, "NANO_OCR_FAIL: " + nano.why())
                    } else {
                        Log.i(TAG, "NANO_OCR_LINES: " + r.lines)
                        Log.i(TAG, "NANO_OCR_MS: " + r.ms)
                        Log.i(TAG, "NANO_OCR_SCALE: " + r.scale)
                        Log.i(TAG, "NANO_OCR_ENGINE: " + r.engine)
                        for (line in r.text.split("\n")) Log.i(TAG, "NANO_OCR_RESULT: " + line)
                    }
                } catch (t: Throwable) {
                    Log.e(TAG, "NANO_OCR_ERROR: $t")
                } finally {
                    Log.i(TAG, "NANO_OCR_DONE")
                    pending.finish()
                }
            }.start()
            return
        }
        Thread {
            try {
                val ocr = OcrEngine(ctx.filesDir)
                Log.i(TAG, "ready=" + ocr.isReady())
                Log.i(TAG, "OCR_RESULT_EN: " + ocr.read(render("Nova reads text offline 12345")))
                Log.i(TAG, "OCR_RESULT_AR: " + ocr.read(render("مرحبا بك في نوفا")))
            } catch (t: Throwable) {
                Log.e(TAG, "OCR_ERROR: $t")
            } finally {
                Log.i(TAG, "OCR_DONE")
                pending.finish()
            }
        }.start()
    }

    /** A receipt-like page: five lines, Arabic and digits, on white. */
    private fun renderPage(): Bitmap {
        val bmp = Bitmap.createBitmap(1000, 700, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color.BLACK
        p.textSize = 54f
        p.textAlign = Paint.Align.RIGHT
        val lines = listOf(
            "مطعم الشرقاوي",
            "شارع الجيش - طنطا",
            "الاجمالي 205.00",
            "التاريخ: 20/12/2026",
            "شكرا لزيارتكم"
        )
        var y = 110f
        for (line in lines) {
            c.drawText(line, 950f, y, p)
            y += 120f
        }
        return bmp
    }

    private fun render(text: String): Bitmap {
        val bmp = Bitmap.createBitmap(1200, 220, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color.BLACK
        p.textSize = 90f
        c.drawText(text, 40f, 140f, p)
        return bmp
    }

    companion object { private const val TAG = "NOVA_OCR" }
}
