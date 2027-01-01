package com.builder.htmlapp.nativeui

import android.app.Activity
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.builder.htmlapp.engine.Persona
import com.builder.htmlapp.localbrain.EngineChoice
import com.builder.htmlapp.localbrain.EngineKind
import com.builder.htmlapp.localbrain.SqliteMemoryStore
import com.builder.htmlapp.localbrain.StoredMessage

/**
 * المرحلة ١ من «نوفا كلها كوتلن»: شاشة الشات الأصلية.
 *
 * اللي بتعمله: بتقرا وبتكتب في نفس الذاكرة اللي على الموبايل، وبترد من نفس الموديل اللي على
 * الموبايل عن طريق NativeBrain، والشخصية من نفس `assets/persona.json` (Persona.block) — مش
 * برومبت جديد مكتوب هنا.
 *
 * اللي مابتعملهوش بقصد: مفيش أدوات، مفيش صوت، مفيش مزوّد سحابي، ومفيش لمس للصفحة. دي مرحلة
 * واحدة صغيرة بتتبني وتتجرّب لوحدها، والباقي بييجي فوقها بالترتيب.
 */
class NativeChatActivity : Activity(), NativeVoice.Listener {

    private companion object {
        const val CONV = "native-chat"
        const val PAINT_MS = 120L
        const val MIC_PERMISSION = 71
        /* ألوان الشكل: مش const لأن toInt() مش ثابت وقت الترجمة. */
        val BG = 0xFF0B1020.toInt()
        val CARD = 0xFF1E1F20.toInt()
        val MINE = 0xFF2A2B2D.toInt()
        val TXT = 0xFFE3E3E3.toInt()
        val MUTED = 0xFF9AA0A6.toInt()
        val BAD = 0xFFFFB4AB.toInt()
    }

