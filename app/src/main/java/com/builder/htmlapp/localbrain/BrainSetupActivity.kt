package com.builder.htmlapp.localbrain

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * The local brain's model, on one screen: its state, where it has to live, and the two ways to get
 * it there. Import is first because the model lives behind a licence gate and the file may already
 * be on the phone; the token download is second and optional.
 */
class BrainSetupActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var token: EditText
    private lateinit var installer: BrainModelInstall

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installer = BrainModelInstall(this)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        root.addView(TextView(this).apply { text = "دماغ نوفا"; textSize = 22f })
        root.addView(TextView(this).apply {
            text = "موديل ${BrainModelPin.FILE}\n${BrainNetPolicy.sizeLine(BrainModelPin.BYTES)}\nولازم يكون في المجلد اللي تحت. التنزيل ممنوع على بيانات الموبايل."
            setPadding(0, pad / 2, 0, pad / 2)
        })
        status = TextView(this).apply {
            typeface = android.graphics.Typeface.MONOSPACE
            textSize = 13f
        }
        root.addView(status)
        root.addView(button("اختار ملف الموديل من التليفون") { pick() })
        token = EditText(this).apply { hint = "Hugging Face token (اختياري، الموديل مش محمي)" }
        root.addView(token)
        root.addView(button("نزّل الموديل (واي فاي بس)") { startDownload() })
        root.addView(button("استنى الواي فاي وابدأ لوحده") { waitForWifi() })
        root.addView(button("اتأكد تاني") { render() })
        setContentView(ScrollView(this).apply { addView(root) })
        render()
    }

    private fun button(label: String, onClick: () -> Unit): Button = Button(this).apply {
        text = label
        setOnClickListener { onClick() }
    }

    private fun pick() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        try {
            startActivityForResult(i, 11)
        } catch (t: Throwable) {
            toast("مفيش تطبيق بيختار ملفات: ${t.message}")
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 11 || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        run(progress = true) { onProgress, onDone -> installer.importFrom(uri, onProgress, onDone) }
    }

    private fun run(progress: Boolean, start: (onProgress: (Int) -> Unit, onDone: (BrainInstall) -> Unit) -> Unit) {
        status.text = "شغال…"
        Thread {
            start(
                { pct -> runOnUiThread { if (progress) status.text = "شغال… $pct٪" } },
                { install -> runOnUiThread { status.text = describe(install); if (install.ready) toast("الموديل جاهز") } }
            )
        }.start()
    }

    /** Refuses on mobile data before anything moves, and says the size. */
    private fun startDownload() {
        val net = installer.connection()
        if (!net.allowed) {
            status.text = BrainNetPolicy.refusal(BrainModelPin.BYTES)
            toast("محتاج واي فاي: الملف ${BrainNetPolicy.megabytes(BrainModelPin.BYTES)} ميجا")
            return
        }
        run(progress = true) { onProgress, onDone -> installer.download(token.text.toString(), onProgress, onDone) }
    }

    /** Polls the connection for up to ten minutes, then starts the download by itself. */
    private fun waitForWifi() {
        val handler = android.os.Handler(mainLooper)
        val deadline = System.currentTimeMillis() + 10 * 60 * 1000L
        val started = System.currentTimeMillis()
        val tick = object : Runnable {
            override fun run() {
                if (installer.connection().allowed) { startDownload(); return }
                val left = (deadline - System.currentTimeMillis()) / 1000L
                if (left <= 0) { status.text = "خلص الوقت: لسه مفيش واي فاي"; return }
                status.text = BrainNetPolicy.waiting((System.currentTimeMillis() - started) / 1000L)
                handler.postDelayed(this, 5000)
            }
        }
        handler.post(tick)
    }

    private fun render() {
        status.text = describe(installer.state())
    }

    private fun describe(i: BrainInstall): String {
        val path = BrainModelInstall.target(this).absolutePath
        return buildString {
            appendLine("الحالة: ${i.label}")
            appendLine("المسار: $path")
            appendLine("المتوقع: ${i.expectedBytes} بايت")
            appendLine("الموجود: ${i.finalBytes} بايت")
            if (i.partialBytes > 0) appendLine("نازل جزء: ${i.partialBytes} بايت (${i.percent}٪)")
            if (i.canResume) appendLine("ينفع نكمل من مكانه")
            if (i.reason.isNotBlank()) appendLine("السبب: ${i.reason}")
        }
    }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_LONG).show()
}
