package com.builder.htmlapp.nativeui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import com.builder.htmlapp.localbrain.AndroidProbes
import com.builder.htmlapp.localbrain.BrainPins
import com.builder.htmlapp.localbrain.SqliteMemoryStore
import java.util.Calendar
import java.util.concurrent.Executors

/**
 * تنفيذ أدوات القراءة قبل أي رد.
 *
 * كل جواب هنا مبني على قراءة حقيقية من الجهاز أو من الذاكرة المحفوظة، ومفيش موديل بيدّعي حاجة:
 * الوقت من ساعة الموبايل، البطارية من البطارية، والمساحة والرام من نفس اللي شاشة الحالة بتقراه.
 * البحث في الكلام بيرجع اللي اتقال فعلًا، ولو مفيش يقول مفيش.
 */
object NativeToolRunner {

    data class Answer(val text: String, val ok: Boolean)

    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "nova-native-tool").apply { isDaemon = true }
    }

    fun run(act: Activity, tool: NativeTool, said: String, done: (Answer) -> Unit) {
        worker.execute { done(execute(act, tool, said)) }
    }

    /** نفس التنفيذ بس على الخيط اللي بيناديه: الحلقة بتاعت الأدوات بتشتغل في خيطها هي. */
    fun runBlocking(act: Activity, tool: NativeTool, said: String): Answer = execute(act, tool, said)

    private fun execute(act: Activity, tool: NativeTool, said: String): Answer {
        val app = act.applicationContext
        return try {
            when (tool) {
                NativeTool.TIME -> Answer(timeSentence(), true)
                NativeTool.BATTERY -> battery(app)
                NativeTool.STORAGE -> Answer(
                    "المساحة الفاضية على الموبايل: " + BrainPins.sizeLabel(AndroidProbes.freeBytes(app.filesDir)) + ".",
                    true
                )
                NativeTool.RAM -> Answer(
                    "الرام الفاضية: " + BrainPins.sizeLabel(AndroidProbes.availRamBytes(app)) +
                        " من " + BrainPins.sizeLabel(AndroidProbes.totalRamBytes(app)) + ".",
                    true
                )
                NativeTool.STATUS -> status(app)
                NativeTool.MEMORY -> memory(app, said)
            }
        } catch (t: Throwable) {
            Answer("مقدرتش أقرا دي: " + (t.message ?: t.javaClass.simpleName), false)
        }
    }

    private fun timeSentence(): String {
        val now = Calendar.getInstance()
        val days = arrayOf("الأحد", "الاثنين", "الثلاثاء", "الأربعاء", "الخميس", "الجمعة", "السبت")
        val months = arrayOf(
            "يناير", "فبراير", "مارس", "أبريل", "مايو", "يونيو",
            "يوليو", "أغسطس", "سبتمبر", "أكتوبر", "نوفمبر", "ديسمبر"
        )
        val h24 = now.get(Calendar.HOUR_OF_DAY)
        val minute = now.get(Calendar.MINUTE)
        val h12 = if (h24 % 12 == 0) 12 else h24 % 12
        val part = when {
            h24 < 5 -> "بالليل"
            h24 < 12 -> "الصبح"
            h24 < 17 -> "بعد الظهر"
            h24 < 20 -> "بالليل"
            else -> "بالليل"
        }
        val mm = if (minute < 10) "0$minute" else "" + minute
        return "دلوقتي " + days[now.get(Calendar.DAY_OF_WEEK) - 1] + " " +
            now.get(Calendar.DAY_OF_MONTH) + " " + months[now.get(Calendar.MONTH)] + " " +
            now.get(Calendar.YEAR) + "، الساعة " + h12 + ":" + mm + " " + part + "."
    }

    private fun battery(ctx: Context): Answer {
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val i: Intent? = try { ctx.registerReceiver(null, filter) } catch (_: Throwable) { null }
        val level = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        if (level < 0 || scale <= 0) return Answer("البطارية مش معروفة دلوقتي.", false)
        val pct = Math.round(level * 100f / scale)
        val status = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        return Answer("البطارية " + pct + "٪" + (if (charging) " وبتشحن." else "."), true)
    }

    private fun status(ctx: Context): Answer {
        val s = try {
            NativeStatus.snapshot(ctx)
        } catch (t: Throwable) {
            return Answer("مقدرتش أقرا الحالة: " + (t.message ?: t.javaClass.simpleName), false)
        }
        val sb = StringBuilder()
        sb.append("المحرك: ").append(s.engine).append(".\n")
        sb.append("الموديل: ").append(s.modelTier)
        sb.append(if (s.modelReady) " وجاهز." else " ومش جاهز.").append("\n")
        sb.append("السمع: ").append(s.asr).append(".\n")
        sb.append("المايك: ").append(s.mic).append(".")
        return Answer(sb.toString(), true)
    }

    private fun memory(ctx: Context, said: String): Answer {
        val store = try { SqliteMemoryStore(ctx) } catch (_: Throwable) { null }
        if (store == null) return Answer("الذاكرة مش متاحة في النسخة دي.", false)
        return try {
            val hits = store.search(said, 5)
            if (hits.isEmpty()) {
                Answer("دورت في اللي محفوظ على الموبايل ومفيش حاجة عن ده.", true)
            } else {
                val sb = StringBuilder("اللي محفوظ عندي عن ده:\n")
                for (h in hits) {
                    val who = if (h.role == NativeChatSession.USER) "إنت" else "أنا"
                    sb.append("• ").append(who).append(": ").append(oneLine(h.content)).append("\n")
                }
                Answer(sb.toString().trimEnd(), true)
            }
        } catch (t: Throwable) {
            Answer("البحث في الذاكرة وقع: " + (t.message ?: t.javaClass.simpleName), false)
        } finally {
            try { store.close() } catch (_: Throwable) {}
        }
    }

    private fun oneLine(text: String): String {
        val t = text.replace('\n', ' ').trim()
        return if (t.length > 120) t.substring(0, 120) + "…" else t
    }
}
