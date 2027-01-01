package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.Risk
import com.builder.htmlapp.engine.ToolSkill

/**
 * الأدوات اللي الموديل مسموحله يطلبها بنفسه — **قراءة بس**.
 *
 * القاعدة: مفيش أداة هنا بتكتب أو بتبعت أو بتحذف أو بتغيّر إعداد. لو حاجة منهم اتضافت يوم،
 * التست (`NativeSkillsTest`) بيقع لحد ما حد يقول إنه قاصد يفتح الباب ده.
 *
 * الشكل هو نفس `ToolSkill` بتاع وكيل التطبيق، فالحلقة ([com.builder.htmlapp.localbrain.QwenToolLoop])
 * بتاخدها من غير أي غلاف جديد.
 */
object NativeSkills {

    /** أداة البحث في الكلام محتاجة كلمة البحث من الموديل، والباقي بياخد كلام صاحبه زي ما هو. */
    const val QUERY_ARG = "query"

    /**
     * [execute] بتتنفّذ في خيط الحلقة، وبترجع (نجحت؟، النص اللي الموديل هيقراه).
     * مدخولة كباراميتر عشان التست يشغّل نفس القايمة من غير أندرويد.
     */
    fun read(execute: (NativeTool, String) -> Pair<Boolean, String>): List<ToolSkill> = listOf(
        skill("time", "الساعة والتاريخ الحاليين من ساعة الموبايل. استخدمها لأي سؤال عن الوقت أو اليوم.", NativeTool.TIME, execute),
        skill("battery", "حالة البطارية ونسبة الشحن، وهل الموبايل بيشحن.", NativeTool.BATTERY, execute),
        skill("storage", "المساحة الفاضية على الموبايل.", NativeTool.STORAGE, execute),
        skill("ram", "الذاكرة العشوائية الفاضية والكلية.", NativeTool.RAM, execute),
        skill("nova_status", "حالة نوفا نفسها: المحرك، الموديل، محرك السمع، وإذن المايك.", NativeTool.STATUS, execute),
        skill(
            "remember",
            "ابحث في الكلام المحفوظ على الموبايل. الوسيط " + QUERY_ARG + " هو اللي بتدوّر عليه.",
            NativeTool.MEMORY,
            execute
        )
    )

    /** كل الأدوات المسموحة للموديل، بالمعرّفات بس — للتست والتوثيق. */
    fun ids(): List<String> = read { _, _ -> true to "" }.map { it.id }

    private fun skill(
        id: String,
        description: String,
        tool: NativeTool,
        execute: (NativeTool, String) -> Pair<Boolean, String>
    ): ToolSkill = object : ToolSkill {
        override val id: String get() = id
        override val description: String get() = description
        /* قراءة: مفيش موافقة مطلوبة، ومفيش أداة هنا بتغيّر حاجة على الموبايل. */
        override fun risk(args: Map<String, String>): Risk = Risk.SAFE
        override fun execute(args: Map<String, String>): Pair<Boolean, String> =
            execute.invoke(tool, args[QUERY_ARG] ?: "")
    }
}
