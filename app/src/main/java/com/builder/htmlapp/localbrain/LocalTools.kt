package com.builder.htmlapp.localbrain

import com.builder.htmlapp.engine.Action
import com.builder.htmlapp.engine.ToolSkill
import org.json.JSONObject

/**
 * أدوات مسار الدماغ المحلي.
 *
 * الدماغ المحلي عنده سياق ١٠٢٤، فكتالوج أدوات كامل مش داخل فيه أصلاً. عشان كده المسار ده
 * بيستخدم ToolLoop في وضع discovery: البروميت فيه find_tools + call_tool بس (~٢٩٦ توكن)،
 * والموديل بيسأل بـBM25 فيرجّع له أقرب ٥ أدوات.
 *
 * القدرات هنا هي نفس الأربع أدوات اللي ToolProtocol بيسمح بيها (open_app, home, back, scroll)
 * زائد الوقت. مفيش أداة جديدة، ومفيش تنفيذ غير اللي البوابة بتسمح بيه: ToolLoop بيعمل
 * RiskGate + Provenance + موافقة قبل [exec]، وToolProtocol.parse بيتحقق من الوسيط تاني.
 */
object LocalTools {
    /** وصف عربي قصير لكل أداة، عشان البحث بالكلام المصري يوصل. */
    private val DESC = mapOf(
        "open_app" to "يفتح أو يشغّل تطبيق برنامج على الموبايل بالاسم أو الباكدج (افتح، شغل). args: arg",
        "home" to "يرجع للشاشة الرئيسية الرئيسيه (ارجع للبيت).",
        "back" to "يرجع خطوة لورا رجوع (ارجع).",
        "scroll" to "يعمل تمرير لتحت نزّل تحت (اسكرول)."
    )

    private class DeviceSkill(
        private val tool: String,
        private val exec: (Action) -> Boolean
    ) : ToolSkill {
        override val id: String = tool
        override val description: String = DESC[tool] ?: tool

        override fun execute(args: Map<String, String>): Pair<Boolean, String> {
            val arg = args["arg"] ?: args["package_name"] ?: args["app"] ?: args["name"] ?: ""
            val needsArg = ToolProtocol.ALLOWED.getValue(tool).second
            if (needsArg && arg.isBlank()) return false to "محتاج اسم التطبيق"
            /* نفس فحص الوسيط بتاع ToolProtocol: طول، حروف ممنوعة، وكلمات ممنوعة. */
            val probe = "{\"tool\":" + JSONObject.quote(tool) + ",\"arg\":" + JSONObject.quote(arg) + "}"
            val parsed = ToolProtocol.parse(probe)
            if (parsed !is ParseResult.Valid) {
                val why = (parsed as? ParseResult.Invalid)?.reason ?: "طلب مش صالح"
                return false to "مش هينفع: $why"
            }
            val req = parsed.request
            val type = ToolProtocol.ALLOWED.getValue(req.tool).first
            val ok = try { exec(Action(type, null, req.arg, null)) } catch (e: Exception) { false }
            return ok to if (ok) "تم" else "مقدرتش أنفذ"
        }
    }

    /** الوقت الحالي، بأي شكل يرجّعه [now]. */
    private class TimeSkill(private val now: () -> String) : ToolSkill {
        override val id = "time"
        override val description = "الوقت والتاريخ الحالي"
        override fun execute(args: Map<String, String>): Pair<Boolean, String> = true to now()
    }

    /**
     * الأدوات اللي مسار الدماغ المحلي يشوفها. [exec] هو منفّذ الأفعال الموجود في التطبيق
     * (نفس اللي ToolBridge بياخده)، و[now] بترجّع الوقت.
     */
    fun skills(exec: (Action) -> Boolean, now: () -> String = { "" }): List<ToolSkill> {
        val out = ArrayList<ToolSkill>()
        for (tool in ToolProtocol.ALLOWED.keys) out.add(DeviceSkill(tool, exec))
        out.add(TimeSkill(now))
        return out
    }
}
