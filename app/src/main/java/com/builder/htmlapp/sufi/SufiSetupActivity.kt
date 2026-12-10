package com.builder.htmlapp.sufi

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * The Sufi corpus pack on one screen: what it is, what it costs, and the picker that installs it.
 *
 * Two limits are on the screen itself, not only in the code: the books carry no printed page
 * numbers, so a citation names book, author and passage position; and some of the newer texts came
 * through OCR, so a quoted passage can hold a broken word and is shown as it is.
 */
class SufiSetupActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var installer: SufiPackInstaller

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installer = SufiPackInstaller(this)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        root.addView(TextView(this).apply { text = "فهرس كتب التصوف"; textSize = 22f })
        root.addView(TextView(this).apply {
            text = "${SufiPack.BOOKS} كتاب، ${SufiPack.PASSAGES} مقطع. الفهرس جاي مع التطبيق نفسه " +
                "وبيتفك ويتأكد لوحده أول مرة، ومش محتاج تنزيل ولا توكن. لو حصلت مشكلة تقدر تختار " +
                "${SufiPack.FILE} أو النسخة المضغوطة .gz من هنا."
            setPadding(0, pad / 2, 0, pad / 2)
        })
        status = TextView(this).apply {
            typeface = android.graphics.Typeface.MONOSPACE
            textSize = 13f
        }
        root.addView(status)
        root.addView(Button(this).apply {
            text = "لو فيه مشكلة: اختار ملف الفهرس بنفسك"
            setOnClickListener { pick() }
        })
        root.addView(Button(this).apply {
            text = "اتأكد تاني"
            setOnClickListener { render() }
        })
        root.addView(TextView(this).apply {
            text = "الاقتباس بيذكر الكتاب والمؤلف وموضع المقطع، ومفيش رقم صفحة لأن الكتب مش فيها ترقيم مطبوع. " +
                "وبعض الكتب الجديدة فيها كلمات مكسورة من التصوير الضوئي، وبتتكتب زي ما هي."
            setPadding(0, pad, 0, 0)
        })
        setContentView(ScrollView(this).apply { addView(root) })
        render()
    }

    private fun pick() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        try {
            startActivityForResult(i, 21)
        } catch (t: Throwable) {
            Toast.makeText(this, "مفيش تطبيق بيختار ملفات: ${t.message}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 21 || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        status.text = "بيتحقق…"
        Thread {
            installer.importFrom(
                uri,
                { pct -> runOnUiThread { status.text = "بيتحقق… $pct٪" } },
                { install -> runOnUiThread { status.text = describe(install); if (install.ready) Toast.makeText(this, "الفهرس جاهز", Toast.LENGTH_LONG).show() } }
            )
        }.start()
    }

    private fun render() {
        val st = installer.state()
        status.text = if (st.state == SufiPackState.ABSENT && SufiPackInstaller.lastError(this).isEmpty())
            "الفهرس بيتجهز لوحده دلوقتي…" else describe(st)
    }

    private fun describe(i: SufiPackInstall): String = buildString {
        appendLine("الحالة: ${i.state}")
        appendLine("المسار: ${SufiPackInstaller.target(this@SufiSetupActivity).absolutePath}")
        appendLine("المتوقع: ${SufiPack.BYTES} بايت")
        appendLine("الموجود: ${i.finalBytes} بايت")
        if (i.partialBytes > 0) appendLine("نازل جزء: ${i.partialBytes} بايت (${i.percent}٪)")
        if (i.reason.isNotBlank()) appendLine("السبب: ${i.reason}")
    }
}
