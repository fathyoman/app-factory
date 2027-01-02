package com.builder.htmlapp.nativeui

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.builder.htmlapp.engine.Persona

/**
 * الشاشة الأصلية الواحدة: هي اللي بتملك الهيدر وبتحوّل بين الشاشات.
 *
 * ليه نشاط واحد مش نشاط لكل شاشة: يوم ما الصفحة تتشال، نوفا لازم تبقى تطبيق واحد بشريط واحد
 * ومسار رجوع واحد. كل شاشة هنا بتقدّم `view` وبتستقبل `resume/pause/destroy` بس، فإضافة شاشة
 * جديدة أو شيل الـWebView مش بيلمس أي حاجة تانية.
 *
 * المفتاح لسه مقفول: الشاشة دي مابتفتحش غير لما MainActivity تفتحه.
 */
class NativeShellActivity : Activity() {

    /** اللي أي شاشة محتاجة من الشل: تتنقّل، أو ترجع للصفحة القديمة. */
    interface Host {
        fun openChat()
        fun openSettings()
        fun openStatus()
        fun openLibrary()
        fun openBrain()
        fun openMemory()
        fun openSkills()
        /** عنوان الهيدر: الشاشة اللي بتغيّر عنوانها (المكتبة وانت جوه كتاب) بتقوله للشل. */
        fun setTitle(title: String)
        /** true = الكلام المحفوظ اتمسح فعلًا. الشاشة اللي بتنادي بتقول الحقيقة دي، مش وعد. */
        fun newChat(): Boolean
        fun leaveToWeb()
    }

