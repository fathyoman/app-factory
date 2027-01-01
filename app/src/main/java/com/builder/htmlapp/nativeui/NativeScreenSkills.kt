package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.Risk
import com.builder.htmlapp.engine.ToolSkill

/**
 * الشاشة: تقراها، تدوس، وتكتب.
 *
 * فوق خدمة إمكانية الوصول الموجودة ([com.builder.htmlapp.NovaAccessibilityService]) — مفيش خدمة
 * جديدة، ولا قراءة لكلمة سر (الخدمة نفسها بتمنعها).
 *
 * قواعد:
 * - القراءة ([inspect_screen]) مابتغيّرش حاجة، فمابتمرّش من الكارت.
 * - الدوس والكتابة بيغيّروا حاجة على الجهاز، فبيمروا من [PendingActions] وبيتنفّذوا بس لما فا يدوس.
 * - الكتابة بتتأكد بقراءة الحقل تاني بعدها؛ الدوس بيتأكد من إن الشاشة اتغيّرت فعلًا.
 */
object NativeScreenSkills {

    const val ARG_INDEX = "index"
    const val ARG_FIELD = "field"
    const val ARG_VALUE = "value"
    const val ARG_TEXT = "text"
    const val ARG_FIELDS = "fields"

    /** اللي الأداة محتاجاه من خدمة الشاشة. */
    interface Screen {
        fun available(): Boolean

        /** نص الشاشة الحالية، أو null لو الخدمة مش شغالة. */
        fun read(): String?

        /** رقم نسخة الشاشة: بيتغيّر لما الشاشة تتغيّر. */
        fun version(): Long

        fun tap(index: Int, version: Long): Boolean

        /** بيكتب ويرجّع اللي اتقرا من الحقل بعد الكتابة، أو null لو ما قدرش. */
        fun typeInto(field: String, value: String): String?

        fun fields(): String?

        /** بيمرّر الشاشة لتحت. */
        fun scroll(): Boolean

        /** بيرجع لورا. */
        fun back(): Boolean
    }

    fun build(enabled: Boolean, screen: Screen?, now: () -> Long): List<ToolSkill> {
        if (!enabled || screen == null) return emptyList()
        return listOf(
            inspect(screen),
            tapTool(screen, now),
            typeTool(screen, now),
            fillTool(screen, now),
            scrollTool(screen, now),
            backTool(screen, now)
        )
    }

    fun ids(enabled: Boolean, screen: Screen?): List<String> = build(enabled, screen) { 0L }.map { it.id }

    private fun offMessage(): String =
        "خدمة الشاشة مش شغالة. فا لازم يفعّلها بنفسه: إعدادات الجهاز ← إمكانية الوصول ← نوفا ← تشغيل."

    private fun inspect(screen: Screen) = tool(
        "inspect_screen",
        "اقرا اللي على الشاشة دلوقتي كنص مرقّم. مفيش وسايط. القراءة بس، مابتغيّرش حاجة.",
        emptyMap()
    ) { _ ->
        if (!screen.available()) return@tool false to offMessage()
        val text = screen.read()
        if (text.isNullOrBlank()) return@tool true to "الشاشة فاضية أو مفيش تطبيق مفتوح قدامي."
        true to text
    }

    private fun tapTool(screen: Screen, now: () -> Long) = tool(
        "screen_tap",
        "ادوس على عنصر من اللي ظاهر في inspect_screen. الوسيط " + ARG_INDEX + " (رقم العنصر).",
        mapOf(ARG_INDEX to "رقم العنصر")
    ) { args ->
        if (!screen.available()) return@tool false to offMessage()
        val i = args[ARG_INDEX]?.toIntOrNull()
            ?: return@tool false to "رقم العنصر لازم يكون رقم."
        if (i < 1) return@tool false to "الترقيم بيبدأ من ١."
        val version = screen.version()
        val card = PendingActions.create("دوسة على الشاشة", "أدوس على العنصر رقم " + i, now()) {
            val before = screen.version()
            val ok = screen.tap(i, version)
            if (!ok) {
                false to "الخدمة رفضت الدوسة على العنصر رقم " + i + "، فما اعتبرتهاش حصلت."
            } else if (screen.version() == before) {
                /* مفيش تغيير في الشاشة = الدوسة ممكن تكون ماروحتش. بنقولها، مش بنطمّن. */
                true to "دست على العنصر رقم " + i + "، بس الشاشة ماغيّرتش — لو متوقع حاجة تحصل، جرّب تقرا الشاشة تاني."
            } else {
                true to "دست على العنصر رقم " + i + " والشاشة اتغيّرت."
            }
        }
        false to askFor(card, "أدوس على العنصر رقم " + i)
    }

