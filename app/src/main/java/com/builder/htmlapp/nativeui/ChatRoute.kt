package com.builder.htmlapp.nativeui

/**
 * قرار المسار: الأداة، الأمر، الحلقة، ولا الرد العادي — من غير أندرويد، عشان التست يقيس القرار.
 *
 * القاعدة اللي اتغيّرت: الحلقة مش بتاخد السؤال إلا لو فيه موديل جاهز فعلًا. قبل كده كان القرار
 * «المفتاح مفتوح والمحرك مختار»، فالسؤال العادي بيقف بفشل بدل ما ينزل على الكتب والسحابة.
 */
object ChatRoute {

    enum class Kind { TOOL, COMMAND, AGENT, REPLY }

    /** سطر من شاشة المخ بالقدر اللي القرار محتاجه: جاهز؟ ومن إدارة التيّرز؟ */
    data class ModelRow(val ready: Boolean, val managed: Boolean)

    /**
     * فيه موديل جاهز للمحرك المختار؟ ده اللي بيحدد إذا كانت الحلقة تاخد السؤال أصلًا.
     * LiteRT ليه سطره (مش من إدارة التيّرز)، والتيّرز ليها سطورها.
     */
    fun modelReady(litertEngine: Boolean, rows: List<ModelRow>): Boolean =
        if (litertEngine) rows.any { !it.managed && it.ready }
        else rows.any { it.managed && it.ready }

    /**
     * [agentReady] هو اللي بيقول «فيه موديل جاهز على الجهاز». لو false، السؤال بيروح للرد العادي
     * (كتب → سحابة → محلي)، مش للحلقة.
     */
    fun choose(tool: Boolean, command: Boolean, toolLoop: Boolean, agentReady: Boolean): Kind = when {
        tool -> Kind.TOOL
        command -> Kind.COMMAND
        toolLoop && agentReady -> Kind.AGENT
        else -> Kind.REPLY
    }
}

/**
 * نهاية الحلقة: الفشل اللي بيرجع من المحرك بيتعامل إزاي.
 *
 * فشل غير المهلة = الشات بيكمّل على الترتيب التاني، وسطر واحد بيقول إن ده اللي بيحصل.
 * المهلة = كلمتها هي، ومفيش تبديل (الطريق التاني مش أسرع، والكلام ده اتقال للمستخدم فعلًا).
 */
object AgentOutcome {

    /**
     * [addsFailedBubble] هو الفرق اللي بيمنع فقاعتين: لما بنكمّل على الترتيب التاني، الرد
     * والفقاعة بتاعته هما اللي بيقفلوا الدور — مفيش فقاعة فشل كمان.
     */
    data class Plan(val text: String, val fallThrough: Boolean, val failed: Boolean, val addsFailedBubble: Boolean)

    fun plan(kind: String, reason: String, explain: (String, String) -> String): Plan =
        if (ChatExtras.engineFailed(kind)) {
            Plan(ChatExtras.engineFellBack(), fallThrough = true, failed = false, addsFailedBubble = false)
        } else {
            Plan(explain(kind, reason), fallThrough = false, failed = true, addsFailedBubble = true)
        }
}
