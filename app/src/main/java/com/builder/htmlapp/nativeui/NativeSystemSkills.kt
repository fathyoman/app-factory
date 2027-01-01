package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.Risk
import com.builder.htmlapp.engine.ToolSkill

/**
 * أدوات نظام بسيطة: مستوى الصوت، وفتح لينك.
 *
 * - [set_volume]: بيتأكد **بقراءة** مستوى الصوت بعد الكتابة، مش بنيّة الأمر. لو المستوى اللي
 *   اتقرا مش اللي طلبناه، بيقول المستوى الحقيقي بدل ما يقول «اتظبط».
 * - [open_link]: بس `http` و`https`. أي مخطّط تاني (`intent:`، `file:`، `content:`) بيترفض،
 *   لأن اللينكات دي بتفتح حاجات جوه التطبيقات مش صفحات.
 *
 * الاتنين بيغيّروا حاجة على الجهاز، فبيمروا من الكارت.
 */
object NativeSystemSkills {

    const val ARG_LEVEL = "level"
    const val ARG_URL = "url"

    /** اللي الأدوات محتاجاه من النظام. */
    interface Sys {
        /** مستوى الصوت الحالي، أو null لو مش قادر أقراه. */
        fun volume(): Int?

        /** أعلى مستوى، أو null. */
        fun maxVolume(): Int?

        /** بيحاول يظبط المستوى ويرجّع اللي اتقرا بعده (أو null). */
        fun setVolume(level: Int): Int?

        /** true لو النظام فتح اللينك. */
        fun openLink(url: String): Boolean
    }

    fun build(enabled: Boolean, sys: Sys?, now: () -> Long): List<ToolSkill> {
        if (!enabled || sys == null) return emptyList()
        return listOf(volumeTool(sys, now), linkTool(sys, now))
    }

    fun ids(enabled: Boolean, sys: Sys?): List<String> = build(enabled, sys) { 0L }.map { it.id }

    /** اللينكات المسموحة بس. */
    fun safeUrl(raw: String?): String? {
        val u = raw?.trim().orEmpty()
        if (u.isEmpty()) return null
        val low = u.lowercase()
        if (!low.startsWith("http://") && !low.startsWith("https://")) return null
        if (u.length > 2000) return null
        if (u.contains(' ') || u.contains('\n')) return null
        return u
    }

    private fun volumeTool(sys: Sys, now: () -> Long) = tool(
        "set_volume",
        "اظبط مستوى صوت الميديا. الوسيط " + ARG_LEVEL + ": رقم من ٠ لأعلى مستوى.",
        mapOf(ARG_LEVEL to "المستوى")
    ) { args ->
        val asked = args[ARG_LEVEL]?.trim()?.toIntOrNull()
            ?: return@tool false to "محتاج مستوى الصوت كرقم."
        val max = sys.maxVolume() ?: return@tool false to "مش قادر أقرا أعلى مستوى صوت، فما غيرتش حاجة."
        if (asked < 0) return@tool false to "المستوى ما ينفعش يكون أقل من صفر."
        val target = if (asked > max) max else asked
        val note = if (target != asked) " (أعلى حاجة " + max + ")" else ""
        val card = PendingActions.create("مستوى الصوت", "أخلي الصوت " + target + " من " + max + note, now()) {
            val after = sys.setVolume(target)
            when {
                after == null -> false to "مقدرتش أقرا مستوى الصوت بعد التغيير، فما اعتبرتهوش حصل."
                after != target -> false to ("المستوى اللي اتقرا بعد التغيير " + after + " مش " + target +
                    "، فما اعتبرتهوش حصل.")
                else -> true to ("الصوت بقى " + after + " من " + max + " (اتقرا بعد التغيير).")
            }
        }
        false to ("مستني موافقتك: أخلي الصوت " + target + " من " + max + note + ".\n" +
            "دوس «" + card.approveLabel + "» وأنا أنفّذ، أو «" + card.cancelLabel + "» وأنا ألغي.")
    }

    private fun linkTool(sys: Sys, now: () -> Long) = tool(
        "open_link",
        "افتح لينك http/https في المتصفح. الوسيط " + ARG_URL + ".",
        mapOf(ARG_URL to "اللينك")
    ) { args ->
        val url = safeUrl(args[ARG_URL])
            ?: return@tool false to "اللينك لازم يبدأ بـhttp أو https، ومن غير مسافات."
        val card = PendingActions.create("فتح لينك", "أفتح " + url, now()) {
            if (sys.openLink(url)) true to ("فتحت اللينك في المتصفح: " + url)
            else false to "مفيش تطبيق فتح اللينك ده، فما اتفتحش."
        }
        false to ("مستني موافقتك: أفتح " + url + ".\n" +
            "دوس «" + card.approveLabel + "» وأنا أنفّذ، أو «" + card.cancelLabel + "» وأنا ألغي.")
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