    /**
     * شاشة واحدة. [resume]/[pause] بتتنادى لما الشاشة تكون هي المعروضة والActivity في المقدمة،
     * و[destroy] مرة واحدة عند خروج النشاط. مفيش شاشة بتاخد المايك وهي مش معروضة.
     */
    interface Screen {
        val view: View
        val title: String
        fun resume() {}
        fun pause() {}
        fun destroy() {}
        /**
         * زر الرجوع. true معناها إن الشاشة اتعاملت معاه (المكتبة: من كتاب للقايمة)،
         * وfalse معناها سيبها للشل.
         */
        fun onBack(): Boolean = false
        /**
         * نتيجة نشاط تاني (اختيار ملف، كاميرا). true معناها إن الشاشة دي اللي طلبتها
         * وهي اللي هتتعامل مع النتيجة.
         */
        fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?): Boolean = false
        /** true معناها إن الشاشة دي هي اللي طلبت الإذن ومعالجته. */
        fun onPermissionResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray): Boolean = false
    }

    private lateinit var content: FrameLayout
    private lateinit var titleView: TextView
    private lateinit var chatBtn: Button
    private lateinit var settingsBtn: Button
    private lateinit var statusBtn: Button
    private lateinit var packsBtn: Button
    private lateinit var libraryBtn: Button
    private lateinit var brainBtn: Button
    private lateinit var memoryBtn: Button
    private lateinit var skillsBtn: Button
    private var chat: ChatScreen? = null
    private var settings: SettingsScreen? = null
    private var status: StatusScreen? = null
    private var packs: PacksScreen? = null
    private var library: LibraryScreen? = null
    private var brain: BrainScreen? = null
    private var memory: MemoryScreen? = null
    private var skills: SkillsScreen? = null
    private var current: Screen? = null
    private var resumed = false

    private val host = object : Host {
        override fun openChat() = showChat()
        override fun openSettings() = showSettings()
        override fun openStatus() = showStatus()
        override fun openLibrary() = showLibrary()
        override fun openBrain() = showBrain()
        override fun openMemory() = showMemory()
        override fun openSkills() = showSkills()
        override fun setTitle(title: String) {
            titleView.text = title
        }
        override fun newChat(): Boolean {
            val s = chat ?: ChatScreen(this@NativeShellActivity, this).also { chat = it }
            return s.reset()
        }
        override fun leaveToWeb() {
            /* للصفحة القديمة صراحةً: المفتاح مايتغيّرش، والصفحة بتفتح بغض النظر عنه. */
            try {
                val cls = Class.forName("com.builder.htmlapp.MainActivity")
                startActivity(android.content.Intent(this@NativeShellActivity, cls).putExtra("force_web", true))
            } catch (_: Throwable) {}
            finish()
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        /* الشل ممكن يتفتح من أيقونته مباشرةً، من غير MainActivity. من غير السطر ده الشخصية
           بترجع القيم الافتراضية بدل `assets/persona.json`. */
        try { Persona.attach(applicationContext) } catch (_: Throwable) {}
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(BG)
        root.layoutDirection = View.LAYOUT_DIRECTION_RTL

        /* التابات بقت أكتر من اللي ياخدهم سطر على تليفون: بقت شريط بيتزحلق بدل ما تتقص.
           الشات/الإعدادات/الحالة/الحزم/المكتبة/المخ/الذاكرة/الواجهة القديمة — كلهم موجودين. */
        val header = LinearLayout(this)
        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.setPadding(dp(12), dp(8), dp(12), dp(8))

        titleView = TextView(this)
        titleView.setTextColor(TXT)
        titleView.textSize = 18f
        titleView.setTypeface(titleView.typeface, Typeface.BOLD)
        header.addView(titleView)

        val tabs = LinearLayout(this)
        tabs.orientation = LinearLayout.HORIZONTAL
        val tabScroll = android.widget.HorizontalScrollView(this)
        tabScroll.isHorizontalScrollBarEnabled = false
        tabScroll.addView(tabs, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        chatBtn = Button(this)
        chatBtn.text = "الشات"
        chatBtn.textSize = 12f
        chatBtn.setOnClickListener { showChat() }
        tabs.addView(chatBtn)

        settingsBtn = Button(this)
        settingsBtn.text = "الإعدادات"
        settingsBtn.textSize = 12f
        settingsBtn.setOnClickListener { showSettings() }
        tabs.addView(settingsBtn)

        statusBtn = Button(this)
        statusBtn.text = "الحالة"
        statusBtn.textSize = 12f
        statusBtn.setOnClickListener { showStatus() }
        tabs.addView(statusBtn)

        packsBtn = Button(this)
        packsBtn.text = "الحزم"
        packsBtn.textSize = 12f
        packsBtn.setOnClickListener { showPacks() }
        tabs.addView(packsBtn)

        libraryBtn = Button(this)
        libraryBtn.text = "المكتبة"
        libraryBtn.textSize = 12f
        libraryBtn.setOnClickListener { showLibrary() }
        tabs.addView(libraryBtn)

        brainBtn = Button(this)
        brainBtn.text = "المخ"
        brainBtn.textSize = 12f
        brainBtn.setOnClickListener { showBrain() }
        tabs.addView(brainBtn)

        memoryBtn = Button(this)
        memoryBtn.text = "الذاكرة"
        memoryBtn.textSize = 12f
        memoryBtn.setOnClickListener { showMemory() }
        tabs.addView(memoryBtn)

        skillsBtn = Button(this)
        skillsBtn.text = "المهارات"
        skillsBtn.textSize = 12f
        skillsBtn.setOnClickListener { showSkills() }
        tabs.addView(skillsBtn)

        val old = Button(this)
        old.text = "الواجهة القديمة"
        old.textSize = 11f
        old.setOnClickListener { host.leaveToWeb() }
        tabs.addView(old)
        root.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(tabScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        content = FrameLayout(this)
        root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        /* نقل مفاتيح المهارات من الصفحة من غير أي خطوة على فا: WebView ١×١ مش باين، وبيتقفل
           أول ما الخزن يقول إن النسخ تم. لو فشل، الشات بيقول الطريق الاحتياطي. */
        try { SkillsHandoff(this).runIfNeeded() } catch (_: Throwable) {}
        showChat()
        handleIncoming(intent)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncoming(intent)
    }

    /**
     * الشير وquicktalk بيوصلوا هنا لما الشل هو اللي بيفتح. قبل كده كانوا بيروحوا لمسار الصفحة
     * اللي مابيتنفذش والشل شغال، فكانوا بيضيعوا بصمت.
     */
    private fun handleIncoming(intent: Intent?) {
        if (intent == null) return
        val talk = intent.getBooleanExtra("quicktalk", false)
        val shared = if (Intent.ACTION_SEND == intent.action) intent.getStringExtra(Intent.EXTRA_TEXT) else null
        if (!talk && shared.isNullOrBlank()) return
        val s = chat ?: ChatScreen(this, host).also { chat = it }
        show(s)
        s.applyIncoming(shared, talk)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        current?.resume()
    }

    override fun onPause() {
        resumed = false
        current?.pause()
        super.onPause()
    }

    override fun onDestroy() {
        chat?.destroy()
        settings?.destroy()
        status?.destroy()
        packs?.destroy()
        library?.destroy()
        brain?.destroy()
        memory?.destroy()
        skills?.destroy()
        chat = null
        settings = null
        status = null
        packs = null
        library = null
        brain = null
        memory = null
        skills = null
        current = null
        super.onDestroy()
    }

    /**
     * زر الرجوع: من الإعدادات أو الحالة بيرجع للشات، ومن الشات بيقفل التطبيق زي أي تطبيق.
     * قبل كده ما كانش فيه معالجة خالص، فالرجوع من الإعدادات كان بيقفل نوفا.
     */
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        val cur = current
        if (cur != null && cur.onBack()) return
        if (cur != null && cur !== chat) {
            showChat()
            return
        }
        super.onBackPressed()
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        current?.onActivityResult(requestCode, resultCode, data)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        current?.onPermissionResult(requestCode, permissions, grantResults)
    }

    private fun showChat() {
        val s = chat ?: ChatScreen(this, host).also { chat = it }
        show(s)
    }

    private fun showSettings() {
        val s = settings ?: SettingsScreen(this, host).also { settings = it }
        show(s)
    }

    private fun showStatus() {
        val s = status ?: StatusScreen(this, host).also { status = it }
        show(s)
    }

    private fun showLibrary() {
        val s = library ?: LibraryScreen(this, host).also { library = it }
        show(s)
    }

    private fun showBrain() {
        val s = brain ?: BrainScreen(this, host).also { brain = it }
        show(s)
    }

    private fun showMemory() {
        val s = memory ?: MemoryScreen(this, host).also { memory = it }
        show(s)
    }

    private fun showSkills() {
        val s = skills ?: SkillsScreen(this, host).also { skills = it }
        show(s)
    }

    private fun showPacks() {
        val s = packs ?: PacksScreen(this).also { packs = it }
        show(s)
    }

    /**
     * التحويل بين الشاشات. مفيش زر بيتقفل خالص: قبل كده الدوسة التانية على نفس التاب كانت بتعمل
     * `active.isEnabled = false` وتخرج، والفرع التاني مكانش بيرجّع `packsBtn` — فزر «الحزم» كان
     * بيفضل مقفول بعد أول دوسة. دلوقتي كل زر بيتظبط من مكان واحد حسب الشاشة المعروضة.
     */
    private fun show(next: Screen) {
        if (current === next) return
        current?.pause()
        content.removeAllViews()
        current = next
        content.addView(next.view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        titleView.text = next.title
        chatBtn.isEnabled = next !== chat
        settingsBtn.isEnabled = next !== settings
        statusBtn.isEnabled = next !== status
        packsBtn.isEnabled = next !== packs
        libraryBtn.isEnabled = next !== library
        brainBtn.isEnabled = next !== brain
        memoryBtn.isEnabled = next !== memory
        skillsBtn.isEnabled = next !== skills
        if (resumed) next.resume()
    }

    private fun dp(v: Int): Int = Math.round(v * resources.displayMetrics.density)

    private companion object {
        val BG = 0xFF0B1020.toInt()
        val TXT = 0xFFE3E3E3.toInt()
    }
}