    private lateinit var session: NativeChatSession
    private var store: SqliteMemoryStore? = null
    private lateinit var list: LinearLayout
    private lateinit var scroller: ScrollView
    private lateinit var input: EditText
    private lateinit var sendBtn: Button
    private lateinit var statusLine: TextView
    private lateinit var voice: NativeVoice
    private lateinit var micBtn: Button
    private var bubble: TextView? = null
    private val pending = StringBuilder()
    private var lastPaint = 0L

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        try { Persona.attach(applicationContext) } catch (_: Throwable) {}
        session = NativeChatSession(safePersona())
        voice = NativeVoice(this)
        store = try { SqliteMemoryStore(this) } catch (_: Throwable) { null }
        setContentView(buildScreen())
        restoreHistory()
        refreshStatus()
    }

    override fun onResume() {
        super.onResume()
        voice.attach(this)
    }

    override fun onPause() {
        voice.attach(null)
        if (voice.isRecording()) voice.cancel()
        super.onPause()
    }

    override fun onDestroy() {
        NativeBrain.stop()
        voice.shutdown()
        try { store?.close() } catch (_: Throwable) {}
        store = null
        super.onDestroy()
    }

    private fun safePersona(): String = try { Persona.block() } catch (_: Throwable) { "" }

    /* ---------- الشكل ---------- */

    private fun buildScreen(): View {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(BG)
        root.layoutDirection = View.LAYOUT_DIRECTION_RTL

        val header = LinearLayout(this)
        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.setPadding(dp(12), dp(10), dp(12), dp(10))

        val title = TextView(this)
        title.text = "نوفا"
        title.setTextColor(TXT)
        title.textSize = 20f
        title.setTypeface(title.typeface, Typeface.BOLD)
        header.addView(title)

        statusLine = TextView(this)
        statusLine.setTextColor(MUTED)
        statusLine.textSize = 12f
        statusLine.gravity = Gravity.CENTER
        header.addView(statusLine, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val old = Button(this)
        old.text = "الواجهة القديمة"
        old.textSize = 12f
        old.setOnClickListener {
            /* للصفحة القديمة صراحةً: المفتاح مايتغيّرش، والصفحة بتفتح بغض النظر عنه. */
            try {
                val cls = Class.forName("com.builder.htmlapp.MainActivity")
                startActivity(android.content.Intent(this, cls).putExtra("force_web", true))
            } catch (_: Throwable) {}
            finish()
        }
        header.addView(old)
        root.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        scroller = ScrollView(this)
        list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        list.setPadding(dp(10), dp(4), dp(10), dp(10))
        scroller.addView(list, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(scroller, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(dp(8), dp(8), dp(8), dp(8))

        input = EditText(this)
        input.hint = "اكتب لنوفا…"
        input.setTextColor(TXT)
        input.setHintTextColor(MUTED)
        input.setBackgroundColor(CARD)
        input.maxLines = 4
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        input.setPadding(dp(10), dp(8), dp(10), dp(8))
        bar.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        micBtn = Button(this)
        micBtn.text = "🎤"
        micBtn.textSize = 18f
        micBtn.setOnClickListener { onMic() }
        bar.addView(micBtn)

        sendBtn = Button(this)
        sendBtn.text = "ابعت"
        sendBtn.setOnClickListener { onSendOrStop() }
        bar.addView(sendBtn)
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return root
    }

    private fun dp(v: Int): Int = Math.round(v * resources.displayMetrics.density)

    private fun refreshStatus() {
        val kind = try { EngineChoice.get(applicationContext) } catch (_: Throwable) { EngineKind.GGUF }
        statusLine.text = if (kind == EngineKind.LITERTLM) "LiteRT-LM" else "llama.cpp"
    }

    /* ---------- التاريخ ---------- */

    private fun restoreHistory() {
        val rows: List<StoredMessage> = try {
            store?.last(CONV, 20) ?: emptyList()
        } catch (_: Throwable) {
            emptyList()
        }
        if (rows.isEmpty()) {
            addBubble(
                "دي شاشة الشات الأصلية. اكتب وابعت، والرد بييجي من الموديل اللي على الموبايل. " +
                    "لو مفيش موديل منزّل، الشاشة هتقول كده بدل ما تسكت.",
                mine = false,
                failed = false
            )
            return
        }
        val seeded = ArrayList<ChatLine>()
        for (r in rows) {
            val role = if (r.role == NativeChatSession.USER) NativeChatSession.USER else NativeChatSession.NOVA
            seeded.add(ChatLine(role, r.content, r.ts))
        }
        session.seed(seeded)
        for (l in seeded) addBubble(l.text, mine = l.role == NativeChatSession.USER)
        scrollBottom()
    }

    /* ---------- الصوت ---------- */

    private fun onMic() {
        if (voice.isRecording()) {
            voice.stop()
            return
        }
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), MIC_PERMISSION)
            return
        }
        voice.start()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != MIC_PERMISSION) return
        val granted = grantResults.isNotEmpty() &&
            grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (granted) voice.start() else toast("من غير إذن المايك مفيش كلام.")
    }

    override fun onTranscript(text: String) {
        runOnUiThread {
            if (isFinishing) return@runOnUiThread
            input.setText(text)
            if (!session.busy) onSendOrStop()
        }
    }

    override fun onProblem(note: String, canOfferGoogle: Boolean) {
        runOnUiThread {
            if (isFinishing) return@runOnUiThread
            val tail = if (canOfferGoogle) " تقدر تكتب بدل الكلام." else ""
            addBubble(note + tail, mine = false, failed = true)
        }
    }

    override fun onListening(on: Boolean) {
        runOnUiThread { micBtn.text = if (on) "⏹" else "🎤" }
    }

    /* ---------- الإرسال ---------- */

    private fun onSendOrStop() {
        if (session.busy) {
            NativeBrain.stop()
            return
        }
        val raw = input.text.toString()
        val line = session.addUser(raw)
        if (line == null) {
            if (raw.trim().isNotEmpty()) toast("الرسالة طويلة أوي")
            return
        }
        input.setText("")
        addBubble(line.text, mine = true)
        save(line)
        if (!session.beginTurn()) return
        startReply()
    }

    private fun startReply() {
        synchronized(pending) { pending.setLength(0) }
        lastPaint = 0L
        val tv = addBubble("…", mine = false)
        bubble = tv
        setBusy(true)
        NativeBrain.ask(
            this,
            session.system(),
            session.prompt(),
            onChunk = { piece ->
                synchronized(pending) { pending.append(piece) }
                val now = System.currentTimeMillis()
                if (now - lastPaint >= PAINT_MS) {
                    lastPaint = now
                    val shown = synchronized(pending) { pending.toString() }
                    runOnUiThread { if (bubble === tv) tv.text = shown }
                }
            },
            done = { answer -> runOnUiThread { finishReply(answer, tv) } }
        )
    }

    private fun finishReply(answer: NativeBrain.Answer, tv: TextView) {
        session.endTurn()
        setBusy(false)
        bubble = null
        when (answer) {
            is NativeBrain.Answer.Ok -> {
                if (answer.text.isBlank()) {
                    tv.text = "الرد رجع فاضي."
                    tv.setTextColor(BAD)
                } else {
                    tv.text = answer.text
                    save(session.addNova(answer.text))
                    voice.speak(answer.text)
                }
            }
            is NativeBrain.Answer.Failed -> {
                val said = explain(answer.kind, answer.reason)
                tv.text = said
                tv.setTextColor(BAD)
                session.addNova(said, failed = true)
            }
        }
        scrollBottom()
    }

    private fun explain(kind: String, reason: String): String = when (kind) {
        "MODEL_FILE" -> "مفيش موديل منزّل. نزّل موديل من الإعدادات في الواجهة القديمة وارجع هنا."
        "OUT_OF_MEMORY" -> "الذاكرة مش كفاية للموديل ده. جرّب موديل أصغر من الإعدادات."
        "STORAGE" -> "المساحة مش كفاية."
        "BUSY" -> "فيه رد شغال بالفعل. استنى ثانية."
        "ENGINE" -> if (reason.isBlank()) "المحرك مش جاهز." else reason
        else -> if (reason.isBlank()) "مش قادر أرد دلوقتي." else reason
    }

    private fun setBusy(on: Boolean) {
        sendBtn.text = if (on) "وقّف" else "ابعت"
        input.isEnabled = !on
    }

    /* ---------- الرسم والحفظ ---------- */

    private fun addBubble(text: String, mine: Boolean, failed: Boolean = false): TextView {
        val tv = TextView(this)
        tv.text = text
        tv.setTextColor(if (failed) BAD else TXT)
        tv.textSize = 15f
        tv.setTextIsSelectable(true)
        tv.setPadding(dp(12), dp(10), dp(12), dp(10))
        tv.setBackgroundColor(if (mine) MINE else CARD)
        tv.maxWidth = (resources.displayMetrics.widthPixels - dp(48)).coerceAtLeast(dp(120))
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.topMargin = dp(6)
        list.addView(tv, lp)
        scrollBottom()
        return tv
    }

    private fun save(line: ChatLine) {
        val s = store ?: return
        try {
            val hash = Integer.toHexString((line.role + line.text + line.ts).hashCode())
            s.insert(CONV, null, hash, line.role, line.text, line.ts)
        } catch (_: Throwable) {}
    }

    private fun scrollBottom() {
        scroller.post { scroller.fullScroll(View.FOCUS_DOWN) }
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
