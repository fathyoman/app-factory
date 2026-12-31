package com.builder.htmlapp.localbrain

import android.content.Context
import com.builder.htmlapp.engine.Risk
import com.builder.htmlapp.engine.RiskGate
import com.builder.htmlapp.engine.ToolSkill

/**
 * Runs the agent's own [ToolSkill] inside the Qwen loop, so the tool list is not written twice.
 * A skill whose own risk says MONEY is never offered for approval: it is refused in place, the same
 * rule [com.builder.htmlapp.engine.ToolLoop] applies.
 */
class ToolSkillAdapter(private val skill: ToolSkill) : QwenSkill {
    override val id: String get() = skill.id
    override val description: String get() = skill.description

    override fun needsApproval(args: Map<String, String>): Boolean {
        val risk = skill.risk(args)
        return risk != Risk.SAFE && risk != Risk.MONEY
    }

    override fun execute(args: Map<String, String>): Pair<Boolean, String> =
        if (skill.risk(args) == Risk.MONEY) false to RiskGate.MONEY_REFUSAL else skill.execute(args)
}

/**
 * Builds the Qwen tool loop over the local GGUF brain for the agent command that already owns a list
 * of [ToolSkill]s.
 *
 * Why this exists: the local model answers through [GgufBrain], whose normal path wraps a
 * system+user pair in the model's chat template. The Qwen loop builds the whole conversation itself
 * (`<tools>`, history, `<tool_response>`), so it needs [GgufBrain.generateRaw] — the same brain, the
 * same loaded model, and no second copy in memory.
 */
object LocalQwenTools {
    /** The system line the local model answers with. Kept short: it is read on every turn. */
    const val SYSTEM = "أنت نوفا، مساعد على الموبايل. لما تحتاج أداة اطلبها بصيغة <tool_call>، " +
        "وإلا جاوب بالعربي باختصار."

    @JvmStatic
    fun loopFor(
        ctx: Context,
        skills: List<ToolSkill>,
        approve: (String) -> Boolean,
        log: (String) -> Unit,
        maxSteps: Int
    ): QwenToolLoop {
        val app = ctx.applicationContext
        return QwenToolLoop(
            generate = { prompt ->
                when (val r = GgufBrain.generateRaw(app, prompt)) {
                    is GenResult.Ok -> r.text
                    is GenResult.Failed -> throw IllegalStateException(r.reason)
                }
            },
            skills = skills.map { ToolSkillAdapter(it) },
            /* الجواب لسه boolean من برّه؛ الحلقة بقت بتفرّق بين «مرفوض» و«محدش رد»،
               فبنحوّل هنا لحد ما مسار الموافقة الحقيقي يتوصل (الكوميت اللي بعده). */
            approve = { label -> if (approve(label)) Approval.APPROVED else Approval.DENIED },
            log = log,
            maxSteps = maxSteps,
            system = SYSTEM
        )
    }
}
