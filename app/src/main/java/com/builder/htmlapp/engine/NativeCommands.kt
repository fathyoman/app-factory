package com.builder.htmlapp.engine

/**
 * الأدوات اللي بتشتغل والتطبيق مقفول — واللي مابشتغلش، وليه.
 *
 * الفرق مش «سهلة/صعبة»، هو مكان الجسم: أداة جسمها في الطبقة الأصلية (حالة الجهاز، فتح تطبيق،
 * ملاحظة، ذاكرة، موديل، خدمة الوصول) بتشتغل من الخدمة؛ أداة جسمها في الصفحة محتاجة الـActivity
 * حيّ، ومحاولة تشغيلها والتطبيق مقفول لازم ترد بصراحة إنها محتاجة التطبيق مفتوح — مش تعلّق،
 * ومش تدّعي إنها اشتغلت.
 *
 * النهاردة أداة واحدة جسمها في الصفحة: `web` (بتتنفّذ في الـWebView). الباقي كله أصلي.
 *
 * الأداة الأصلية اللي ليها مُعرِّف في [NovaCatalog] بتعدي على [NovaGate.gatedText] بنفس المُعرِّف،
 * فقرار البوابة ووسم السجل هما اللي بيتنفذوا، مش نسخة تانية منهم.
 */
object NativeCommands {

    /** أدوات جسمها في الصفحة: محتاجة التطبيق مفتوح. */
    val PAGE_BODIED: Set<String> = setOf("web")

    /** كل الأوامر اللي ليها جسم أصلي (نفس قايمة [com.builder.htmlapp.NovaCommands.VERBS] ناقص الصفحية). */
    val NATIVE: Set<String> = setOf(
        "help", "ping", "status", "battery", "time",
        "open", "say", "apps", "note", "agent", "profile", "subagent", "ocr",
        "skill", "memory", "model", "log", "tool"
    )

    /**
     * الأوامر الأصلية اللي ليها مُعرِّف بوابة، بمُعرِّفها في [NovaCatalog].
     * اللي مش هنا بيشتغل من غير بوابة لأنه مفيش فعل مطابق في الكتالوج (قراءة حالة، ملاحظة، ذاكرة).
     */
    val GATED: Map<String, String> = mapOf(
        "open" to NovaCatalog.OPEN_APP
    )

    /** هل الأمر ده ليه جسم أصلي (بيشتغل والتطبيق مقفول)؟ */
    fun isNative(verb: String): Boolean = NATIVE.contains(verb.trim().lowercase())

    /** هل جسم الأمر في الصفحة (محتاج التطبيق مفتوح)؟ */
    fun isPageBody(verb: String): Boolean = PAGE_BODIED.contains(verb.trim().lowercase())

    /** مُعرِّف البوابة للأمر، أو null لو الأمر مش على البوابة. */
    fun gateId(verb: String): String? = GATED[verb.trim().lowercase()]

    /**
     * الرفض الصريح: بيقول الحقيقة (محتاج التطبيق مفتوح) وبيقول الأمر إيه، من غير ما يدّعي تنفيذ.
     */
    fun needsApp(verb: String): String {
        val v = verb.trim()
        val running = NATIVE.sorted().joinToString("، ")
        return "الأمر «" + v + "» محتاج التطبيق مفتوح — جسمه في الصفحة، والتطبيق مقفول. " +
            "مفيش حاجة اتنفذت. اللي بيشتغل والتطبيق مقفول: " + running + "."
    }
}
