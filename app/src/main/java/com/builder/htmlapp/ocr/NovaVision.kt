package com.builder.htmlapp.ocr

import android.app.Activity
import android.webkit.JavascriptInterface
import com.builder.htmlapp.access.TrustedCaller
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * The page's door to "Nova sees": an image in, the text on it out, on the phone, with no network.
 *
 * Same shape as the local brain's bridge, for the same reason: a JavaScript bridge call blocks the
 * page until the Java method returns, and reading a page takes about a second. So the page starts a
 * job, polls it, and keeps painting while the model works.
 *
 * Nothing here reaches the network and nothing here writes a file: the image arrives as base64 from
 * the page, the text goes back as JSON, and the model files are read from the APK's assets.
 */
class NovaVision(private val activity: Activity, private val trusted: TrustedCaller) {

    private val ocr by lazy { NanoOcr(activity.applicationContext) }

    /**
     * قارئ الورقة: بيكشف السطور ويقرا كل سطر لوحده، وده اللي بيفرق على صفحة كتاب كاملة.
     * لو ما اشتغلش (الموديل مش في الـAPK، أو رجّع فاضي) بننزل لـ[NanoOcr].
     */
    private val waraqa by lazy { WaraqaOcr(activity.applicationContext) }
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "nova-vision").apply { isDaemon = true } }
    private val ids = AtomicInteger(0)
    private val lock = Any()
    private var currentId = 0
    private var done = true
    private var result: String? = null
    private var busy = false

    /** Whether the model is in this build and opens. Read, not assumed. */
    @JavascriptInterface
    fun statusJson(): String {
        if (!trusted.ok()) return ""
        val waraqaReady = try { waraqa.ready() } catch (t: Throwable) { false }
        val nanoReady = try { ocr.ready() } catch (t: Throwable) { false }
        val ready = waraqaReady || nanoReady
        return JSONObject().apply {
            put("ready", ready)
            put("engine", if (waraqaReady) WaraqaOcr.ENGINE else NanoOcr.ENGINE)
            put("model", if (waraqaReady) WaraqaOcr.MODEL else NanoOcr.MODEL)
            put("waraqa", waraqaReady)
            put("nano", nanoReady)
            put("why", if (ready) "" else try {
                (waraqa.why() + " / " + ocr.why()).trim()
            } catch (t: Throwable) { t.message ?: "not loaded" })
        }.toString()
    }

    /** Start reading one image. Answers at once: {"id":N} or {"busy":true}. */
    @JavascriptInterface
    fun readStart(base64: String): String {
        if (!trusted.ok()) return ""
        if (base64.isNullOrEmpty()) return "{\"ok\":false,\"reason\":\"empty image\"}"
        val id: Int
        synchronized(lock) {
            if (!done || busy) return "{\"busy\":true}"
            id = ids.incrementAndGet()
            currentId = id
            done = false
            busy = true
            result = null
        }
        try {
            worker.execute {
                val out = try {
                    /* ورقة الأول: بتقرا صفحة كاملة سطر سطر. لو ما اشتغلتش أو رجّعت فاضي،
                       NanoOcr هي اللي بتقرا — الفشل هنا مش نهاية الطريق. */
                    val page = try {
                        waraqa.readBase64(base64)
                    } catch (t: Throwable) {
                        null
                    }
                    if (page != null) {
                        JSONObject().put("ok", true)
                            .put("text", page.text)
                            .put("lines", page.lines)
                            .put("ms", page.ms)
                            .put("confidence", Math.round(page.confidence * 1000) / 1000.0)
                            .put("scale", Math.round(page.scale * 100) / 100.0)
                            .put("engine", page.engine).toString()
                    } else {
                        val r = ocr.readBase64(base64)
                        if (r == null) {
                            val why = (waraqa.why() + " / " + ocr.why()).trim().trim('/').trim()
                            JSONObject().put("ok", false)
                                .put("reason", why.ifEmpty { "the image could not be decoded" }).toString()
                        } else {
                            JSONObject().put("ok", true)
                                .put("text", r.text)
                                .put("lines", r.lines)
                                .put("ms", r.ms)
                            /* بنقول للصفحة إذا الصورة اتصلّحت (اتصغّرت) قبل القراية وبكام، عشان
                               رقم على صورة كبيرة يبقى مفهوم بدل ما يبان قراية وحشة من غير سبب. */
                                .put("scale", Math.round(r.scale * 100) / 100.0)
                                .put("engine", r.engine).toString()
                        }
                    }
                } catch (t: Throwable) {
                    JSONObject().put("ok", false)
                        .put("reason", t.javaClass.simpleName + ": " + (t.message ?: "")).toString()
                } finally {
                    synchronized(lock) { busy = false }
                }
                synchronized(lock) { if (currentId == id) { result = out; done = true } }
            }
        } catch (t: Throwable) {
            synchronized(lock) { busy = false; done = true; result = "{\"ok\":false,\"reason\":\"no worker\"}" }
        }
        return "{\"id\":$id}"
    }

    /** {"pending":true} while it works, the job's own JSON when it is done, {"gone":true} for an old id. */
    @JavascriptInterface
    fun readPoll(id: Int): String {
        if (!trusted.ok()) return ""
        synchronized(lock) {
            if (id != currentId) return "{\"gone\":true}"
            if (!done) return "{\"pending\":true}"
            return result ?: "{\"ok\":false,\"reason\":\"no result\"}"
        }
    }
}
