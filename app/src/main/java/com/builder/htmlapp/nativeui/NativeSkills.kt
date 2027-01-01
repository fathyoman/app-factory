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
    fun read(execute: (NativeTool, Map<String, String>) -> Pair<Boolean, String>): List<ToolSkill> = listOf(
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
        ),
        skill("device_info", "موديل الموبايل ونسخة أندرويد.", NativeTool.DEVICE_INFO, execute),
        skill(
            "capabilities",
            "إيه اللي نوفا بتعمله فعلًا في الشات الأصلي والأدوات المتاحة. استخدمها قبل ما تقول إن حاجة مستحيلة.",
            NativeTool.CAPABILITIES,
            execute
        ),
        skill("check_engine", "حالة المحرك والموديلات: التير الشغال، وحالة كل موديل.", NativeTool.CHECK_ENGINE, execute),
        skill("day_digest", "اللي اتقال النهاردة في الشات الأصلي، من أول اليوم.", NativeTool.DAY_DIGEST, execute),
        skill("storage_scan", "المساحة الفاضية وحجم الموديلات المنزّلة.", NativeTool.STORAGE_SCAN, execute),
        skill("list_apps", "قايمة التطبيقات المتثبتة على الموبايل.", NativeTool.LIST_APPS, execute),
        skill(
            "calc",
            "احسب تعبير حسابي بالظبط: أرقام و + - * / % ^ وأقواس. الوسيط expr.",
            NativeTool.CALC,
            execute
        ),
        skill(
            "stats_summary",
            "إحصاء لأرقام مفصولة بفاصلة: العدد والمتوسط والوسيط وأقل وأكبر والانحراف. الوسيط numbers.",
            NativeTool.STATS,
            execute
        ),
        skill(
            "monte_carlo",
            "تقدير من تلات نقاط: min و likely و max (أقل، الأرجح، أكبر). بيرجّع المتوسط ونسب مئوية.",
            NativeTool.MONTE_CARLO,
            execute
        ),
        skill(
            "redact_text",
            "امسح البريد والتليفونات وأرقام الكروت وIBAN من نص قبل ما يتشارك. الوسيط text.",
            NativeTool.REDACT,
            execute
        ),
        skill(
            "secret_scan",
            "دور على مفاتيح وتوكنات مسرّبة في نص أو كود. الوسيط text. بيرجّع النوع والسطر، مش المفتاح.",
            NativeTool.SECRET_SCAN,
            execute
        ),
        skill(
            "compare_text",
            "قارن نصين سطر بسطر: اللي اتشال واللي اتضاف. الوسيطين a و b.",
            NativeTool.COMPARE,
            execute
        ),
        skill(
            "link_check",
            "افحص شكل رابط من غير ما تفتحه: تشفير، IP، @، مختصرات، وأسماء بتشبه مواقع معروفة. الوسيط url.",
            NativeTool.LINK_CHECK,
            execute
        )
    )

    /** كل الأدوات المسموحة للموديل، بالمعرّفات بس — للتست والتوثيق. */
    fun ids(): List<String> = read { _, _ -> true to "" }.map { it.id }

    private fun skill(
        id: String,
        description: String,
        tool: NativeTool,
        execute: (NativeTool, Map<String, String>) -> Pair<Boolean, String>
    ): ToolSkill = object : ToolSkill {
        override val id: String get() = id
        override val description: String get() = description
        /* قراءة: مفيش موافقة مطلوبة، ومفيش أداة هنا بتغيّر حاجة على الموبايل. */
        override fun risk(args: Map<String, String>): Risk = Risk.SAFE
        override fun execute(args: Map<String, String>): Pair<Boolean, String> =
            execute.invoke(tool, args)
    }
}
