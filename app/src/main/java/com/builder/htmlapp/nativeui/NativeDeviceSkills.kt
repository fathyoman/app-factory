package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.Risk
import com.builder.htmlapp.engine.ToolSkill

/**
 * أدوات الجهاز اللي مابتطلبش أي إذن: نسخ، مشاركة، تنبيه قصير، وفحص الشبكة.
 *
 * كلها بتمر من [Ui] — واجهة صغيرة الشات بيوصّلها بأندرويد، والتست بيوصّلها بمحاكاة.
 * والقاعدة نفسها: مفيش «تم» من غير دليل. النسخ بيرجّع نجاح بس لو النظام قبله، والتنبيه
 * بيرجّع نجاح بس لو اتعرض.
 */
object NativeDeviceSkills {

    const val ARG_TEXT = "text"
    const val ARG_MSG = "message"

    /** اللي الأداة محتاجاه من الشاشة/النظام. */
    interface Ui {
        /** بيرجّع true بس لو النظام قبل النص في الحافظة. */
        fun copy(text: String): Boolean

        /** بيرجّع true بس لو شاشة المشاركة اتفتحت. */
        fun share(text: String): Boolean

        /** بيرجّع true بس لو التنبيه القصير اتعرض. */
        fun toast(text: String): Boolean

        /** true/false من النظام، أو null لو مش قادر يعرف. */
        fun online(): Boolean?
    }

    fun ids(enabled: Boolean, ui: Ui?): List<String> = build(enabled, ui).map { it.id }

    fun build(enabled: Boolean, ui: Ui?): List<ToolSkill> {
        if (!enabled || ui == null) return emptyList()
        return listOf(copyTool(ui), shareTool(ui), toastTool(ui), netTool(ui))
    }

    private fun copyTool(ui: Ui) = tool(
        "copy_text",
        "انسخ نص للحافظة. الوسيط " + ARG_TEXT + ".",
        mapOf(ARG_TEXT to "النص")
    ) { args ->
        val text = args[ARG_TEXT] ?: ""
        if (text.isBlank()) return@tool false to "مفيش نص أنسخه."
        if (ui.copy(text)) true to "اتنسخ (" + text.length + " حرف)."
        else false to "النظام رفض النسخ، فما اعتبرتوش حصل."
    }

    private fun shareTool(ui: Ui) = tool(
        "share_text",
        "شارك نص مع تطبيق تاني. الوسيط " + ARG_TEXT + ".",
        mapOf(ARG_TEXT to "النص")
    ) { args ->
        val text = args[ARG_TEXT] ?: ""
        if (text.isBlank()) return@tool false to "مفيش نص أشاركه."
        if (ui.share(text)) true to "فتحت شاشة المشاركة."
        else false to "مقدرتش أفتح شاشة المشاركة."
    }

    private fun toastTool(ui: Ui) = tool(
        "toast",
        "نبّه المستخدم برسالة قصيرة على الشاشة. الوسيط " + ARG_MSG + ".",
        mapOf(ARG_MSG to "الرسالة")
    ) { args ->
        val m = args[ARG_MSG] ?: ""
        if (m.isBlank()) return@tool false to "مفيش رسالة أقولها."
        if (ui.toast(m)) true to "اتعرض التنبيه."
        else false to "مقدرتش أعرض التنبيه."
    }

    private fun netTool(ui: Ui) = tool(
        "net_check",
        "هل الموبايل عليه نت دلوقتي؟ مفيش وسايط.",
        emptyMap()
    ) { _ ->
        when (ui.online()) {
            true -> true to "فيه نت."
            false -> true to "مفيش نت دلوقتي."
            /* «مش عارف» بتتقال، مش بتتحول لـ«فيه نت». */
            null -> false to "مش قادر أتأكد من الشبكة، فمش هأدّعي إن فيه نت."
        }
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
