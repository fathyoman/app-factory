package com.builder.htmlapp.nativeui

import android.content.Context
import com.builder.htmlapp.engine.Risk
import com.builder.htmlapp.engine.ToolSkill
import java.io.File

/** User-facing, sandboxed project workspace tools. Source writes are create-only. */
object EnvironmentForgeSkills {
    fun build(ctx: Context): List<ToolSkill> {
        val forge = EnvironmentForge(File(ctx.applicationContext.filesDir, "nova-workspaces"))
        return listOf(
            tool("env_create", "أنشئ بيئة مشروع كاملة محلية. الوسائط: name, goal, template (kotlin-jvm أو android-kotlin أو web).", mapOf("name" to "اسم المشروع", "goal" to "هدف المشروع", "template" to "نوع القالب")) { a ->
                val r = forge.create(a["name"].orEmpty(), a["goal"].orEmpty(), a["template"].orEmpty())
                r.ok to (r.text + if (r.projectId.isBlank()) "" else "\nمعرّف المشروع: " + r.projectId)
            },
            tool("env_list", "اعرض كل بيئات المشاريع المحفوظة على الجهاز ومعرّفاتها وقوالبها.", emptyMap()) { _ ->
                val all = forge.projects()
                true to if (all.isEmpty()) "مفيش مشاريع اتعملت لسه." else all.joinToString("\n") {
                    "${it.id} — ${it.name} [${it.template}] — ${it.goal}"
                }
            },
            tool("env_tree", "اعرض شجرة ملفات مشروع. الوسيط: project_id.", mapOf("project_id" to "معرّف المشروع")) { a ->
                val r = forge.tree(a["project_id"].orEmpty()); r.ok to r.text
            },
            tool("env_read", "اقرأ ملفًا نصيًا من داخل مشروع فقط. الوسائط: project_id, path.", mapOf("project_id" to "معرّف المشروع", "path" to "المسار النسبي")) { a ->
                val r = forge.read(a["project_id"].orEmpty(), a["path"].orEmpty()); r.ok to r.text
            },
            tool("env_write", "أنشئ ملف كود جديدًا داخل المشروع. الوسائط: project_id, path, content. لا يستبدل أي ملف موجود.", mapOf("project_id" to "معرّف المشروع", "path" to "المسار النسبي", "content" to "محتوى الملف")) { a ->
                val r = forge.writeNew(a["project_id"].orEmpty(), a["path"].orEmpty(), a["content"].orEmpty()); r.ok to r.text
            },
            tool("env_check", "افحص اكتمال هيكل مشروع وملفاته الأساسية. الوسيط: project_id. لا يشغّل كودًا ولا يدّعي بناء التطبيق.", mapOf("project_id" to "معرّف المشروع")) { a ->
                val r = forge.inspect(a["project_id"].orEmpty()); r.ok to r.text
            }
        )
    }

    private fun tool(
        id: String,
        description: String,
        required: Map<String, String>,
        run: (Map<String, String>) -> Pair<Boolean, String>
    ): ToolSkill = object : ToolSkill {
        override val id: String get() = id
        override val description: String
            get() = if (required.isEmpty()) description else description + " الوسائط المطلوبة: " + required.keys.joinToString(", ") + "."
        override fun risk(args: Map<String, String>): Risk = Risk.SAFE
        override fun execute(args: Map<String, String>): Pair<Boolean, String> {
            for (key in required.keys) if (args[key].isNullOrBlank()) return false to "ناقص وسيط: $key."
            return try { run(args) } catch (t: Throwable) {
                false to "تعذر تنفيذ أداة البيئة: ${t.message ?: t.javaClass.simpleName}"
            }
        }
    }
}
