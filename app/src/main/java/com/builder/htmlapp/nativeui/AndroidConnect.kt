package com.builder.htmlapp.nativeui

import android.content.Context
import com.builder.htmlapp.NovaAccessibilityService
import com.builder.htmlapp.access.Access
import com.builder.htmlapp.access.Pairing

/**
 * [NativeConnectSkills.Link] فوق مسار الربط الموجود في التطبيق ([Pairing] و[Access]).
 *
 * مفيش مسار جديد: بنشغّل نفس السلسلة اللي شاشة الإعدادات بتشغّلها، وبنستنى المراحل تتغيّر،
 * وبعدها بنقرا الحالة الحقيقية من [Access] — مش من كلام السلسلة.
 */
class AndroidConnect(private val ctx: Context) : NativeConnectSkills.Link {

    override fun accessibilityOn(): Boolean = try {
        NovaAccessibilityService.instance != null
    } catch (t: Throwable) {
        false
    }

    override fun run(timeoutMs: Long): NativeConnectSkills.Result {
        val app = ctx.applicationContext
        val stages = ArrayList<String>()
        val started = try {
            Pairing.start(app) { _ -> }
            true
        } catch (t: Throwable) {
            false
        }
        if (!started) {
            return NativeConnectSkills.Result(stages, false, false, "مقدرتش أبدأ السلسلة: " + "استثناء")
        }
        stages.add("بدأت سلسلة الربط")

        val deadline = System.currentTimeMillis() + timeoutMs
        var last = ""
        while (System.currentTimeMillis() < deadline) {
            val s = try { Pairing.stage } catch (t: Throwable) { "" }
            if (s.isNotEmpty() && s != last) {
                stages.add(s)
                last = s
            }
            val running = try { Pairing.running } catch (t: Throwable) { false }
            if (!running && last.isNotEmpty()) break
            try { Thread.sleep(250) } catch (e: InterruptedException) { break }
        }
        val stillRunning = try { Pairing.running } catch (t: Throwable) { false }
        if (stillRunning) stages.add("لسه شغالة بعد " + (timeoutMs / 1000) + " ثانية")

        val paired = try { Access.isPaired(app) } catch (t: Throwable) { false }
        val connected = try { Access.isConnected(app) } catch (t: Throwable) { false }
        val why = try { Pairing.why } catch (t: Throwable) { "" }
        return NativeConnectSkills.Result(stages, paired, connected, why)
    }
}
