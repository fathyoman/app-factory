package com.builder.htmlapp.nativeui

import android.content.Context

/**
 * تشغيل [ScreenTask] على الموبايل: الحلقة بتشتغل في الخلفية على خيط لوحده،
 * والتقرير بيتحفظ وبيروح للشات.
 *
 * ليه في الخلفية: الموافقة على الكارت بتحصل على خيط الواجهة، ومهمة بتاخد لحد ٩٠ ثانية
 * مينفعش تجمّد الشاشة.
 */
object ScreenTaskRunner : NativeTaskSkills.Tasks {

    /** اللي بيستقبل التقرير (شاشة الشات بتحطها). */
    @Volatile
    var onReport: ((String) -> Unit)? = null

    private const val PREFS = "nova_screen_task"
    private const val KEY_LAST = "last_report"
    private const val KEY_ACTIVE_GOAL = "active_goal"
    private const val KEY_ACTIVE_PROGRESS = "active_progress"

    /** السياق بيدخل من الشات مرة واحدة عند الفتح. */
    @Volatile private var app: Context? = null

    fun attach(ctx: Context) {
        app = ctx.applicationContext
        /* لو العملية السابقة اتقفلت أثناء مهمة، ما نكمّلاش على شاشة مجهولة بعد إعادة التشغيل.
           بنسجل انقطاعًا صريحًا بدل ما نسيب تقريرًا قديمًا يوحي إن المهمة الجديدة خلصت. */
        synchronized(lifecycleLock) {
            if (!running) {
                val prefs = app?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                val interruptedGoal = prefs?.getString(KEY_ACTIVE_GOAL, null)
                if (!interruptedGoal.isNullOrBlank()) {
                    val progress = prefs.getString(KEY_ACTIVE_PROGRESS, "").orEmpty()
                    val report = buildString {
                        append("مهمة: ").append(interruptedGoal)
                        append("\nانقطعت: التطبيق اتقفل أو النظام أوقفه قبل ما المهمة تكمّل.")
                        if (progress.isNotBlank()) append("\nآخر خطوات محفوظة:\n").append(progress)
                        append("\nماكملتش تلقائيًا حفاظًا على سلامة التنفيذ؛ ابدأها من جديد لو لسه محتاجها.")
                    }
                    lastReport = report
                    prefs.edit().putString(KEY_LAST, report).remove(KEY_ACTIVE_GOAL).remove(KEY_ACTIVE_PROGRESS).commit()
                }
            }
        }
    }

    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "nova-screen-task").apply { isDaemon = true }
    }

    @Volatile private var running = false
    /** توحيد بدء المهمة وطلب إيقافها؛ يمنع سباق الضغط على «ابدأ» و«وقّف». */
    private val lifecycleLock = Any()

    /** فا داس «وقّف»: الحلقة بتقراها في أول الخطوة اللي بعدها، مش في نص الخطوة. */
    @Volatile private var stopRequested = false
    @Volatile private var lastReport: String? = null

    private fun screen(): AndroidScreen = AndroidScreen()

    override fun available(): Boolean = try { screen().available() } catch (t: Throwable) { false }

    override fun busy(): Boolean = running

    /** وقف بين خطوتين. بترجّع اللي فا بيشوفه على طول. */
    override fun stop(): String {
        val requested = synchronized(lifecycleLock) {
            if (!running) false else {
                stopRequested = true
                true
            }
        }
        if (!requested) return "مفيش مهمة شغالة دلوقت."
        return "تمام، هوقف قبل الخطوة اللي بعدها. لو أنا في نص خطوة دلوقت هخلّصها الأول، " +
            "والتقرير هيقول «" + ScreenTask.STOPPED_BY_USER + "»."
    }

    override fun last(): String? = lastReport ?: readPref()

    private fun readPref(): String? {
        return try {
            val ctx = app ?: return null
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LAST, null)
        } catch (t: Throwable) {
            null
        }
    }

    private fun savePref(text: String) {
        try {
            val ctx = app ?: return
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_LAST, text).apply()
        } catch (t: Throwable) {
            /* الحفظ في الملف مش شرط: التقرير بيتبعت للشات برضه، ومابنطمّنش على حاجة ماحصلتش. */
        }
    }

    /** علامة متزامنة قبل تشغيل العامل؛ تُستخدم لاكتشاف الانقطاع بعد قتل العملية. */
    private fun saveActiveGoal(goal: String): Boolean {
        return try {
            val ctx = app ?: return false
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_ACTIVE_GOAL, goal).putString(KEY_ACTIVE_PROGRESS, "").commit()
        } catch (t: Throwable) {
            false
        }
    }

    /** حفظ ملخص خطوة من غير نص الشاشة أو محتوى الحقول. */
    private fun saveProgress(line: ScreenTask.Line) {
        try {
            val ctx = app ?: return
            val action = if (line.did.startsWith("كتابة في")) "كتابة" else line.did
            val entry = line.n.toString() + ". " + action + " — " + line.verified
            val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val old = prefs.getString(KEY_ACTIVE_PROGRESS, "").orEmpty()
            val next = (old.lineSequence().filter { it.isNotBlank() } + entry).toList().takeLast(ScreenTask.MAX_STEPS).joinToString("\n")
            prefs.edit().putString(KEY_ACTIVE_PROGRESS, next).commit()
        } catch (t: Throwable) { }
    }

    /** حفظ التقرير النهائي ومسح علامة التشغيل في معاملة تفضيلات واحدة. */
    private fun saveCompletion(text: String) {
        try {
            val ctx = app ?: return
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_LAST, text)
                .remove(KEY_ACTIVE_GOAL)
                .remove(KEY_ACTIVE_PROGRESS)
                .commit()
        } catch (t: Throwable) { }
    }

    private fun clearActiveGoal() {
        try {
            val ctx = app ?: return
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_ACTIVE_GOAL).remove(KEY_ACTIVE_PROGRESS).apply()
        } catch (t: Throwable) { }
    }

    /**
     * بتبدأ المهمة في الخلفية. [generate] هو نفس مولّد الموديل اللي الشات بيستخدمه.
     * بترجّع اللي فا بيشوفه على طول — مش التقرير.
     */
    fun startWith(goal: String, generate: (String) -> String): String {
        val accepted = synchronized(lifecycleLock) {
            if (running) false else {
                /* تصفير الوقف وإعلان التشغيل عملية واحدة؛ طلب الوقف اللاحق لا يضيع. */
                stopRequested = false
                running = true
                true
            }
        }
        if (!accepted) return "فيه مهمة شغالة بالفعل — استنى لما تخلص."
        val recoveryMarkerSaved = saveActiveGoal(goal)
        try {
            val host = AndroidHost(screen())
            worker.execute {
                try {
                    val outcome = try {
                        ScreenTask.run(
                            goal = goal,
                            host = host,
                            plan = { seen, history -> generate(prompt(goal, seen, history)) },
                            cancelled = { stopRequested },
                            onProgress = { line -> saveProgress(line) }
                        )
                    } catch (t: Throwable) {
                        ScreenTask.Outcome(
                            goal = goal,
                            done = false,
                            stoppedBy = "الحلقة وقعت قبل ما تخلص (" + (t.message ?: t.javaClass.simpleName) + ")",
                            lines = emptyList(),
                            modelClaimedDone = false,
                            elapsedMs = 0L
                        )
                    }
                    val text = try { ScreenTask.report(outcome) } catch (t: Throwable) { "خلصت المهمة، والتقرير ماقدرتش أبنيه." }
                    lastReport = text
                    saveCompletion(text)
                    try { onReport?.invoke(text) } catch (t: Throwable) { }
                } finally {
                    synchronized(lifecycleLock) { running = false }
                }
            }
        } catch (t: Throwable) {
            clearActiveGoal()
            synchronized(lifecycleLock) { running = false }
            return "ماقدرتش أبدأ المهمة: " + (t.message ?: t.javaClass.simpleName)
        }
        return "بدأت المهمة على الشاشة: " + goal + "\nهشتغل لحد " + ScreenTask.MAX_STEPS +
            " خطوة أو " + (ScreenTask.MAX_MS / 1000) + " ثانية، وهوقف لو ظهرت أي شاشة خطر. " +
            "التقرير هيجيلك هنا لما أخلص." +
            if (recoveryMarkerSaved) "" else "\nتنبيه: تعذر حفظ علامة استرداد المهمة؛ التقرير سيظل يُحفظ عند اكتمالها."
    }

    /** برومبت الخطوة الواحدة: صيغة مغلقة، مفيش كلام حر. */
    fun prompt(goal: String, seen: String, history: List<String>): String {
        val sb = StringBuilder()
        sb.append("أنت بتنفّذ مهمة على شاشة أندرويد. الهدف: ").append(goal).append("\n\n")
        sb.append("اللي على الشاشة دلوقت (مرقّم):\n").append(seen).append("\n\n")
        if (history.isNotEmpty()) {
            sb.append("اللي عملته قبل كده:\n")
            for (h in history) sb.append("- ").append(h).append("\n")
            sb.append("\n")
        }
        sb.append("رد بسطر واحد من دول بالظبط، من غير أي كلام تاني:\n")
        sb.append("TAP رقم        — تدوس على عنصر من اللي فوق\n")
        sb.append("TYPE معرّف الحقل|النص — تكتب في حقل\n")
        sb.append("SCROLL         — تنزّل الشاشة\n")
        sb.append("BACK           — ترجع لورا\n")
        sb.append("DONE           — الهدف اتحقق\n")
        sb.append("STOP السبب     — مستحيل أكمل، والسبب بالعربي\n")
        return sb.toString()
    }

    /** [ScreenTask.Host] فوق خدمة الشاشة. */
    private class AndroidHost(private val s: AndroidScreen) : ScreenTask.Host {
        override fun ownApp(): Boolean = s.ownAppInFront()
        override fun pause(ms: Long) { try { Thread.sleep(ms) } catch (e: InterruptedException) { } }
        override fun read(): String? = s.read()
        override fun version(): Long = s.version()
        override fun tap(index: Int, version: Long): Boolean = s.tap(index, version)
        override fun type(field: String, value: String): String? = s.typeInto(field, value)
        override fun scroll(): Boolean = s.scroll()
        override fun back(): Boolean = s.back()
        override fun now(): Long = System.currentTimeMillis()
    }

    /* ---- NativeTaskSkills.Tasks ---- */

    override fun start(goal: String): String = startWith(goal) { p ->
        val ctx = app ?: throw IllegalStateException("مفيش سياق للتطبيق")
        NativeAgent.generateForScreenTask(ctx, p)
    }
}
