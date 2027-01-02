package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.Risk
import com.builder.htmlapp.engine.ToolSkill

/** Agent-private memory tools; they cannot read or write the user's general notes table. */
object AgentMemorySkills {
    const val SAVE = "agent_memory_save"
    const val RECALL = "agent_memory_recall"
    val IDS = setOf(SAVE, RECALL)
    val descriptions = mapOf(
        SAVE to "حفظ خلاصة موثوقة في ذاكرة الوكيل الخاصة",
        RECALL to "استرجاع معلومات الوكيل المحفوظة سابقًا"
    )

    fun build(factory: AgentFactoryCore, agentId: Long, runId: Long): List<ToolSkill> = listOf(
        tool(SAVE, "احفظ خلاصة مفيدة في ذاكرتك الخاصة لتستخدمها في تشغيلاتك القادمة. الوسائط: key, value.", mapOf("key" to "عنوان الذاكرة", "value" to "الخلاصة")) { args ->
            when (val r = factory.remember(agentId, args["key"].orEmpty(), args["value"].orEmpty(), runId)) {
                is AgentFactoryCore.Result.Ok -> true to ("اتحفظت في ذاكرة الوكيل: " + r.value.key)
                is AgentFactoryCore.Result.Error -> false to r.message
            }
        },
        tool(RECALL, "استرجع من ذاكرتك الخاصة. الوسيط query اختياري.", emptyMap()) { args ->
            val rows = factory.recall(agentId, args["query"].orEmpty(), 10)
            if (rows.isEmpty()) true to "مفيش معلومة محفوظة في ذاكرة الوكيل عن الموضوع ده."
            else true to rows.joinToString("\n") { it.key + ": " + it.value.take(600) }
        }
    )

    private fun tool(
        id: String,
        description: String,
        required: Map<String, String>,
        run: (Map<String, String>) -> Pair<Boolean, String>
    ): ToolSkill = object : ToolSkill {
        override val id: String get() = id
        override val description: String
            get() = if (required.isEmpty()) description
            else description + " الوسائط المطلوبة: " + required.keys.joinToString(", ") + "."
        override fun risk(args: Map<String, String>): Risk = Risk.SAFE
        override fun execute(args: Map<String, String>): Pair<Boolean, String> {
            for (key in required.keys) if (args[key].isNullOrBlank())
                return false to "ناقص وسيط: " + key
            return try { run(args) } catch (t: Throwable) {
                false to "تعذر الوصول لذاكرة الوكيل."
            }
        }
    }
}
