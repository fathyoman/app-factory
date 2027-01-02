package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.chat.BotPrompt
import com.builder.htmlapp.engine.chat.ChatTurn
import com.builder.htmlapp.engine.chat.ReplyPlan
import com.builder.htmlapp.engine.skills.SkillCatalog

/**
 * دور البوت من ناحية التطبيق: المهارة اللي بتتبعت، سطر اللوج اللي بيثبت إنها وصلت، والكلام لما
 * الرد يرجع فاضي.
 *
 * كله هنا عشان يتقاس على الـJVM من غير أندرويد ولا شبكة: الشاشة بتنادي، والقرار بيتختبر.
 */
object BotTurn {

    /**
     * اللي بيتبعت في `system_block` — بلوك المهارة المختارة، و`null` معناها «مفيش حقل خالص».
     *
     * البلوك هنا هو **المهارة بس** مش برومبت التطبيق كله: البوت بيحط اللي بيوصله على برومبته هو
     * (الشخصية والذاكرة وعقد الأدوات)، فلو بعتنا الشخصية كمان كانت هتبقى مرتين.
     */
    fun block(pick: SkillCatalog.Pick): String? = BotPrompt.payload(SkillPick.block(pick))

    /** البرومبت المحلي: الأساسي، ومعه المهارة لو فيه واحدة. الأساسي ما بيتغيّرش لوحده. */
    fun localPrompt(base: String, pick: SkillCatalog.Pick): String =
        SkillPick.prompt(base, SkillPick.block(pick))

    /** سطر اللوج بعد رد البوت، أو `null` لو مفيش رد بوت في الدور ده. */
    fun log(result: ChatTurn.Result, sent: Boolean): String? = when (result) {
        is ChatTurn.Result.Remote -> BotPrompt.logLine(result.promptSource, sent)
        else -> null
    }

    /** البوت رد، والرد فاضي — مش «ماردّاش». */
    fun empty(result: ChatTurn.Result): Boolean = result is ChatTurn.Result.Empty

    /** سطر التبديل، ومعاه إن البوت رد فاضي لو ده اللي حصل. */
    fun note(failed: List<ReplyPlan.Brain>, answered: ReplyPlan.Brain, botEmpty: Boolean): String =
        ReplyPlan.switchNote(
            failed,
            answered,
            if (botEmpty) setOf(ReplyPlan.Brain.BOT) else emptySet()
        )

    /** الجملة الأخيرة: فقاعة فاضية أسوأ من اعتذار. */
    fun lastLine(botEmpty: Boolean, otherwise: String): String =
        if (botEmpty) ReplyPlan.EMPTY_TURN_LINE else otherwise
}
