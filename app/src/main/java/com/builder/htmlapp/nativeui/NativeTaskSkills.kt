package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.Risk
import com.builder.htmlapp.engine.ToolSkill

/**
 * أدوات المهمة الكاملة على الشاشة: [screen_task] و[task_report].
 *
 * الموافقة مرة واحدة على **الهدف** مش على كل خطوة: الكارت بيقول فا الهدف والسقفين
 * (١٢ خطوة / ٩٠ ثانية) وإن الحلقة بتوقف فورًا على شاشة صلاحيات أو باسورد أو دفع أو حذف أو إرسال.
 * بعد الموافقة الحلقة بتشتغل في الخلفية ([ScreenTaskRunner])، والتقرير بيوصل الشات،
 * و[task_report] بيرجّع آخر تقرير في أي وقت.
 *
 * الملف ده من غير أندرويد بقصد: كل الكلام والحالات بتتقاس على الكمبيوتر.
 */
object NativeTaskSkills {

    const val ARG_GOAL = "goal"

    /** اللي الأدوات محتاجاه من الحلقة الحقيقية. */
    interface Tasks {
        /** خدمة الشاشة شغالة؟ */
        fun available(): Boolean

        /** فيه مهمة شغالة دلوقت؟ */
        fun busy(): Boolean

        /** بتبدأ المهمة في الخلفية وبترجّع اللي فا يشوفه على طول. */
        fun start(goal: String): String

        /** بتوقف المهمة اللي شغالة بين خطوتين، وبترجّع اللي فا بيشوفه. */
        fun stop(): String

        /** آخر تقرير محفوظ، أو null لو مفيش. */
        fun last(): String?
    }

    fun build(enabled: Boolean, tasks: Tasks?, now: () -> Long): List<ToolSkill> {
        if (!enabled || tasks == null) return emptyList()
        return listOf(screenTask(tasks, now, "screen_task"), screenTask(tasks, now, "phone_task"), stopTask(tasks), report(tasks))
    }

    fun ids(enabled: Boolean, tasks: Tasks?): List<String> =
        build(enabled, tasks) { 0L }.map { it.id }

    private fun offMessage(): String =
        "خدمة الشاشة مش شغالة. فا لازم يفعّلها بنفسه: إعدادات الجهاز ← إمكانية الوصول ← نوفا ← تشغيل."

    /** اللي فا بيقراه في الكارت قبل ما يدوس «أيوه». */
    fun cardBody(goal: String): String =
        "الهدف: " + goal + "\n" +
            "هقرا الشاشة وأنفّذ خطوة خطوة، وبحد أقصى " + ScreenTask.MAX_STEPS + " خطوة و" +
            (ScreenTask.MAX_MS / 1000) + " ثانية.\n" +
            "هوقف فورًا من غير ما ألمس حاجة لو ظهرت شاشة فيها: طلب صلاحية · طلب باسورد · دفع أو شراء · " +
            "بنك أو دفع · حذف · إرسال لحد. والتقرير هيقول السبب بالحرف."

    private fun screenTask(tasks: Tasks, now: () -> Long, id: String) = tool(
        id,
        "نفّذ هدف على الشاشة اللي قدامي خطوة خطوة (اقرا ← قرر ← نفّذ ← اتأكد). " +
            "الوسيط " + ARG_GOAL + ": الهدف بجملة واحدة. بيوقف لوحده على أي شاشة خطر، والتقرير بيقول السبب.",
        mapOf(ARG_GOAL to "الهدف")
    ) { args ->
        if (!tasks.available()) return@tool false to offMessage()
        val goal = args[ARG_GOAL]?.trim().orEmpty()
        if (goal.isEmpty()) return@tool false to "محتاج الهدف بجملة واحدة."
        if (tasks.busy()) {
            return@tool false to "فيه مهمة شغالة بالفعل. استنى لما تخلص، أو اطلب التقرير بـtask_report."
        }
        val card = PendingActions.create("مهمة على الشاشة", cardBody(goal), now()) {
            val started = tasks.start(goal)
            true to started
        }
        false to ("مستني موافقتك على مهمة على الشاشة.\n" + cardBody(goal) +
            "\nدوس «" + card.approveLabel + "» وأنا أبدأ، أو «" + card.cancelLabel + "» وأنا ألغي.")
    }

    /**
     * الوقف مش تغيير على الجهاز — ده إيقاف لشغل شغال، فمفيش كارت.
     * والوقف بيحصل بين خطوتين: الخطوة اللي في نصها بتكمّل، وبعدها بنقف.
     */
    private fun stopTask(tasks: Tasks) = tool(
        "task_stop",
        "وقّف المهمة اللي على الشاشة. مفيش وسايط. الوقف بيحصل قبل الخطوة اللي بعدها، " +
            "والتقرير بيقول «" + ScreenTask.STOPPED_BY_USER + "».",
        emptyMap()
    ) { _ ->
        true to tasks.stop()
    }

    private fun report(tasks: Tasks) = tool(
        "task_report",
        "آخر تقرير لمهمة على الشاشة: كل خطوة، وفين وقفت وليه بالحرف. مفيش وسايط.",
        emptyMap()
    ) { _ ->
        val last = tasks.last()
        if (last.isNullOrBlank()) true to "مافيش تقرير لسه — مفيش مهمة على الشاشة اشتغلت."
        else true to last
    }

    private fun tool(
        id: String,
        description: String,
        required: Map<String, String>,
        run: (Map<String, String>) -> Pair<Boolean, String>
    ): ToolSkill = object : ToolSkill {
        override val id: String get() = id
        override val description: String
            get() = if (required.isEmpty()) description
            else description + " الوسايط المطلوبة: " + required.keys.joinToString(", ") + "."
        override fun risk(args: Map<String, String>): Risk = Risk.SAFE
        override fun execute(args: Map<String, String>): Pair<Boolean, String> = run(args)
    }
}
