package com.builder.htmlapp.share

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import com.builder.htmlapp.engine.asr.AsrFiles
import com.builder.htmlapp.share.core.AudioDiag
import com.builder.htmlapp.share.core.DiagReport
import com.builder.htmlapp.share.core.ModelFileDiag
import java.io.File

/**
 * The screen Fa opens when the phone test fails. It answers, in one page: are the five model files
 * there and how big are they, what audio actually reached the recogniser (rate, channels, samples,
 * seconds, peak), what came out (tokens and raw text), which path produced it, and the versionCode.
 *
 * The recogniser is not modified by this screen: it records with its own AudioRecord and calls the
 * same NawahAsr.transcribe the app uses.
 */
class DiagActivity : Activity() {

    private lateinit var body: TextView
    private lateinit var status: TextView
    private var audio: AudioDiag? = null
    private var pathLabel = "لسه ماتجربش"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        root.addView(TextView(this).apply { text = "تشخيص الصوت"; textSize = 22f })
        status = TextView(this).apply { setPadding(0, pad / 2, 0, pad / 2) }
        root.addView(status)
        root.addView(button("سجّل ٤ ثواني واختبر") { recordAndRun() })
        root.addView(button("شارك التقرير كملف") { shareReport() })
        root.addView(button("احفظ الملف") { saveReport(share = false) })
        body = TextView(this).apply {
            typeface = android.graphics.Typeface.MONOSPACE
            textSize = 12f
            setTextIsSelectable(true)
        }
        root.addView(body)
        setContentView(ScrollView(this).apply { addView(root) })
        refresh()
    }

    private fun button(label: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            setOnClickListener { onClick() }
        }

    private fun versionCode(): Int = try {
        val info = packageManager.getPackageInfo(packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode.toInt() else @Suppress("DEPRECATION") info.versionCode
    } catch (t: Throwable) {
        -1
    }

    private fun modelFiles(): List<ModelFileDiag> {
        val dir = AsrModelInstall.dir(this)
        return AsrFiles.files.map { pin ->
            val f = File(dir, pin.name)
            ModelFileDiag(pin.name, pin.bytes, if (f.isFile) f.length() else 0L)
        }
    }

    private fun refresh(tokens: Int = NawahAsr.lastTokenCount, raw: String = NawahAsr.lastRawText) {
        val dir = AsrModelInstall.dir(this).absolutePath
        body.text = DiagReport.render(
            versionCode = versionCode(),
            pathLabel = pathLabel,
            dir = dir,
            files = modelFiles(),
            audio = audio,
            tokens = if (tokens <= 0) emptyList() else List(tokens) { "" },
            rawText = raw,
            note = "المحرك: ${if (NawahAsr(this, AsrModelInstall.dir(this)).isReady()) "جاهز" else "مش جاهز (ملفات ناقصة)"}"
        )
    }

    private fun recordAndRun() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 7)
            return
        }
        status.text = "بسجل ٤ ثواني…"
        Thread {
            val rate = 16000
            val seconds = 4
            val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val rec = try {
                AudioRecord(MediaRecorder.AudioSource.MIC, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, rate))
            } catch (t: Throwable) {
                null
            }
            if (rec == null) {
                runOnUiThread { status.text = "مش قادر أفتح الميكروفون" }
                return@Thread
            }
            val out = ShortArray(rate * seconds)
            var read = 0
            try {
                rec.startRecording()
                while (read < out.size) {
                    val n = rec.read(out, read, minOf(4096, out.size - read))
                    if (n <= 0) break
                    read += n
                }
            } catch (t: Throwable) {
                // fall through with whatever was read
            } finally {
                try { rec.stop() } catch (t: Throwable) {}
                try { rec.release() } catch (t: Throwable) {}
            }
            val samples = if (read == out.size) out else out.copyOf(read)
            val stats = AudioDiag.of(samples, rate, 1)
            val asr = NawahAsr(this, AsrModelInstall.dir(this))
            val started = System.currentTimeMillis()
            val transcript = try { asr.transcribe(samples, rate) } catch (t: Throwable) { null }
            val took = System.currentTimeMillis() - started
            runOnUiThread {
                audio = stats
                pathLabel = "زر الميك (تشخيص)"
                status.text = "خلص في $took ms. نتيجة: ${if (transcript == null) "مفيش" else "فيه"}."
                refresh()
            }
        }.start()
    }

    private fun reportFile(): File {
        val dir = File(cacheDir, "diag").apply { mkdirs() }
        val f = File(dir, "nova-diag-vc${versionCode()}.txt")
        f.writeText(body.text.toString())
        val ext = File(File(getExternalFilesDir(null), "diag").apply { mkdirs() }, f.name)
        try { ext.writeText(body.text.toString()) } catch (t: Throwable) {}
        return f
    }

    private fun shareReport() {
        val f = reportFile()
        try {
            val uri = FileProvider.getUriForFile(this, "$packageName.diag", f)
            val i = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Nova diag")
                putExtra(Intent.EXTRA_TEXT, body.text.toString())
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(i, "شارك التقرير"))
        } catch (t: Throwable) {
            Toast.makeText(this, "مش قادر أشارك الملف: ${t.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun saveReport(share: Boolean) {
        val f = reportFile()
        Toast.makeText(this, "اتحفظ في ${f.absolutePath}", Toast.LENGTH_LONG).show()
        if (share) shareReport()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 7 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) recordAndRun()
        else status.text = "من غير إذن الميكروفون مش هينفع أسجل"
    }
}
