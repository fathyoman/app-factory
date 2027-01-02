package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.skills.SkillCatalog

/**
 * اختيار المهارة اللي تتحط في البرومبت — واحدة بس، وبمفاتيح فا.
 *
 * ليه ده موجود: الكتالوج كان بيُقرا في شاشة المهارات بس، فالمهارة اللي بتتقفل هناك كانت بتفضل
 * في البرومبت والمهارة اللي بتتفتح مابتوصلش. القرار هنا: الكتالوج بيختار من **المفاتيح الشغالة**،
 * والاختيار الغامض (Shortlist) مابيتحطّش خالص — مهارة غلط في البرومبت أسوأ من مفيش.
 */
object SkillPick {

    /** البلوك اللي بيتحط في البرومبت، أو فاضي لو مفيش مهارة مناسبة أو الاختيار غامض. */
    fun block(pick: SkillCatalog.Pick): String = when (pick) {
        is SkillCatalog.Pick.One -> pick.block
        else -> ""
    }

    /** البرومبت الأساسي، ومعه المهارة لو فيه واحدة. الأساسي ما بيتغيّرش لوحده أبدًا. */
    fun prompt(base: String, block: String): String =
        if (block.isBlank()) base else base + "\n\n" + block

    /** المفاتيح الشغالة هي اللي الكتالوج بيختار منها. */
    fun allowed(enabled: Set<String>): Set<String> = enabled
}
