package com.builder.htmlapp.share

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.builder.htmlapp.NovaTelegram
import com.builder.htmlapp.engine.asr.NovaAsr
import com.builder.htmlapp.share.core.ChatIdFinder

/**
 * Bot token, chat id and the permission switches. Used by the standalone build and by the
 * side-by-side Nova package, which starts with no saved token of its own.
 */
class ShareSetupActivity : Activity() {

    private lateinit var token: EditText
    private lateinit var chat: EditText
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        root.addView(TextView(this).apply {
            text = "زرار المشاركة"
            textSize = 22f
        })
        root.addView(TextView(this).apply {
            text = "توكن البوت ومعرّف الشات (نفس اللي في نوفا)"
            setPadding(0, pad / 2, 0, pad / 4)
        })
        val prefs = getSharedPreferences("nova_tg", MODE_PRIVATE)
        token = EditText(this).apply {
            hint = "bot token"
            setText(prefs.getString("token", ""))
            setSingleLine()
        }
        chat = EditText(this).apply {
            hint = "chat id"
            setText(prefs.getString("chat", ""))
            setSingleLine()
        }
        root.addView(token)
        root.addView(chat)

        root.addView(button("دماغ نوفا (موديل الذكاء)") {
            startActivity(Intent(this@ShareSetupActivity, com.builder.htmlapp.localbrain.BrainSetupActivity::class.java))
        })
        root.addView(button("فهرس كتب التصوف") {
            startActivity(Intent(this@ShareSetupActivity, com.builder.htmlapp.sufi.SufiSetupActivity::class.java))
        })
        root.addView(button("تشخيص الصوت") {
            startActivity(Intent(this@ShareSetupActivity, DiagActivity::class.java))
        })
        root.addView(button("اعرف الشات آي دي") {
            val t = token.text.toString().trim()
            if (t.isEmpty()) {
                toast("حط توكن البوت الأول")
                return@button
            }
            toast("بجيب الشات…")
            Thread {
                val result = ChatIdFetch.fetch(t)
                runOnUiThread { showChatResult(result) }
            }.start()
        })
        root.addView(button("حفظ") {
            val t = token.text.toString().trim()
            val c = chat.text.toString().trim()
            if (t.isEmpty()) {
                toast("التوكن فاضي. حط توكن البوت الأول.")
                return@button
            }
            if (c.isEmpty()) {
                toast("الشات آي دي فاضي، ومش هينفع أحفظ نص إعداد. دوس \"اعرف الشات آي دي\" الأول.")
                return@button
            }
            NovaTelegram.get(this).start(t, c)
            toast("اتحفظ ✓")
            refresh()
        })
        root.addView(button("صلاحية قراءة الشاشة") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        root.addView(button("صلاحية الظهور فوق التطبيقات") {
            startActivity(ShareLaunch.overlaySettings(this))
        })
        root.addView(button("صلاحية الميكروفون") {
            ShareLaunch.requestMic(this, 21)
        })
        root.addView(button("شغّل الزرار") {
            if (!ShareLaunch.canDrawOverlays(this)) {
                toast("لازم صلاحية الظهور فوق التطبيقات الأول")
                startActivity(ShareLaunch.overlaySettings(this))
                return@button
            }
            ShareLaunch.start(this)
            toast("الزرار شغال ✓")
            refresh()
        })
        root.addView(button("اقفل الزرار") {
            ShareLaunch.stop(this)
            refresh()
        })
        status = TextView(this).apply {
            setPadding(0, pad, 0, 0)
            textSize = 14f
            gravity = Gravity.START
        }
        root.addView(status)
        setContentView(ScrollView(this).apply { addView(root, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) })
        refresh()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        refresh()
    }

    private fun button(label: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            setOnClickListener { onClick() }
        }

    /** Fills the field and says which chat was found, or says plainly why nothing was found. */
    private fun showChatResult(result: ChatIdFinder.Result) {
        when (result) {
            is ChatIdFinder.Result.Found -> {
                chat.setText(result.chatId)
                val kind = when (result.kind) {
                    "group", "supergroup" -> "جروب"
                    "channel" -> "قناة"
                    else -> "شات"
                }
                toast("لقيت ال" + kind + ": " + result.name + " (" + result.chatId + ")")
            }
            ChatIdFinder.Result.NoUpdates ->
                toast("مفيش رسايل للبوت. ابعت رسالة للبوت الأول (/start) وجرب تاني.")
            is ChatIdFinder.Result.BadToken ->
                toast("التوكن مش مقبول: " + result.description)
            is ChatIdFinder.Result.Unreadable ->
                toast("معرفتش أقرأ رد تليجرام: " + result.reason)
        }
        refresh()
    }

    private fun toast(message: String) {
        android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun refresh() {
        NovaAsr.init(AsrModelInstall(this), NawahAsr(this, NawahAsr.defaultDir(this)))
        val tg = NovaTelegram.get(this)
        val asr = NovaAsr.state()
        val pending = OutboxStore(this).load().size
        status.text = buildString {
            appendLine("تليجرام: " + if (tg.hasChat()) "متظبط ✓" else "ناقص التوكن أو الشات")
            appendLine("قراءة الشاشة: " + if (com.builder.htmlapp.NovaAccessibilityService.instance != null) "شغالة ✓" else "مقفولة")
            appendLine("فوق التطبيقات: " + if (ShareLaunch.canDrawOverlays(this@ShareSetupActivity)) "مسموح ✓" else "مش مسموح")
            appendLine("ميكروفون: " + if (ShareLaunch.hasMic(this@ShareSetupActivity)) "مسموح ✓" else "مش مسموح")
            appendLine("موديل التفريغ: " + if (asr.ready) "جاهز ✓" else asr.percent.toString() + "٪ / " + asr.state.name)
            append("في الانتظار في الطابور: " + pending)
        }
    }
}
