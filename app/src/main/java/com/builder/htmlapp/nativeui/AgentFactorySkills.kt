package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.Risk
import com.builder.htmlapp.engine.ToolSkill

/** User-facing tools for creating and supervising specialist agents. */
object AgentFactorySkills {
    fun build(
        factory: AgentFactoryCore,
        dispatch: (Long) -> Boolean = { false },
        now: () -> Long = System::currentTimeMillis
    ): List<ToolSkill> = listOf(
        tool("agent_create", "أنشئ وكيل متخصص دائم. الوسائط: name, role, goal, tools (معرّفات مفصولة بفواصل). الوكيل تعريف محفوظ وليس كودًا.", mapOf("name" to "اسم الوكيل", "role" to "تخصصه", "goal" to "هدفه", "tools" to "معرّفات الأدوات الآمنة"), risk = Risk.SECURITY) { a ->
            val tools = (a["tools"] ?: "").split(",").map { it.trim() }.filter { it.isNotEmpty() }
            when (val r = factory.createAgent(a["name"].orEmpty(), a["role"].orEmpty(), a["goal"].orEmpty(), tools)) {
                is AgentFactoryCore.Result.Ok -> true to ("اتعمل الوكيل رقم " + r.value.id + ": " + r.value.name + " — الأدوات: " + r.value.tools.joinToString(", "))
                is AgentFactoryCore.Result.Error -> false to (r.message + " [" + r.code + "]")
            }
        },
        tool("agent_tools", "اعرض الأدوات الآمنة المتاحة لمصنع الوكلاء ومعرّفاتها التي تستخدم في إنشاء الوكيل.", emptyMap()) { _ ->
            true to factory.toolCatalog().joinToString("\n")
        },
        tool("agent_list", "اعرض الوكلاء المحفوظين وحالتهم وتخصصهم.", emptyMap()) { _ ->
            val all = factory.agents()
            if (all.isEmpty()) true to "لسه مفيش وكلاء محفوظين."
            else true to all.joinToString("\n") { a -> "#" + a.id + " " + a.name + " [" + a.status + "] — " + a.role + " — أدوات: " + a.tools.joinToString(", ") }
        },
        tool("agent_pause", "أوقف أو فعّل وكيلًا. الوسائط: agent_id, paused (true/false).", mapOf("agent_id" to "رقم الوكيل", "paused" to "true أو false"), risk = Risk.SECURITY) { a ->
            val id = a["agent_id"]?.toLongOrNull() ?: return@tool false to "رقم الوكيل غير صحيح."
            val paused = a["paused"].equals("true", true)
            when (val r = factory.setAgentPaused(id, paused)) {
                is AgentFactoryCore.Result.Ok -> true to ("حالة " + r.value.name + ": " + r.value.status)
                is AgentFactoryCore.Result.Error -> false to r.message
            }
        },
        tool("agent_run", "شغّل وكيلًا في الخلفية لهدف محدد. الوسائط: agent_id, goal, request_key اختياري فريد لإعادة المحاولة بأمان, max_steps اختياري. يرجع رقم التشغيل؛ التنفيذ لا يُعتبر ناجحًا إلا بعد التقرير النهائي.", mapOf("agent_id" to "رقم الوكيل", "goal" to "المهمة"), risk = Risk.SECURITY) { a ->
            val id = a["agent_id"]?.toLongOrNull() ?: return@tool false to "رقم الوكيل غير صحيح."
            val key = a["request_key"]?.trim().takeUnless { it.isNullOrEmpty() } ?: ("manual-" + java.util.UUID.randomUUID().toString())
            /* سقف صريح: اللي بيطلب خطوات أكتر من المسموح بياخد المسموح، مش ٣٢. */
            val budget = (a["max_steps"]?.toIntOrNull() ?: AgentFactoryCore.DEFAULT_STEPS)
                .coerceIn(1, AgentFactoryCore.MAX_STEPS)
            when (val r = factory.enqueue(id, key, a["goal"].orEmpty(), budget)) {
                is AgentFactoryCore.Result.Error -> false to r.message
                is AgentFactoryCore.Result.Ok -> {
                    if (r.value.status == AgentFactoryCore.QUEUED && dispatch(r.value.id))
                        true to ("بدأ تشغيل الوكيل. رقم التشغيل: " + r.value.id + ". تقدر تتابعه بـagent_status.")
                    else if (r.value.status == AgentFactoryCore.QUEUED)
                        false to ("التشغيل محفوظ في الطابور لكن العامل لم يبدأه. رقم التشغيل: " + r.value.id)
                    else true to ("الطلب ده موجود بالفعل. رقم التشغيل: " + r.value.id + " — الحالة: " + r.value.status)
                }
            }
        },
        tool("agent_status", "اعرض حالة تشغيل وكيل ونتيجته وآخر وقت تحديث. الوسيط: run_id.", mapOf("run_id" to "رقم التشغيل")) { a ->
            val id = a["run_id"]?.toLongOrNull() ?: return@tool false to "رقم التشغيل غير صحيح."
            val r = factory.run(id) ?: return@tool false to "التشغيل مش موجود."
            true to ("التشغيل #" + r.id + " — " + r.status + "\nالهدف: " + r.goal +
                (if (r.result.isBlank()) "" else "\nالنتيجة: " + r.result) +
                (if (r.error.isBlank()) "" else "\nالسبب: " + r.error) +
                "\nالخطوات: " + factory.steps(id).size + "/" + r.maxSteps + "\nآخر تحديث: " + r.heartbeatAt)
        },
        tool("agent_history", "اعرض آخر تشغيلات وكيل وحالة كل تشغيل. الوسيط: agent_id.", mapOf("agent_id" to "رقم الوكيل")) { a ->
            val id = a["agent_id"]?.toLongOrNull() ?: return@tool false to "رقم الوكيل غير صحيح."
            val rows = factory.runs(id)
            if (rows.isEmpty()) true to "الوكيل ده لسه ما اتشغّلوش."
            else true to rows.joinToString("\n") { r -> "#" + r.id + " [" + r.status + "] " + r.goal }
        },
        tool("agent_events", "اعرض سجل الأحداث والتغييرات لتشغيل وكيل. الوسيط: run_id.", mapOf("run_id" to "رقم التشغيل")) { a ->
            val id = a["run_id"]?.toLongOrNull() ?: return@tool false to "رقم التشغيل غير صحيح."
            val rows = factory.events(id)
            if (rows.isEmpty()) true to "مفيش أحداث مسجلة."
            else true to rows.joinToString("\n") { r -> r.text("ts") + " " + r.text("level") + " " + r.text("code") + " " + r.text("message") }
        },
        tool("agent_steps", "اعرض سجل خطوات تشغيل وكيل. الوسيط: run_id.", mapOf("run_id" to "رقم التشغيل")) { a ->
            val id = a["run_id"]?.toLongOrNull() ?: return@tool false to "رقم التشغيل غير صحيح."
            val rows = factory.steps(id)
            if (rows.isEmpty()) true to "مفيش خطوات مسجلة للتشغيل ده."
            else true to rows.joinToString("\n") { s -> s.seq.toString() + ". " + s.kind + " / " + s.toolId + " [" + s.status + "] — " + s.output }
        },
        tool("agent_cancel", "أوقف تشغيل وكيل queued أو running. الوسائط: run_id, reason اختياري.", mapOf("run_id" to "رقم التشغيل")) { a ->
            val id = a["run_id"]?.toLongOrNull() ?: return@tool false to "رقم التشغيل غير صحيح."
            when (val r = factory.cancelRun(id, a["reason"] ?: "أوقف المستخدم التشغيل")) {
                is AgentFactoryCore.Result.Ok -> true to ("تم تسجيل إلغاء التشغيل #" + id)
                is AgentFactoryCore.Result.Error -> false to r.message
            }
        }
    )

    private fun tool(
        id: String,
        description: String,
        required: Map<String, String>,
        risk: Risk = Risk.SAFE,
        run: (Map<String, String>) -> Pair<Boolean, String>
    ): ToolSkill = object : ToolSkill {
        override val id: String get() = id
        override val description: String
            get() = if (required.isEmpty()) description
            else description + " الوسائط المطلوبة: " + required.keys.joinToString(", ") + "."
        override fun risk(args: Map<String, String>): Risk = risk
        override fun execute(args: Map<String, String>): Pair<Boolean, String> {
            for (key in required.keys) if (args[key].isNullOrBlank())
                return false to "ناقص وسيط: " + key
            return try { run(args) } catch (t: Throwable) {
                false to ("فشل إجراء مصنع الوكلاء: " + (t.message ?: t.javaClass.simpleName))
            }
        }
    }
}
