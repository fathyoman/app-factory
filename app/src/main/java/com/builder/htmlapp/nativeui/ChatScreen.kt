package com.builder.htmlapp.nativeui

import android.app.Activity
import android.graphics.Typeface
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
import com.builder.htmlapp.engine.SelfImage
import com.builder.htmlapp.localbrain.EngineChoice
import com.builder.htmlapp.localbrain.EngineKind
import com.builder.htmlapp.localbrain.SqliteMemoryStore
import com.builder.htmlapp.localbrain.StoredMessage

/**
 * شاشة الشات الأصلية.
 *
 * بتقرا وبتكتب في نفس ذاكرة الموبايل، وبترد من نفس الموديل اللي على الموبايل عن طريق
 * [NativeBrain]، والشخصية من نفس `assets/persona.json` — مفيش برومبت جديد هنا.
 *
 * الصوت من [NativeVoice]: ميك بموديل السمع اللي على الموبايل، ونطق بمحرك أندرويد.
 */
class ChatScreen(
    private val act: Activity,
    private val host: NativeShellActivity.Host
) : NativeShellActivity.Screen, NativeVoice.Listener {

    override val title: String get() = "نوفا"
    override val view: View

    private lateinit var session: NativeChatSession
    private lateinit var voice: NativeVoice
    private var store: SqliteMemoryStore? = null
    private lateinit var list: LinearLayout
    private lateinit var scroller: ScrollView
    private lateinit var input: EditText
    private lateinit var sendBtn: Button
    private lateinit var micBtn: Button
    private lateinit var statusLine: TextView
    private lateinit var cardBar: LinearLayout
    /* الوحش فوق شريط الكتابة: ٨٤×٩٤dp، خلفية شفافة، ومابياخدش بلوك من الشات. */
    private var avatar: MonsterAvatarView? = null
    private var avatarCtl: AvatarController? = null
    private var saveWarned = false

    /** فيه طلب بيتنفّذ دلوقت على خيط خلفية — دوسة تانية مابتضاعفش التنفيذ. */
    private var working = false
    private var bubble: TextView? = null
    private val pending = StringBuilder()
    private var lastPaint = 0L

    init {
        voice = NativeVoice(act)
        session = NativeChatSession(safePersona())
        store = try { SqliteMemoryStore(act) } catch (_: Throwable) { null }
        view = build()
        restoreHistory()
        refreshStatus()
        /* تقرير المهمة على الشاشة بيوصل هنا: الحلقة بتشتغل في الخلفية، والتقرير بيتحط في الشات. */
        ScreenTaskRunner.attach(act)
        ScreenTaskRunner.onReport = { text ->
            act.runOnUiThread {
                try {
                    addBubble(text, mine = false)
                    save(session.addNova(text))
                } catch (t: Throwable) { }
            }
        }
    }

    /* ---------- دورة الحياة ---------- */

    override fun resume() {
        try { refreshCard() } catch (_: Throwable) {}
        /* اسم المحرك في الهيدر بيتقرا مع كل رجوع: كان بيتكتب مرة واحدة وقت البناء، فلو المحرك
           اتغيّر من الإعدادات الشات كان لسه بيقول المحرك القديم. */
        try { refreshStatus() } catch (_: Throwable) {}
        /* المفتاح بيتقرا مع كل رجوع، فتغييره من الإعدادات بيبان هنا على طول. */
        try { avatarCtl?.foreground() } catch (_: Throwable) {}
        voice.attach(this)
    }

    override fun pause() {
        voice.attach(null)
        if (voice.isRecording()) voice.cancel()
        voice.stopSpeaking()
        /* في الخلفية: الأنيميشن بيقف والوحش بيتشال. */
        try { avatarCtl?.background() } catch (_: Throwable) {}
    }

    override fun destroy() {
        ScreenTaskRunner.onReport = null
        NativeBrain.stop(act)
        try { avatarCtl?.release() } catch (_: Throwable) {}
        avatar = null
        avatarCtl = null
        voice.shutdown()
        try { store?.close() } catch (_: Throwable) {}
        store = null
    }

    override fun onPermissionResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray): Boolean {
        if (requestCode != MIC_PERMISSION) return false
        val granted = grantResults.isNotEmpty() &&
            grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (granted) voice.start() else toast("من غير إذن المايك مفيش كلام.")
        return true
    }

    /**
     * الشخصية + صورة نوفا عن نفسها، من نفس المصدرين اللي الصفحة بتقرا منهم. البرومبت الفقير
     * بيخلّي الشات الأصلي أضعف من الصفحة، وده مش مقبول كمرحلة.
     */
    private fun safePersona(): String {
        val persona = try { Persona.block() } catch (_: Throwable) { "" }
        val self = try { SelfImage.text(act) } catch (_: Throwable) { "" }
        return NativePrompt.compose(persona, self)
    }

    /** اللي جه من برّه: نص مشارك بيتحط في الخانة، وquicktalk بيفتح المايك. */
    fun applyIncoming(sharedText: String?, talk: Boolean) {
        if (!sharedText.isNullOrBlank()) {
            input.setText(sharedText)
            input.setSelection(input.text.length)
        }
        if (talk) onMic()
    }

    /**
     * محادثة جديدة: الذاكرة المحفوظة بتتمسح، والشاشة بترجع فاضية.
     *
     * بترجّع true بس لما المسح حصل فعلًا. قبل كده كانت بترجّع ولا حاجة وبتقول «اتمسحت» حتى لو
     * الذاكرة مش متاحة أو المسح وقع — وإعدادات الشات كانت بتقول «المحادثة القديمة اتمسحت» وهي
     * لسه في المخزن، فالكلام المحفوظ كان بيرجع مع أول فتح للتطبيق.
     */
    fun reset(): Boolean {
        if (!session.canReset()) {
            addBubble("استنى الرد اللي شغال يخلص، وبعدها امسح.", mine = false, failed = true)
            return false
        }
        val store1 = store
        var cleared = false
        if (store1 != null) {
            cleared = try { store1.clear(CONV); true } catch (_: Throwable) { false }
        }
        session.seed(emptyList())
        list.removeAllViews()
        if (cleared) {
            addBubble("محادثة جديدة. الكلام المحفوظ اتمسح.", mine = false)
        } else {
            addBubble(
                "محادثة جديدة. الشاشة اتمسحت، بس الذاكرة المحفوظة مش متاحة فمافيش حاجة اتأكد إنها اتمسحت.",
                mine = false,
                failed = true
            )
        }
        return cleared
    }

    /* ---------- الشكل ---------- */

    private fun build(): View {
        val root = LinearLayout(act)
        root.orientation = LinearLayout.VERTICAL
        root.layoutDirection = View.LAYOUT_DIRECTION_RTL

        statusLine = TextView(act)
        statusLine.setTextColor(MUTED)
        statusLine.textSize = 11f
        statusLine.setPadding(dp(12), dp(4), dp(12), 0)
        root.addView(statusLine, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        scroller = ScrollView(act)
        list = LinearLayout(act)
        list.orientation = LinearLayout.VERTICAL
        list.setPadding(dp(10), dp(4), dp(10), dp(10))
        scroller.addView(list, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(scroller, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        /* كارت التأكيد: بيتحط بين الشات وصندوق الكتابة، وبيظهر بس لما فيه طلب مستني قرار فا. */
        cardBar = LinearLayout(act)
        cardBar.orientation = LinearLayout.VERTICAL
        cardBar.visibility = View.GONE
        cardBar.setPadding(dp(10), dp(6), dp(10), dp(6))
        root.addView(cardBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val bar = LinearLayout(act)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(dp(8), dp(8), dp(8), dp(8))

        input = EditText(act)
        input.hint = "اكتب لنوفا…"
        input.setTextColor(TXT)
        input.setHintTextColor(MUTED)
        input.setBackgroundColor(CARD)
        input.maxLines = 4
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        input.setPadding(dp(10), dp(8), dp(10), dp(8))
        bar.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        micBtn = Button(act)
        micBtn.text = "🎤"
        micBtn.textSize = 18f
        micBtn.setOnClickListener { onMic() }
        bar.addView(micBtn)

        sendBtn = Button(act)
        sendBtn.text = "ابعت"
        sendBtn.setOnClickListener { onSendOrStop() }
        bar.addView(sendBtn)
        /* الشريط: فوق مربع الكتابة مباشرة، في النص، وخلفيته شفافة. لما الوحش يتطفي الـView بيبقى
           GONE فالمساحة بترجع لوحدها. */
        val strip = LinearLayout(act)
        strip.orientation = LinearLayout.VERTICAL
        strip.gravity = Gravity.CENTER_HORIZONTAL
        strip.setBackgroundColor(0x00000000)
        val av = MonsterAvatarView(act)
        val ctl = AvatarController(av, AvatarPreference(act))
        avatar = av
        avatarCtl = ctl
        strip.addView(
            av,
            LinearLayout.LayoutParams(
                Math.round(MonsterAvatarView.WIDTH_DP * act.resources.displayMetrics.density),
                Math.round(MonsterAvatarView.HEIGHT_DP * act.resources.displayMetrics.density)
            )
        )
        root.addView(strip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return root
    }

    /**
     * بيرسم كارت التأكيد من [PendingActions]. مفيش تنفيذ هنا: الزرار هو اللي بينفّذ.
     * لو مفيش طلب مستني، الكارت بيختفي خالص.
     */
    private fun refreshCard() {
        val now = System.currentTimeMillis()
        val pending = try { PendingActions.pending(now) } catch (t: Throwable) { emptyList() }
        cardBar.removeAllViews()
        if (pending.isEmpty()) {
            cardBar.visibility = View.GONE
            return
        }
        /* كل طلب مستني بيظهر بكارتاته — الأحدث فوق. قبل كده كان أول طلب بس اللي بيظهر،
           فالدوسة كانت بتنفّذ طلب قديم والرد بيتكلم عن طلب تاني. */
        cardBar.visibility = View.VISIBLE
        for (c in pending.sortedByDescending { it.id }) renderOneCard(c)
        return
    }

    private fun renderOneCard(card: PendingActions.Card) {
        cardBar.visibility = View.VISIBLE
        cardBar.setBackgroundColor(CARD)

        val title = TextView(act)
        title.text = card.title
        title.setTextColor(TXT)
        title.textSize = 14f
        title.setTypeface(null, android.graphics.Typeface.BOLD)
        cardBar.addView(title)

        val body = TextView(act)
        body.text = card.body
        body.setTextColor(TXT)
        body.textSize = 14f
        body.setPadding(0, dp(4), 0, dp(6))
        cardBar.addView(body)

        val row = LinearLayout(act)
        row.orientation = LinearLayout.HORIZONTAL
        val yes = Button(act)
        yes.text = card.approveLabel
        yes.setOnClickListener { onCardApprove(card.id) }
        row.addView(yes, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val no = Button(act)
        no.text = card.cancelLabel
        no.setOnClickListener { onCardCancel(card.id) }
        row.addView(no, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        cardBar.addView(row)
        scrollBottom()
    }

    /**
     * الموافقة بتتنفّذ على خيط خلفية.
     *
     * العيب القديم: التنفيذ كان على خيط الواجهة، و`connect_phone` بيلف ٢٥ ثانية `Thread.sleep` —
     * يعني «التطبيق مش بيستجيب». والكارت بيقول «بشتغل…» لحد ما التنفيذ يرجع.
     */
    private fun onCardApprove(id: String) {
        if (working) return
        working = true
        refreshCard()
        statusLine.text = "بشتغل على الطلب…"
        Thread {
            val result = try {
                PendingActions.approve(id, System.currentTimeMillis())
            } catch (t: Throwable) {
                null
            }
            act.runOnUiThread {
                working = false
                refreshCard()
                try { refreshStatus() } catch (t: Throwable) { }
                if (result == null) {
                    addBubble("الطلب ده مش موجود — يمكن اتلغى أو استنى كتير.", mine = false, failed = true)
                    return@runOnUiThread
                }
                val (ok, text) = result
                addBubble(text, mine = false, failed = !ok)
                save(session.addNova(text, failed = !ok))
            }
        }.start()
    }

    private fun onCardCancel(id: String) {
        val card = PendingActions.cancel(id, System.currentTimeMillis())
        refreshCard()
        val said = if (card == null) "مفيش طلب مستني ألغيه." else "تمام، لغيت: " + card.body
        addBubble(said, mine = false)
        save(session.addNova(said))
    }

    /** «ما تعملش» بالكلام بتلغي الطلب المستني — زي زرار الإلغاء بالظبط. */
    private fun cancelPhrase(text: String): Boolean {
        val t = NativeIntent.norm(text)
        return listOf("ما تعملش", "متعملهاش", "ماتعملهاش", "الغيه", "الغي", "بلاش", "لأ يعمل", "لا تعمل")
            .any { t.contains(NativeIntent.norm(it)) }
    }

    private fun dp(v: Int): Int = Math.round(v * act.resources.displayMetrics.density)

    private fun refreshStatus() {
        val kind = try { EngineChoice.get(act.applicationContext) } catch (_: Throwable) { EngineKind.GGUF }
        val engine = if (kind == EngineKind.LITERTLM) "LiteRT-LM" else "llama.cpp"
        statusLine.text = "المحرك: $engine"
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
        if (act.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            act.requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), MIC_PERMISSION)
            return
        }
        voice.start()
    }

    override fun onTranscript(text: String) {
        act.runOnUiThread {
            input.setText(text)
            if (!session.busy) onSendOrStop()
        }
    }

    override fun onProblem(note: String, canOfferGoogle: Boolean) {
        act.runOnUiThread {
            val tail = if (canOfferGoogle) " تقدر تكتب بدل الكلام." else ""
            addBubble(note + tail, mine = false, failed = true)
        }
    }

    override fun onListening(on: Boolean) {
        act.runOnUiThread { micBtn.text = if (on) "⏹" else "🎤" }
    }

    /* ---------- الإرسال ---------- */

    private fun onSendOrStop() {
        if (session.busy) {
            NativeBrain.stop(act)
            return
        }
        val raw = input.text.toString()
        /* لو فيه كارت مستني وفا قال «ما تعملش»، بنلغي ومابنروحش للموديل. */
        if (cancelPhrase(raw) && PendingActions.pending(System.currentTimeMillis()).isNotEmpty()) {
            val card = PendingActions.cancel(PendingActions.pending(System.currentTimeMillis()).first().id, System.currentTimeMillis())
            input.setText("")
            refreshCard()
            val said = if (card == null) "مفيش طلب مستني ألغيه." else "تمام، لغيت: " + card.body
            addBubble(raw, mine = true)
            addBubble(said, mine = false)
            save(session.addNova(said))
            return
        }
        val line = session.addUser(raw)
        if (line == null) {
            if (raw.trim().isNotEmpty()) toast("الرسالة طويلة أوي")
            return
        }
        input.setText("")
        addBubble(line.text, mine = true)
        save(line)
        if (!session.beginTurn()) return
        /* أداة قراءة واضحة بتتنفّذ الأول، والرد بيتبني على نتيجتها — مش على كلام الموديل عنها.
           الطلب اللي مش أداة بيمشي زي ما هو، بالرد المتدفّق. */
        val tool = NativeIntent.match(line.text)
        /* أمر واضح لفعل («افتح واتساب» · «شغّل الفلاشة» · «فكرني بعد نص ساعة») بيروح للأداة
           مباشرة — مش للموديل. لو الأداة عملت كارت، الكارت بيظهر وتحته «مستني موافقتك». */
        val cmd = if (tool == null) NativeCommands.parse(line.text) else null
        if (tool != null) {
            startTool(tool, line.text)
        } else if (cmd != null) {
            startCommand(cmd)
        } else if (NativeUiFlag.toolLoopEnabled(act) && NativeAgent.available(act)) {
            startAgent(line.text)
        } else {
            startReply()
        }
    }

    /** تنفيذ أمر مباشر على خيط خلفية (بعض الأدوات بتعمل شبكة أو ملفات). */
    private fun startCommand(cmd: NativeCommands.Cmd) {
        val tv = addBubble("…", mine = false)
        setBusy(true)
        Thread {
            val (ok, text) = NativeAgent.runTool(act.applicationContext, cmd.id, cmd.args)
            act.runOnUiThread {
                setBusy(false)
                tv.text = text
                if (!ok) tv.setTextColor(BAD)
                save(session.addNova(text, failed = !ok))
                try { refreshCard() } catch (t: Throwable) { }
            }
        }.start()
    }

    /**
     * مسار الموديل-بيختار-أداة: مش متدفّق بقصد (الحلقة بتسأل الموديل أكتر من مرة)، ومقفول
     * افتراضيًا بمفتاحه.
     */
    private fun startAgent(said: String) {
        val tv = addBubble("…", mine = false)
        bubble = tv
        setBusy(true)
        NativeAgent.reply(act.applicationContext, session.system(), said) { answer ->
            act.runOnUiThread {
                if (bubble === tv) bubble = null
                when (answer) {
                    is NativeBrain.Answer.Ok -> {
                        if (answer.text.isBlank()) {
                            tv.text = "الرد رجع فاضي."
                            tv.setTextColor(BAD)
                            session.addNova(tv.text.toString(), failed = true)
                        } else {
                            tv.text = answer.text
                            save(session.addNova(answer.text))
                            speakIfEnabled(answer.text)
                        }
                    }
                    is NativeBrain.Answer.Failed -> {
                        val said2 = explain(answer.kind, answer.reason)
                        tv.text = said2
                        tv.setTextColor(BAD)
                        session.addNova(said2, failed = true)
                    }
                }
                session.endTurn()
                setBusy(false)
                scrollBottom()
            }
        }
    }

    private fun startTool(tool: NativeTool, said: String) {
        val tv = addBubble("…", mine = false)
        bubble = tv
        setBusy(true)
        NativeToolRunner.run(act.applicationContext, tool, said) { answer ->
            act.runOnUiThread {
                if (bubble === tv) bubble = null
                tv.text = answer.text
                if (!answer.ok) tv.setTextColor(BAD)
                session.endTurn()
                setBusy(false)
                if (answer.ok) {
                    save(session.addNova(answer.text))
                    speakIfEnabled(answer.text)
                } else {
                    session.addNova(answer.text, failed = true)
                }
                scrollBottom()
            }
        }
    }

    private fun startReply() {
        synchronized(pending) { pending.setLength(0) }
        lastPaint = 0L
        val tv = addBubble("…", mine = false)
        bubble = tv
        setBusy(true)
        NativeBrain.ask(
            act,
            session.system(),
            session.prompt(),
            onChunk = { piece ->
                synchronized(pending) { pending.append(piece) }
                val now = System.currentTimeMillis()
                if (now - lastPaint >= PAINT_MS) {
                    lastPaint = now
                    val shown = synchronized(pending) { pending.toString() }
                    act.runOnUiThread { if (bubble === tv) tv.text = shown }
                }
            },
            done = { answer -> act.runOnUiThread { finishReply(answer, tv) } }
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
                    speakIfEnabled(answer.text)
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
        "MODEL_FILE" -> "مفيش موديل منزّل. افتح «الإعدادات» ونزّل موديل، وبعدها ارجع هنا."
        "OUT_OF_MEMORY" -> "الذاكرة مش كفاية للموديل ده. جرّب موديل أصغر من الإعدادات."
        "STORAGE" -> "المساحة مش كفاية."
        "BUSY" -> "فيه رد شغال بالفعل. استنى ثانية."
        "ENGINE" -> if (reason.isBlank()) "المحرك مش جاهز." else reason
        else -> if (reason.isBlank()) "مش قادر أرد دلوقتي." else reason
    }

    /**
     * النطق في مكان واحد. المفتاح بيتقرا هنا بس: قبل كده كان مسار الأداة بينطق من غير ما يبص
     * على «نوفا تنطق: لأ»، فالإعداد كان بيتحترم في مسار ومش في التاني.
     */
    private fun speakIfEnabled(text: String) {
        if (!NativeUiFlag.speakEnabled(act)) return
        /* نفس الـcallbacks اللي الشات بينطق بيها: بداية الكلام = الفم بيتحرك، وonDone = يقفل.
           لو النطق مرفوض، onDone بييجي على طول فالوحش بيرجع idle. */
        val ctl = avatarCtl
        ctl?.speechStarted()
        voice.speak(text) {
            try { ctl?.speechDone() } catch (_: Throwable) {}
        }
    }

    private fun setBusy(on: Boolean) {
        sendBtn.text = if (on) "وقّف" else "ابعت"
        input.isEnabled = !on
        /* الكارت بيتحدّث بعد كل دور: لو أداة حطّت طلب، بيظهر فورًا. */
        if (!on) refreshCard()
    }

    /* ---------- الرسم والحفظ ---------- */

    private fun addBubble(text: String, mine: Boolean, failed: Boolean = false): TextView {
        val tv = TextView(act)
        tv.text = text
        tv.setTextColor(if (failed) BAD else TXT)
        tv.textSize = 15f
        tv.setTextIsSelectable(true)
        tv.setPadding(dp(12), dp(10), dp(12), dp(10))
        tv.setBackgroundColor(if (mine) MINE else CARD)
        tv.maxWidth = (act.resources.displayMetrics.widthPixels - dp(48)).coerceAtLeast(dp(120))
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.topMargin = dp(6)
        list.addView(tv, lp)
        scrollBottom()
        return tv
    }

    /**
     * الحفظ. لو فشل، بنقول لفا مرة واحدة في الشات بدل ما يفتكر المحادثة محفوظة وهي بتضيع.
     * الصمت هنا كان أسوأ من الفشل نفسه.
     */
    private fun save(line: ChatLine) {
        val s = store ?: run { warnNotSaved(); return }
        try {
            val hash = Integer.toHexString((line.role + line.text + line.ts).hashCode())
            s.insert(CONV, null, hash, line.role, line.text, line.ts)
        } catch (_: Throwable) {
            warnNotSaved()
        }
    }

    private fun warnNotSaved() {
        if (saveWarned) return
        saveWarned = true
        addBubble("تحذير: المحادثة مش بتتحفظ على الموبايل — الرسايل دي هتضيع لو قفلت التطبيق.", mine = false, failed = true)
    }

    private fun scrollBottom() {
        scroller.post { scroller.fullScroll(View.FOCUS_DOWN) }
    }

    private fun toast(msg: String) {
        Toast.makeText(act, msg, Toast.LENGTH_SHORT).show()
    }

    private companion object {
        const val CONV = NativeChatSession.CONV
        const val PAINT_MS = 120L
        const val MIC_PERMISSION = 71
        val CARD = 0xFF1E1F20.toInt()
        val MINE = 0xFF2A2B2D.toInt()
        val TXT = 0xFFE3E3E3.toInt()
        val MUTED = 0xFF9AA0A6.toInt()
        val BAD = 0xFFFFB4AB.toInt()
    }
}
