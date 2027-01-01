package com.builder.htmlapp.nativeui

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * [NativeVoiceNoteSkills.Notes] فوق TextToSpeech.synthesizeToFile + التنزيلات.
 *
 * الخطوات: نطق لملف مؤقت في cacheDir ← استنى `onDone` ← اقرا الملف ← اكتبه في التنزيلات/Nova
 * ← اقراه تاني من المكان اللي اتكتب فيه. أي خطوة تفشل = فشل بسببها، مش «جاهز».
 */
class AndroidVoiceNote(private val ctx: Context) : NativeVoiceNoteSkills.Notes {

    private var tts: TextToSpeech? = null
    private var ready = false
    private var engineMissing = false

    private fun engine(): TextToSpeech? {
        if (engineMissing) return null
        tts?.let { if (ready) return it }
        val latch = CountDownLatch(1)
        val t = TextToSpeech(ctx.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (!ready) engineMissing = true
            latch.countDown()
        }
        tts = t
        try { latch.await(3, TimeUnit.SECONDS) } catch (e: InterruptedException) { }
        if (!ready) { engineMissing = true; return null }
        try {
            val ar = Locale("ar")
            if (t.isLanguageAvailable(ar) >= TextToSpeech.LANG_AVAILABLE) t.language = ar
        } catch (e: Throwable) { }
        return t
    }

    override fun make(text: String): NativeVoiceNoteSkills.Made {
        val t = engine() ?: return NativeVoiceNoteSkills.Made.NoVoice
        val dir = File(ctx.cacheDir, "voice-notes")
        try { dir.mkdirs() } catch (e: Throwable) { }
        val tmp = File(dir, "note-" + System.currentTimeMillis() + ".wav")
        val done = CountDownLatch(1)
        val ok = AtomicBoolean(false)
        val id = "vn-" + System.currentTimeMillis()

        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) { }
            override fun onDone(utteranceId: String?) {
                ok.set(true)
                done.countDown()
            }
            @Deprecated("النسخة القديمة")
            override fun onError(utteranceId: String?) { done.countDown() }
            override fun onError(utteranceId: String?, errorCode: Int) { done.countDown() }
        })

        val queued = try {
            t.synthesizeToFile(text, Bundle(), tmp, id) == TextToSpeech.SUCCESS
        } catch (e: Throwable) {
            false
        }
        if (!queued) return NativeVoiceNoteSkills.Made.Failed("محرك النطق رفض تحويل النص لملف، فما عملتش حاجة.")

        try { done.await(20, TimeUnit.SECONDS) } catch (e: InterruptedException) { }
        if (!ok.get()) return NativeVoiceNoteSkills.Made.Failed("النطق للملف ماخلصش في ٢٠ ثانية، فما اعتبرتش الملف جاهز.")
        val bytes = try { tmp.readBytes() } catch (e: Throwable) { null }
        if (bytes == null || bytes.isEmpty()) {
            return NativeVoiceNoteSkills.Made.Failed("الملف الصوتي طلع فاضي، فما اعتبرتوش جاهز.")
        }

        val name = NovaExport.fileName(System.currentTimeMillis()).replace("nova-export-", "nova-voice-")
            .replace(".json", ".wav")
        val downloads = AndroidDownloads(ctx)
        val written = downloads.write(name, "audio/wav", bytes)
            ?: return NativeVoiceNoteSkills.Made.Failed("مقدرتش أكتب الملف في التنزيلات، فما اعتبرتوش حصل.")
        val back = downloads.readBack(written.name)
        try { tmp.delete() } catch (e: Throwable) { }
        if (back == null || back.size != bytes.size) {
            return NativeVoiceNoteSkills.Made.Failed("الملف اتكتب بس القراءة الراجعة مش مطابقة، فما اعتبرتوش جاهز.")
        }
        return NativeVoiceNoteSkills.Made.Saved(written.name, "التنزيلات/Nova", back.size, false)
    }
}
