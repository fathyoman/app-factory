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
import com.builder.htmlapp.engine.chat.AnswerSource
import com.builder.htmlapp.engine.chat.BotStatus
import com.builder.htmlapp.engine.chat.AnswerSourceSetting
import com.builder.htmlapp.engine.chat.BookPassage
import com.builder.htmlapp.engine.chat.ChatClient
import com.builder.htmlapp.engine.chat.ChatTurn
import com.builder.htmlapp.engine.chat.ChatTurnLine
import com.builder.htmlapp.engine.ModelClient
import com.builder.htmlapp.engine.ModelRouter
import com.builder.htmlapp.engine.chat.PersonaCache
import com.builder.htmlapp.engine.chat.PersonaClient
import com.builder.htmlapp.engine.chat.PersonaPick
import com.builder.htmlapp.engine.chat.QueueSharedMemory
import com.builder.htmlapp.engine.chat.ReplyPlan
import com.builder.htmlapp.engine.chat.ReplyRoute
import com.builder.htmlapp.engine.keys.CloudKeys
import com.builder.htmlapp.engine.keys.KeystoreSecretBox
import com.builder.htmlapp.engine.keys.NovaKeys
import com.builder.htmlapp.engine.keys.NovaAgentClient
import com.builder.htmlapp.engine.keys.SharedPrefsRawPrefs
import com.builder.htmlapp.engine.queue.CommandQueueClient
import com.builder.htmlapp.engine.queue.CommandPollerAndroid
import com.builder.htmlapp.engine.queue.DevicePairing
import com.builder.htmlapp.engine.queue.QueueHttp
import com.builder.htmlapp.net.NovaNet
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
    private lateinit var offlineBtn: Button
    private lateinit var engineBtn: Button
    private lateinit var seeBtn: Button
    private lateinit var attachBtn: Button
    private lateinit var studyBtn: Button
    private lateinit var camBtn: Button
    private lateinit var micBtn: Button
    private lateinit var statusLine: TextView
    private lateinit var cardBar: LinearLayout
    /* الوحش فوق شريط الكتابة: ٨٤×٩٤dp، خلفية شفافة، ومابياخدش بلوك من الشات. */
    private var avatar: MonsterAvatarView? = null
    private var avatarCtl: AvatarController? = null
    private var greeted = false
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
        /* الشل بقى الافتراضي، والنسخ بيحصل في WebView مخفي بعد ما الشل يقوم (SkillsHandoff).
           فالسطر بيستنى شوية الأول: لو النسخ تم، ما بيتقالش حاجة خالص — ومفيش خطوة على فا.
           لو ما تمّش، بيبقى الطريق الاحتياطي معروف. */
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            try {
                if (!SkillsStore(act).imported()) addBubble(ChatExtras.handoffNote(), mine = false, failed = false)
            } catch (_: Throwable) {
            }
        }, HANDOFF_GRACE_MS)
        refreshPersona()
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
        try { refreshExtras() } catch (_: Throwable) {}
        try { refreshCard() } catch (_: Throwable) {}
        /* اسم المحرك في الهيدر بيتقرا مع كل رجوع: كان بيتكتب مرة واحدة وقت البناء، فلو المحرك
           اتغيّر من الإعدادات الشات كان لسه بيقول المحرك القديم. */
        try { refreshStatus() } catch (_: Throwable) {}
        /* المفتاح بيتقرا مع كل رجوع، فتغييره من الإعدادات بيبان هنا على طول. */
        try { avatarCtl?.foreground() } catch (_: Throwable) {}
        /* ترحيب مرة واحدة أول ما الشات يبان، وبعدها يستقر. */
        if (!greeted) {
            greeted = true
            try { avatarCtl?.greet() } catch (_: Throwable) {}
        }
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
        val granted = grantResults.isNotEmpty() &&
            grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (requestCode == MIC_PERMISSION) {
            if (granted) voice.start() else toast("من غير إذن المايك مفيش كلام.")
            return true
        }
        /* الكاميرا ليها إذنها لوحدها: لو اترفض بنقول، ولو اتقبل بنفتحها على طول. */
        if (requestCode == REQ_CAM_PERM) {
            if (granted) startCamera() else addBubble(ChatExtras.cameraDenied(), mine = false, failed = true)
            return true
        }
        return false
    }

    /**
     * الشخصية + صورة نوفا عن نفسها، من نفس المصدرين اللي الصفحة بتقرا منهم. البرومبت الفقير
     * بيخلّي الشات الأصلي أضعف من الصفحة، وده مش مقبول كمرحلة.
     */
    /**
     * نص الشخصية: نص البوت لو اتحمّل، وإلا نص التطبيق. مفيش شخصية مكتوبة هنا بقصد — تليجرام
     * و/chat والتطبيق لازم يتكلموا بنفس النص، ولو التطبيق عنده نسخة تانية الرد المحلي بيبان
     * كأنه حد تاني.
     */
    private fun safePersona(): String {
        val local = try { Persona.block() } catch (_: Throwable) { "" }
        val remote = try { personaCache().current()?.persona } catch (_: Throwable) { null }
        val self = try { SelfImage.text(act) } catch (_: Throwable) { "" }
        /* الحالة في البرومبت: من غيرها الموديل بيقول له «وصّلني بالبوت» وهو متصل. */
        val paired = try { CommandPollerAndroid.isPaired(act) } catch (_: Throwable) { false }
        val persona = BotStatus.withStatus(PersonaPick.pick(remote, local), paired)
        return NativePrompt.compose(persona, self)
    }

    private fun prefs(): SharedPrefsRawPrefs = SharedPrefsRawPrefs(act.applicationContext)

    private fun personaCache(): PersonaCache = PersonaCache(prefs())

    /** اختيار فا: البوت ولا الموديل. */
    private fun answerSource(): AnswerSource = try {
        AnswerSourceSetting(prefs()).value()
    } catch (t: Throwable) {
        AnswerSource.BOT
    }

    /** الشخصية بتتسأل مرة عند الفتح؛ النص بيتكتب بس لما النسخة تتغيّر. */
    private fun refreshPersona() {
        Thread {
            try {
                val client = queueClient() ?: return@Thread
                val fresh = PersonaClient(client.first, client.second) { m, u, b -> QueueHttp.transport()(m, u, b) }.fetch()
                    ?: return@Thread
                if (personaCache().store(fresh)) {
                    android.util.Log.i("NOVA_PERSONA", "نص الشخصية اتحدّث للنسخة " + fresh.version)
                }
            } catch (t: Throwable) {
            }
        }.start()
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

        /* الزراير الزيادة: نفس اللي في الصفحة، بس بتشتغل على نفس المفاتيح الأصلية —
           «بدون نت» بيقفل NovaNet، و«الموديل» بيغيّر EngineChoice، و«شوف معايا» بيشغّل الخدمة. */
        val extras = LinearLayout(act)
        extras.orientation = LinearLayout.HORIZONTAL
        extras.setPadding(dp(8), 0, dp(8), 0)

        offlineBtn = Button(act)
        offlineBtn.text = "بدون نت"
        offlineBtn.textSize = 11f
        offlineBtn.setOnClickListener { toggleOffline() }
        extras.addView(offlineBtn)

        engineBtn = Button(act)
        engineBtn.text = "الموديل"
        engineBtn.textSize = 11f
        engineBtn.setOnClickListener { switchEngine() }
        extras.addView(engineBtn)

        seeBtn = Button(act)
        seeBtn.text = "شوف معايا"
        seeBtn.textSize = 11f
        seeBtn.setOnClickListener { toggleSee() }
        extras.addView(seeBtn)

        attachBtn = Button(act)
        attachBtn.text = "إرفاق"
        attachBtn.textSize = 11f
        attachBtn.setOnClickListener { pickFile() }
        extras.addView(attachBtn)

        studyBtn = Button(act)
        studyBtn.text = "مذاكرة"
        studyBtn.textSize = 11f
        studyBtn.setOnClickListener { toggleStudy() }
        extras.addView(studyBtn)

        camBtn = Button(act)
        camBtn.text = "كاميرا"
        camBtn.textSize = 11f
        camBtn.setOnClickListener { onCamera() }
        extras.addView(camBtn)
        root.addView(extras, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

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
            seedFromSharedMemory()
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
        /* المحادثة المحفوظة بتترسم من غير ما تحرّك تعبير الوحش: دي رسايل قديمة مش رد جديد. */
        seeding = true
        for (l in seeded) addBubble(l.text, mine = l.role == NativeChatSession.USER)
        seeding = false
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
        act.runOnUiThread {
            micBtn.text = if (on) "⏹" else "🎤"
            /* الوحش بيسمع طول ما المايك شغال. */
            if (on) avatarCtl?.listeningStarted() else avatarCtl?.listeningStopped()
        }
    }

    /**
     * جهاز جديد (أو شات ممسوح): السياق بييجي من الذاكرة المشتركة، فالمحادثة اللي حصلت في تليجرام
     * مش بتضيع. مابيتعرضش كفقاعات — بيتحط في الجلسة عشان الردود المحلية تعرف السياق.
     */
    private fun seedFromSharedMemory() {
        Thread {
            try {
                val turn = chatTurn() ?: return@Thread
                val rows = turn.recentShared(8)
                if (rows.isEmpty()) return@Thread
                act.runOnUiThread {
                    if (session.lines().isNotEmpty()) return@runOnUiThread
                    val now = System.currentTimeMillis()
                    session.seed(rows.map {
                        ChatLine(
                            if (it.role == "user") NativeChatSession.USER else NativeChatSession.NOVA,
                            it.content,
                            now
                        )
                    })
                }
            } catch (t: Throwable) {
            }
        }.start()
    }

    /* ---------- الإرسال ---------- */

    /** الكتالوج بيتقرا مرة للشاشة: الفهرس صغير، والاختيار بيحصل عند كل رسالة. */
    private val skillCatalog by lazy {
        try { com.builder.htmlapp.engine.skills.SkillCatalog.forContext(act) } catch (_: Throwable) { null }
    }

    /**
     * المهارة المختارة للسؤال ده، من **مفاتيحه الشغالة**. مكان واحد للاختيار: المحلي بياخد
     * برومبت كامل، والبوت بياخد بلوك المهارة بس.
     */
    private fun skillPick(question: String): com.builder.htmlapp.engine.skills.SkillCatalog.Pick {
        val catalog = skillCatalog ?: return com.builder.htmlapp.engine.skills.SkillCatalog.Pick.None
        val enabled = try { SkillsStore(act).enabled() } catch (_: Throwable) { emptySet() }
        return try { catalog.pick(question, SkillPick.allowed(enabled)) } catch (_: Throwable) {
            com.builder.htmlapp.engine.skills.SkillCatalog.Pick.None
        }
    }

    /**
     * البرومبت اللي بيتبعت للموديل: الشخصية، ومعه المهارة اللي الكتالوج اختارها من **مفاتيحه
     * الشغالة**. من غير المفاتيح دي، المفتاح في شاشة المهارات كان شكله بس.
     */
    private fun systemPrompt(question: String): String =
        BotTurn.localPrompt(session.system(), skillPick(question))

    /* ---------- المرفق والمذاكرة ---------- */

    private var attachedName: String = ""
    private var attachedText: String = ""
    private var studyMode: Boolean = false

    /** المرفق جزء من الرسالة، مش حاجة جنبها: النموذج مابيشوفش غير اللي اتبعت. */
    private fun withAttachment(typed: String): String {
        if (attachedText.isBlank()) return typed
        val head = if (typed.isBlank()) "" else typed + "\n\n"
        val ref = ChatExtras.attachRef(studyMode)
        return head + "[" + ref + ": " + attachedName + "]\n" + attachedText
    }

    private fun attachmentLabel(): String =
        if (attachedText.isBlank()) "" else ChatExtras.attachBubble(attachedName, studyMode)

    private fun clearAttachment() {
        attachedName = ""
        attachedText = ""
        refreshExtras()
    }

    /** اختيار ملف من الجهاز: نص بس اللي بيتقرا، ولو مش نص بنقوله. */
    private fun pickFile() {
        try {
            val i = android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT)
            i.addCategory(android.content.Intent.CATEGORY_OPENABLE)
            i.type = "*/*"
            act.startActivityForResult(i, REQ_ATTACH)
        } catch (_: Throwable) {
            addBubble(ChatExtras.attachPickerFailed(), mine = false, failed = true)
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?): Boolean {
        if (requestCode == REQ_CAMERA) {
            val file = camFile
            if (resultCode != android.app.Activity.RESULT_OK || file == null || !file.exists()) {
                addBubble(ChatExtras.cameraCancelled(), mine = false, failed = false)
                return true
            }
            readPhoto(file)
            return true
        }
        if (requestCode != REQ_ATTACH) return false
        val uri = data?.data
        if (resultCode != android.app.Activity.RESULT_OK || uri == null) return true
        val name = nameOf(uri)
        val text = try {
            act.contentResolver.openInputStream(uri)?.use { input ->
                val buf = CharArray(ATTACH_MAX)
                var read = 0
                val r = input.reader()
                while (read < ATTACH_MAX) {
                    val n = r.read(buf, read, ATTACH_MAX - read)
                    if (n <= 0) break
                    read += n
                }
                String(buf, 0, read)
            } ?: ""
        } catch (_: Throwable) {
            ""
        }
        if (text.isBlank()) {
            addBubble(ChatExtras.attachNotText(name), mine = false, failed = true)
            return true
        }
        attachedName = name
        attachedText = text
        refreshExtras()
        addBubble(ChatExtras.attached(name, text.length, studyMode), mine = false, failed = false)
        return true
    }

    private fun nameOf(uri: android.net.Uri): String = try {
        var name = ""
        act.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) name = c.getString(0) ?: ""
        }
        if (name.isBlank()) uri.lastPathSegment ?: "ملف" else name
    } catch (_: Throwable) {
        uri.lastPathSegment ?: "ملف"
    }

    /** وضع المذاكرة: المرفق بيفضل مرجع لكل سؤال لحد ما يتقفل. */
    private fun toggleStudy() {
        studyMode = !studyMode
        refreshExtras()
        addBubble(ChatExtras.studyNote(studyMode), mine = false, failed = false)
    }

    /* ---------- الكاميرا ---------- */

    private var camFile: java.io.File? = null
    private var cameraBusy: Boolean = false

    private fun onCamera() {
        val granted = try {
            act.checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) {
            false
        }
        if (!granted) {
            try {
                act.requestPermissions(arrayOf(android.Manifest.permission.CAMERA), REQ_CAM_PERM)
            } catch (_: Throwable) {
                addBubble(ChatExtras.cameraDenied(), mine = false, failed = true)
            }
            return
        }
        startCamera()
    }

    /** الكاميرا بتكتب في ملف بتاعنا (FileProvider)، فالصورة بترجع لنا مش لمكتبة الصور. */
    private fun startCamera() {
        val file = try {
            val dir = java.io.File(act.cacheDir, "diag").apply { mkdirs() }
            java.io.File(dir, "nova-cam-" + System.currentTimeMillis() + ".jpg")
        } catch (_: Throwable) {
            addBubble(ChatExtras.cameraFailed(), mine = false, failed = true)
            return
        }
        camFile = file
        try {
            val uri = androidx.core.content.FileProvider.getUriForFile(act, act.packageName + ".diag", file)
            val i = android.content.Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE)
            i.putExtra(android.provider.MediaStore.EXTRA_OUTPUT, uri)
            i.addFlags(android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            act.startActivityForResult(i, REQ_CAMERA)
        } catch (_: Throwable) {
            addBubble(ChatExtras.cameraFailed(), mine = false, failed = true)
        }
    }

    /** قراية الصورة على خيط تاني: القارئ تقيل، والشاشة مش هتستنى. */
    private fun readPhoto(file: java.io.File) {
        cameraBusy = true
        refreshExtras()
        Thread {
            var text = ""
            var lines = 0
            var ms = 0L
            var why = ""
            try {
                val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeFile(file.absolutePath, opts)
                val scale = if (opts.outWidth > PHOTO_MAX) opts.outWidth / PHOTO_MAX else 1
                val real = android.graphics.BitmapFactory.Options().apply { inSampleSize = if (scale > 1) scale else 1 }
                val bmp = android.graphics.BitmapFactory.decodeFile(file.absolutePath, real)
                if (bmp == null) {
                    why = "الصورة مش مقروءة"
                } else {
                    val ocr = com.builder.htmlapp.ocr.NanoOcr(act.applicationContext)
                    if (!ocr.ready()) {
                        why = ocr.why()
                    } else {
                        val r = ocr.read(bmp)
                        if (r == null) {
                            why = "القارئ رجّع فاضي"
                        } else {
                            text = r.text
                            lines = r.lines
                            ms = r.ms
                        }
                    }
                }
            } catch (t: Throwable) {
                why = t.javaClass.simpleName
            }
            val outText = text
            act.runOnUiThread {
                cameraBusy = false
                when {
                    outText.isNotBlank() -> {
                        attachedName = "صورة"
                        attachedText = if (outText.length > ATTACH_MAX) outText.substring(0, ATTACH_MAX) else outText
                        addBubble(ChatExtras.cameraRead(lines, ms), mine = false, failed = false)
                    }
                    why.isNotBlank() -> addBubble(ChatExtras.cameraNoOcr(why), mine = false, failed = true)
                    else -> addBubble(ChatExtras.cameraEmpty(), mine = false, failed = true)
                }
                refreshExtras()
            }
        }.start()
    }

    /* ---------- الزراير الزيادة ---------- */

    /** نفس مفتاح الصفحة: [NovaNet] هو اللي المسار السحابي بيقراه قبل أي نداء. */
    private fun toggleOffline() {
        val on = !NovaNet.isOffline(act)
        NovaNet.setOffline(act, on)
        refreshExtras()
        addBubble(ChatExtras.offlineNote(on), mine = false, failed = false)
    }

    private fun switchEngine() {
        val now = try { EngineChoice.get(act.applicationContext) } catch (_: Throwable) { EngineKind.GGUF }
        val next = ChatExtras.nextEngine(now)
        val ok = try { EngineChoice.set(act.applicationContext, next) } catch (_: Throwable) { false }
        refreshExtras()
        refreshStatus()
        if (ok) addBubble(ChatExtras.engineLabel(next) + " — التغيير بياخد مفعوله مع الرد اللي بعده.", mine = false, failed = false)
        else addBubble("مش قادر أغيّر المحرك.", mine = false, failed = true)
    }

    /** «شوف معايا» بياخد المايك والشاشة، فمابيتشغّلش لو الخدمة مش مفعّلة — بنقول السبب. */
    private fun toggleSee() {
        val intent = android.content.Intent(act, com.builder.htmlapp.see.SeeWithMeService::class.java)
        if (com.builder.htmlapp.see.SeeWithMeService.isOn(act)) {
            try { act.stopService(intent) } catch (_: Throwable) {}
            refreshExtras()
            addBubble(ChatExtras.seeStopped(), mine = false, failed = false)
            return
        }
        if (com.builder.htmlapp.NovaAccessibilityService.instance == null) {
            addBubble(ChatExtras.seeNeedsAccessibility(), mine = false, failed = true)
            return
        }
        val ok = try {
            if (android.os.Build.VERSION.SDK_INT >= 26) act.startForegroundService(intent) else act.startService(intent)
            true
        } catch (_: Throwable) {
            false
        }
        refreshExtras()
        addBubble(if (ok) ChatExtras.seeStarted() else "مش قادر أشغّل «شوف معايا».", mine = false, failed = !ok)
    }

    /** لافتات الزراير بتتبع الحالة الحقيقية، مش ذاكرة داخلية. */
    private fun refreshExtras() {
        val off = try { NovaNet.isOffline(act) } catch (_: Throwable) { false }
        offlineBtn.text = ChatExtras.offlineLabel(off)
        val kind = try { EngineChoice.get(act.applicationContext) } catch (_: Throwable) { EngineKind.GGUF }
        engineBtn.text = ChatExtras.engineLabel(kind)
        val see = try { com.builder.htmlapp.see.SeeWithMeService.isOn(act) } catch (_: Throwable) { false }
        seeBtn.text = ChatExtras.seeButton(see)
        attachBtn.text = ChatExtras.attachButton(attachedText.isNotBlank())
        camBtn.text = ChatExtras.cameraButton(cameraBusy)
        studyBtn.text = ChatExtras.studyButton(studyMode)
    }

    private fun onSendOrStop() {
        if (session.busy) {
            NativeBrain.stop(act)
            return
        }
        val typed = input.text.toString()
        /* لو فيه كارت مستني وفا قال «ما تعملش»، بنلغي ومابنروحش للموديل. */
        if (cancelPhrase(typed) && PendingActions.pending(System.currentTimeMillis()).isNotEmpty()) {
            val card = PendingActions.cancel(PendingActions.pending(System.currentTimeMillis()).first().id, System.currentTimeMillis())
            input.setText("")
            refreshCard()
            val said = if (card == null) "مفيش طلب مستني ألغيه." else "تمام، لغيت: " + card.body
            addBubble(typed, mine = true)
            addBubble(said, mine = false)
            save(session.addNova(said))
            return
        }
        /* المرفق بيتحط في نص الرسالة اللي بتروح للنموذج، والفقاعة بتقول إن فيه ملف —
           عشان اللي بيتقال للنموذج يبان للي بيقرا. */
        val raw = withAttachment(typed)
        val line = session.addUser(raw)
        if (line == null) {
            if (typed.trim().isNotEmpty()) toast("الرسالة طويلة أوي")
            return
        }
        input.setText("")
        addBubble(typed + attachmentLabel(), mine = true)
        if (!studyMode) clearAttachment()
        save(line)
        if (!session.beginTurn()) return
        /* أداة قراءة واضحة بتتنفّذ الأول، والرد بيتبني على نتيجتها — مش على كلام الموديل عنها.
           الطلب اللي مش أداة بيمشي زي ما هو، بالرد المتدفّق. */
        val tool = NativeIntent.match(line.text)
        /* أمر واضح لفعل («افتح واتساب» · «شغّل الفلاشة» · «فكرني بعد نص ساعة») بيروح للأداة
           مباشرة — مش للموديل. لو الأداة عملت كارت، الكارت بيظهر وتحته «مستني موافقتك». */
        val cmd = if (tool == null) NativeCommands.parse(line.text) else null
        /* كل دور بيبدأ من غير حكم على البوت: الحالة دي بتتكتب في الدور ده بس. */
        botEmpty = false
        /* القرار كله في [ChatRoute]: الحلقة مش بتاخد السؤال إلا لو فيه موديل جاهز فعلًا. */
        when (ChatRoute.choose(tool != null, cmd != null, NativeUiFlag.toolLoopEnabled(act), NativeAgent.available(act))) {
            ChatRoute.Kind.TOOL -> startTool(tool!!, line.text)
            ChatRoute.Kind.COMMAND -> startCommand(cmd!!)
            ChatRoute.Kind.AGENT -> startAgent(line.text)
            ChatRoute.Kind.REPLY -> startTurn(line.text)
        }
    }

    /* ---------- الرد: البوت الأول، والمحلي بديل ---------- */

    /** آخر سؤال من فا. الرد المحلي بيتبعت معاه للذاكرة المشتركة بعدين. */
    private var lastSaid: String = ""

    /** التوكن والعنوان، أو null لو مش مقرون. */
    private fun queueClient(): Pair<String, String>? {
        return try {
            val pairing = DevicePairing(
                SharedPrefsRawPrefs(act.applicationContext, DevicePairing.PREFS),
                KeystoreSecretBox(DevicePairing.ALIAS)
            ) { base, token -> CommandQueueClient(base, token, QueueHttp.transport()) }
            val token = pairing.token() ?: return null
            pairing.baseUrl() to token
        } catch (t: Throwable) {
            null
        }
    }

    /**
     * دور الرد عبر البوت، أو null لو الجهاز مش مقرون أو الوضع بدون نت.
     *
     * null مش خطأ: معناه إن اللي بعده في الترتيب هو اللي بيرد.
     */
    private fun chatTurn(): ChatTurn? {
        if (NovaNet.isOffline(act)) return null
        return try {
            val baseToken = queueClient() ?: return null
            /* اتنين عملاء على نفس البوت: واحد للشات (/chat) وواحد للذاكرة المشتركة
               (/app/context و/app/turn). الشات عنده عقد مختلف عن الطابور، فمينفعش نفس النوع. */
            val chat = ChatClient(baseToken.first, baseToken.second, QueueHttp.transport())
            val queue = CommandQueueClient(baseToken.first, baseToken.second, QueueHttp.transport())
            ChatTurn(chat, QueueSharedMemory(queue))
        } catch (t: Throwable) {
            null
        }
    }

    /** آخر الأدوار من غير سطر السؤال الحالي ومن غير السطور اللي فشلت. */
    private fun historyLines(question: String): List<ChatTurnLine> {
        val rows = session.lines()
            .filter { !it.failed && it.text.isNotBlank() }
            .map {
                ChatTurnLine(
                    if (it.role == NativeChatSession.USER) "user" else "assistant",
                    it.text
                )
            }
        if (rows.isEmpty()) return rows
        val last = rows[rows.size - 1]
        return if (last.role == "user" && last.content.trim() == question.trim()) rows.dropLast(1) else rows
    }

    /**
     * دور واحد: الكتب الأول، وبعدها الرد.
     *
     * لو البوت متاح، المقاطع (لو فيه) بتروح مع السؤال فيرد من الكتب، والسؤال والرد بيتكتبوا في
     * الذاكرة المشتركة عند البوت — فمفيش `/app/turn` هنا بقصد.
     * ولو مش متاح (مش مقرون، أو بدون نت، أو البوت ماردّش)، المقاطع نفسها هي الرد لو موجودة، وإلا
     * الموديل المحلي — والدور بيتكتب بـ`/app/turn` بعدين عشان يبقى في نفس الذاكرة.
     */
    private fun startTurn(question: String) {
        lastSaid = question
        setBusy(true)
        Thread {
            val found = try {
                NativeBookSkills.searchFirst({ q ->
                    com.builder.htmlapp.brain.BrainAnswer.answer(act.applicationContext, q)
                }, question, NativeBookSkills.DEFAULT_BUDGET_MS)
            } catch (t: Throwable) {
                NativeBookSkills.Lookup.Failed(t.javaClass.simpleName)
            }
            val passages = (found as? NativeBookSkills.Lookup.Found)?.passages ?: emptyList()
            val source = answerSource()
            /* الترتيب اللي فا اختاره: المصدر المختار، والتاني بديل، والموبايل آخر واحد.
               «علشان لو حصل حاجه فى السرفر ولا حاجه الطريق القديم يشتغل مايقفش». */
            val route = ReplyRoute(
                bot = { q -> botText(q, passages) },
                cloud = { q -> cloudText(q) }
            )
            val hit = route.network(question, source)
            act.runOnUiThread {
                if (hit != null) {
                    showRouted(question, hit)
                    return@runOnUiThread
                }
                /* الاتنين ماردّوا: الموديل اللي على الموبايل، والكلام بيقول إن ده اللي حصل. */
                val failedBoth = ReplyPlan.order(source).filter { it != ReplyPlan.Brain.DEVICE }
                deviceNote = ReplyPlan.switchNote(failedBoth, ReplyPlan.Brain.DEVICE)
                android.util.Log.i("NOVA_CHAT", "الشبكة ماردّتش، الموبايل بيرد (" + source.raw + ")")
                when (found) {
                    is NativeBookSkills.Lookup.Found -> {
                        val withNote = if (deviceNote.isBlank()) found.text else found.text + "\n" + deviceNote
                        showLocalFromBooks(withNote)
                        rememberLocal(question, found.text)
                    }
                    is NativeBookSkills.Lookup.TooSlow -> {
                        android.util.Log.i("NOVA_BOOKS", "books-first: البحث ماخلصش في " + NativeBookSkills.DEFAULT_BUDGET_MS + " ms")
                        setBusy(false)
                        startLocalReply(question)
                    }
                    is NativeBookSkills.Lookup.Failed -> {
                        android.util.Log.i("NOVA_BOOKS", "books-first: " + found.reason)
                        setBusy(false)
                        startLocalReply(question)
                    }
                    is NativeBookSkills.Lookup.NotFound -> {
                        setBusy(false)
                        startLocalReply(question)
                    }
                }
            }
        }.start()
    }

    /** جملة التبديل اللي بتتحط مع رد الموبايل. */
    private var deviceNote: String = ""

    /** البوت رد في الدور ده، والرد كان فاضي (مش «ماردّاش»). بيتكتب من ثريد وبيتقرا على الواجهة. */
    @Volatile private var botEmpty: Boolean = false

    /**
     * نص البوت من /chat، أو null لو ماردّش.
     *
     * المهارة اللي الكتالوج اختارها بتروح مع الطلب في `system_block` — البلوك ده هو اللي بيخلّي
     * مفتاح المهارات شغال على رد البوت كمان، مش على المحلي بس. و`prompt_source` اللي بيرجع
     * بيتكتب في اللوج، عشان البيلد الجاي يثبت إن البوت استخدمه فعلًا.
     */
    private fun botText(question: String, passages: List<NativeBookSkills.Passage>): String? {
        val turn = chatTurn() ?: return null
        val block = BotTurn.block(skillPick(question))
        val r = turn.reply(
            question,
            historyLines(question),
            passages.map { BookPassage(it.book, it.heading, it.text) },
            AnswerSource.BOT,
            block ?: ""
        )
        BotTurn.log(r, sent = block != null)?.let { android.util.Log.i("NOVA_CHAT", it) }
        if (BotTurn.empty(r)) botEmpty = true
        return when (r) {
            is ChatTurn.Result.Remote -> r.text
            else -> null
        }
    }

    /**
     * موديل التطبيق السحابي: نفس مسار المزوّد اللي التطبيق بيستخدمه بمفتاحه. الموديل اللي على
     * الموبايل مابيتنادىش من هنا بقصد — ده آخر واحد في الترتيب، والشات هو اللي بينادي عليه.
     */
    private fun cloudText(question: String): String? {
        if (NovaNet.isOffline(act)) return null
        return try {
            /* مفتاح Gemini اللي الصفحة بعتته للطبقة الأصلية (Android.agentConfig) بيتحوّل للسجل
               المشفّر مرة واحدة، من غير ما فا يدخّله تاني. الأصل القديم بيفضل في مكانه. */
            val vault = NovaKeys.vault(act.applicationContext)
            CloudKeys.ensure(vault, SharedPrefsRawPrefs(act.applicationContext), ModelRouter.GEMINI_URL, ModelRouter.GEMINI_MODEL)
            if (!CloudKeys.ready(vault)) return null
            /* ModelClient مش fun interface، فالتنفيذ بـobject صريح: المزوّد مش المفروض ينادي
               الموديل اللي على الموبايل هنا — ده آخر واحد في الترتيب والشات هو اللي بينادي عليه. */
            val noLocal = object : ModelClient {
                override fun decide(system: String, user: String): String = ""
            }
            val client = NovaAgentClient.forTask(act.applicationContext, noLocal, offline = false)
            val text = client.decide(systemPrompt(question), question)
            if (ReplyPlan.cloudFailed(text)) null else text.trim()
        } catch (t: Throwable) {
            null
        }
    }

    /** رد من واحد من الاتنين، ومعه — لو حصل تبديل — مين ماردّش. */
    private fun showRouted(question: String, a: ReplyRoute.Answer) {
        val note = BotTurn.note(a.failed, a.answered, botEmpty)
        val text = if (note.isEmpty()) a.text else a.text + "\n" + note
        val tv = addBubble(text, mine = false)
        setBusy(false)
        save(session.addNova(text))
        /* النطق للنص بس: جملة «مين رد» مش كلام نوفا. */
        speakIfEnabled(a.text)
        session.endTurn()
        try { refreshCard() } catch (t: Throwable) { }
        if (tv.text.isEmpty()) tv.text = text
        /* /chat بيكتب الدورين عنده؛ اللي جاي من موديل التطبيق بيتكتب من هنا. */
        if (a.answered != ReplyPlan.Brain.BOT) rememberLocal(question, a.text)
        android.util.Log.i("NOVA_CHAT", "رد من " + a.answered.raw)
        scrollBottom()
    }

    /** الرد من مقاطع الكتب نفسها — من غير موديل، وبيتبعت للذاكرة المشتركة. */
    private fun showLocalFromBooks(text: String) {
        val tv = addBubble(text, mine = false)
        setBusy(false)
        save(session.addNova(text))
        speakIfEnabled(text)
        session.endTurn()
        try { refreshCard() } catch (t: Throwable) { }
        if (tv.text.isEmpty()) tv.text = text
        scrollBottom()
    }

    /** المسار المحلي القديم: حلقة الأدوات لو مفتوحة، وإلا الرد المتدفّق. */
    private fun startLocalReply(question: String) {
        when (ChatRoute.choose(false, false, NativeUiFlag.toolLoopEnabled(act), NativeAgent.available(act))) {
            ChatRoute.Kind.AGENT -> startAgent(question)
            else -> startReply()
        }
    }

    /**
     * رد التطبيق بنفسه بيتكتب عند البوت كدورين، عشان ذاكرة التطبيق وتليجرام يفضلوا حاجة واحدة.
     * `/chat` بيكتب لوحده، فبننده ده للمحلي بس.
     */
    private fun rememberLocal(user: String, nova: String) {
        val turn = chatTurn() ?: return
        Thread {
            try { turn.rememberLocal(user, nova) } catch (t: Throwable) { }
        }.start()
    }

    /**
     * سؤال عن الكتب: البحث في الفهرس، والمقاطع هي اللي بتتعرض — مش كلام الموديل عن الكتب.
     * لو الكتب مش منزّلة أو البحث وقع، الرسالة بتقول كده بالحرف بدل ما تسيب الشات فاضي.
     */
    private fun startBooks(question: String) {
        val tv = addBubble("…", mine = false)
        setBusy(true)
        Thread {
            val tool = NativeBookSkills.build { q ->
                com.builder.htmlapp.brain.BrainAnswer.answer(act.applicationContext, q)
            }
            val (ok, text) = tool.execute(mapOf(NativeBookSkills.ARG_QUERY to question))
            act.runOnUiThread {
                setBusy(false)
                tv.text = text
                if (!ok) tv.setTextColor(BAD)
                save(session.addNova(text, failed = !ok))
                if (ok) speakIfEnabled(text)
            }
        }.start()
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
        NativeAgent.reply(act.applicationContext, systemPrompt(said), said) { answer ->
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
                            rememberLocal(lastSaid, answer.text)
                        }
                    }
                    is NativeBrain.Answer.Failed -> {
                        val plan = AgentOutcome.plan(answer.kind, answer.reason) { k, r -> explain(k, r) }
                        if (plan.fallThrough) {
                            /* المحرك مش قادر: بنكمّل على نفس ترتيب الشات بدل ما نقف هنا.
                               الحلقة بتسيب الجلسة مفتوحة، والمسار اللي بعدها هو اللي بيقفلها. */
                            tv.text = plan.text
                            tv.setTextColor(MUTED)
                            startTurn(said)
                            return@runOnUiThread
                        }
                        tv.text = plan.text
                        tv.setTextColor(BAD)
                        if (plan.addsFailedBubble) session.addNova(plan.text, failed = true)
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
            systemPrompt(lastSaid),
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
                    tv.text = BotTurn.lastLine(botEmpty, "الرد رجع فاضي.")
                    tv.setTextColor(BAD)
                } else {
                    tv.text = answer.text
                    save(session.addNova(answer.text))
                    speakIfEnabled(answer.text)
                    rememberLocal(lastSaid, answer.text)
                }
            }
            is NativeBrain.Answer.Failed -> {
                /* السبب هنا فعل حقيقي (مفيش موديل منزّل · ذاكرة مش كفاية) وفيه خطوة يعملها،
                   فبيتفضل زي ما هو. حكاية البوت الفاضي بتتقال في سطر التبديل، وفي الحالة اللي
                   مفيش فيها أي كلام تاني. */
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
        /* الفك من الصوت اللي بيتنطق فعلًا: الصوت المصري بيدّي مستواه من الـPCM (محركه مش بيعلن
           جلسة)، ومحرك أندرويد بيتقرا من جلسته. ولو الاتنين مش متاحين، الوحش بيكمل بلوب الـWebP. */
        try {
            if (voice.egyptianSpeaking()) ctl?.attachPcmJaw(
                { voice.egyptianJawLevel() },
                { voice.egyptianJawBrightness() }
            )
            else ctl?.attachAudioSession(voice.audioSessionId())
        } catch (_: Throwable) { }
    }

    private fun setBusy(on: Boolean) {
        sendBtn.text = if (on) "وقّف" else "ابعت"
        input.isEnabled = !on
        /* الوحش بيفكر طول ما الشات مستني رد. */
        if (on) avatarCtl?.thinkingStarted() else avatarCtl?.thinkingStopped()
        /* وش الانتظار ماسك طول ما الشات مستني رد. */
        avatarCtl?.waiting(on)
        /* الكارت بيتحدّث بعد كل دور: لو أداة حطّت طلب، بيظهر فورًا. */
        if (!on) refreshCard()
    }

    /* ---------- الرسم والحفظ ---------- */

    /** بنحفظ رسايل المحادثة القديمة: مفيش تعبير ولا حركة، دي مش رد جديد. */
    private var seeding = false

    private fun addBubble(text: String, mine: Boolean, failed: Boolean = false): TextView {
        /* الرد نفسه هو اللي بيحدد تعبير الوحش، والفشل له حركة قصيرة. */
        if (!mine && !seeding) avatarCtl?.replyArrived(text, failed)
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
        const val REQ_ATTACH = 4201
        /** سقف نص المرفق: ٢٠ ألف حرف — أكبر من كده بيتحوّل لضجيج في البرومبت. */
        const val ATTACH_MAX = 20000
        /** ٨ ثواني: قد الـWebView المخفي ما يحمّل الصفحة وينادي النسخ، وبعدها الحالة بتتقري. */
        const val HANDOFF_GRACE_MS = 8000L
        const val REQ_CAMERA = 4202
        const val REQ_CAM_PERM = 72
        /** أقصى عرض للصورة قبل القراية: أكبر من كده مش بيزوّد دقة، بيزوّد وقت ورام. */
        const val PHOTO_MAX = 1600
        val CARD = 0xFF1E1F20.toInt()
        val MINE = 0xFF2A2B2D.toInt()
        val TXT = 0xFFE3E3E3.toInt()
        val MUTED = 0xFF9AA0A6.toInt()
        val BAD = 0xFFFFB4AB.toInt()
    }
}