    private fun typeTool(screen: Screen, now: () -> Long) = tool(
        "screen_type",
        "اكتب في حقل على الشاشة. الوسايط: " + ARG_FIELD + " (معرّف الحقل من inspect_screen)، " + ARG_VALUE + ".",
        mapOf(ARG_FIELD to "الحقل", ARG_VALUE to "النص")
    ) { args ->
        if (!screen.available()) return@tool false to offMessage()
        val field = args[ARG_FIELD]?.trim().orEmpty()
        val value = args[ARG_VALUE] ?: ""
        if (value.isBlank()) return@tool false to "مفيش نص أكتبه."
        val card = PendingActions.create("كتابة على الشاشة", "أكتب «" + value + "» في الحقل " + field, now()) {
            val back = screen.typeInto(field, value)
            when {
                back == null -> false to ("مقدرتش أتأكد إن الكتابة حصلت في الحقل " + field + "، فما اعتبرتهاش حصلت.")
                back != value -> false to ("اللي اتقرا من الحقل بعد الكتابة («" + back + "») مش اللي كتبته، فما اعتبرتهاش حصلت.")
                else -> true to ("اتكتب في الحقل " + field + " واتقرا تاني زي ما هو.")
            }
        }
        false to askFor(card, "أكتب «" + value + "» في الحقل " + field)
    }

    /** أسماء الحقول اللي هتتعبى: كل سطر «الحقل=النص». */
    fun parseFields(raw: String): List<Pair<String, String>> =
        raw.split("\n").map { it.trim() }.filter { it.isNotEmpty() }.mapNotNull { line ->
            val i = line.indexOf('=')
            if (i <= 0) null else line.substring(0, i).trim() to line.substring(i + 1).trim()
        }

    private fun fillTool(screen: Screen, now: () -> Long) = tool(
        "screen_fill",
        "املا كذا حقل مرة واحدة. الوسيط " + ARG_FIELDS + ": سطر لكل حقل بالشكل «معرّف الحقل=النص».",
        mapOf(ARG_FIELDS to "الحقول")
    ) { args ->
        if (!screen.available()) return@tool false to offMessage()
        val fields = parseFields(args[ARG_FIELDS].orEmpty())
        if (fields.isEmpty()) return@tool false to "مفيش حقول بالشكل «الحقل=النص»."
        val desc = "أملا " + fields.size + " حقل: " + fields.joinToString("، ") { it.first }
        val card = PendingActions.create("تعبية حقول", desc, now()) {
            /* كل حقل بيتقرا تاني بعد كتابته. أول حقل ما يتأكدش = وقوف فوري،
               والتقرير بيقول أنهي حقل بالظبط — مش «اتعمل» على الكل. */
            val done = ArrayList<String>()
            var failure: String? = null
            for ((field, value) in fields) {
                val back = screen.typeInto(field, value)
                when {
                    back == null -> { failure = "الحقل " + field + " ماقدرتش أتأكد إنه اتكتب."; break }
                    back != value -> { failure = "الحقل " + field + " اتقرا («" + back + "») مش اللي كتبته."; break }
                    else -> done.add(field)
                }
            }
            if (failure != null) {
                false to (failure + " اتكتب قبل كده " + done.size + " حقل واتأكدوا، والباقي مالمسش.")
            } else {
                true to ("اتكتب واتأكد " + done.size + " حقل: " + done.joinToString("، "))
            }
        }
        false to askFor(card, desc)
    }

    private fun scrollTool(screen: Screen, now: () -> Long) = tool(
        "screen_scroll",
        "مرّر الشاشة لتحت. مفيش وسايط.",
        emptyMap()
    ) { _ ->
        if (!screen.available()) return@tool false to offMessage()
        val card = PendingActions.create("تمرير", "أنزّل الشاشة لتحت", now()) {
            if (screen.scroll()) true to "اتمرّرت الشاشة لتحت."
            else false to "الخدمة رفضت التمرير، فما اعتبرتهوش حصل."
        }
        false to askFor(card, "أنزّل الشاشة لتحت")
    }

    private fun backTool(screen: Screen, now: () -> Long) = tool(
        "screen_back",
        "ارجع خطوة لورا في التطبيق اللي قدامي. مفيش وسايط.",
        emptyMap()
    ) { _ ->
        if (!screen.available()) return@tool false to offMessage()
        val card = PendingActions.create("رجوع", "أرجع خطوة لورا", now()) {
            if (screen.back()) true to "رجعت خطوة لورا."
            else false to "الخدمة رفضت الرجوع، فما اعتبرتهوش حصل."
        }
        false to askFor(card, "أرجع خطوة لورا")
    }

    private fun askFor(card: PendingActions.Card, desc: String): String =
        "مستني موافقتك: " + desc + ".\nالكارت جاهز — دوس «" + card.approveLabel +
            "» وأنا أنفّذ، أو «" + card.cancelLabel + "» وأنا ألغي."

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
        override fun execute(args: Map<String, String>): Pair<Boolean, String> {
            for (k in required.keys) {
                if ((args[k] ?: "").isBlank()) return false to "ناقص وسيط: " + k + "."
            }
            return try {
                run(args)
            } catch (t: Throwable) {
                false to "الأداة وقعت قبل ما تخلص."
            }
        }
    }
}
