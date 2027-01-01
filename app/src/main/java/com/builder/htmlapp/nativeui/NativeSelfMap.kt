package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.Risk
import com.builder.htmlapp.engine.ToolSkill

/**
 * خريطة نوفا لنفسها: إيه اللي شغال فعلًا دلوقتي، مجموعة بالمجموعة.
 *
 * القاعدة: القايمة بتتبني من **اللي متسجل فعلًا** وقت النداء (مش من نص ثابت في الكود)،
 * فلو مفتاح مقفول الأداة بتقول مقفول — ومابتعدّش أدوات مش موجودة.
 */
object NativeSelfMap {

    /** المجموعات بترجع (اسم المجموعة، أسماء الأدوات) وقت النداء. */
    fun build(enabled: Boolean, groups: () -> List<Pair<String, List<String>>>): List<ToolSkill> {
        if (!enabled) return emptyList()
        return listOf(object : ToolSkill {
            override val id: String = "selfmap"

            override val description: String
                get() = "خريطة اللي نوفا تقدر تعمله دلوقتي، مجموعة بالمجموعة. مفيش وسايط."

            override fun risk(args: Map<String, String>): Risk = Risk.SAFE

            override fun execute(args: Map<String, String>): Pair<Boolean, String> = try {
                true to render(groups())
            } catch (t: Throwable) {
                false to "مقدرتش أبني الخريطة، فمش هأدّعي إنها كاملة."
            }
        })
    }

    fun render(groups: List<Pair<String, List<String>>>): String {
        val live = groups.filter { it.second.isNotEmpty() }
        val total = live.sumOf { it.second.size }
        if (total == 0) return "مفيش أدوات متسجلة دلوقتي — المفاتيح كلها مقفولة."
        val sb = StringBuilder("الأدوات الشغالة دلوقتي (").append(total).append("):\n")
        for ((name, ids) in live) {
            sb.append(name).append(" (").append(ids.size).append("): ").append(ids.joinToString("، ")).append("\n")
        }
        val off = groups.filter { it.second.isEmpty() }.map { it.first }
        if (off.isNotEmpty()) sb.append("مقفول: ").append(off.joinToString("، "))
        return sb.toString().trimEnd()
    }

    /** أسماء المجموعات بس — للتست. */
    fun ids(enabled: Boolean, groups: () -> List<Pair<String, List<String>>>): List<String> =
        build(enabled, groups).map { it.id }
}
