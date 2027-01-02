package com.builder.htmlapp.engine.chat

/**
 * الذاكرة المشتركة عند البوت: `/app/context` للقراءة و`/app/turn` للكتابة.
 *
 * واجهة صغيرة عشان [ChatTurn] يتختبر من غير شبكة ولا أندرويد.
 */
interface SharedMemory {
    /** كام دور في الذاكرة المشتركة؟ `-1` = مش معروف (الشكل مش زي ما بنتوقع). */
    fun contextCount(): Int

    /** آخر الأدوار، عشان جهاز جديد يبدأ من الذاكرة المشتركة مش من صفحة بيضا. */
    fun recent(limit: Int): List<ChatTurnLine>

    fun turn(role: String, text: String): Boolean
}

/**
 * دور واحد في شات التطبيق: مين بيرد؟
 *
 * القاعدة اللي فا قررها: الرد بييجي من البوت (`/chat`) — نفس الشخصية ونفس الذاكرة ونفس السرعة
 * اللي في تليجرام — والموديل المحلي بديل للوقت اللي مفيش فيه نت.
 *
 * وحاجة تانية مهمة: `/chat` بيكتب الدورين عند البوت بنفسه، فالتطبيق **مايبعتش** `/app/turn` لدور
 * اتبنى هناك، وإلا الذاكرة تبقى فيها نسختين. `/app/turn` للردود اللي التطبيق عملها بنفسه بس
 * (الموديل المحلي، أو مقاطع الكتب).
 *
 * والتاريخ بيتقرر كده: الذاكرة المشتركة هي المصدر، والتاريخ بديل لجهاز جديد. فلو الذاكرة فيها
 * محتوى، التاريخ مابيتبعتش؛ ولو رقيقة أو مش معروفة، بيتبعت — والسيرفر بيفضّل ذاكرته لو فيها حاجة،
 * فالإرسال في الحالة الغامضة مش بيضر.
 */
class ChatTurn(private val client: ChatClient?, private val shared: SharedMemory?) {

    sealed class Result {
        /** رد البوت. اتكتب في الذاكرة المشتركة هناك — مفيش `/app/turn` بعده. */
        data class Remote(val text: String, val model: String, val promptSource: String = "") : Result()

        /**
         * البوت رد، والرد فاضي (أشهر سبب: الموديل طلب بحث والبحث فشل). ده مش [Failed]: رد
         * وصل فعلًا، والفرق بيفرق في الكلام اللي بيتقال — «ماردّاش» غلط هنا.
         */
        data class Empty(val why: String) : Result()

        /** الموديل المحلي هو اللي يرد (اختيار «الرد من الموديل»)، وبعده `/app/turn`. */
        data class Local(val why: String) : Result()

        /**
         * البوت اتطلب وفشل: بنقول كده بالسبب، ومفيش تبديل للموديل — هو اختار البوت بقصد،
         * والتبديل الصامت بيخليه يفتكر إنه بيكلم البوت.
         */
        data class Failed(val why: String) : Result()
    }

    fun reply(
        said: String,
        local: List<ChatTurnLine>,
        passages: List<BookPassage> = emptyList(),
        source: AnswerSource = AnswerSource.BOT,
        systemBlock: String = ""
    ): Result {
        if (source == AnswerSource.MODEL) return Result.Local("اختيارك: الرد من الموديل")
        val c = client ?: return Result.Failed("مش قادر أوصل للبوت (مش مقرون)")
        val history = if (thinMemory()) local else emptyList()
        return when (val r = c.chat(said, history, passages, systemBlock)) {
            is ChatClient.Reply.Ok -> Result.Remote(r.text, r.model, r.promptSource)
            is ChatClient.Reply.Empty -> Result.Empty(r.why)
            is ChatClient.Reply.Unauthorized -> Result.Failed("التوكن مرفوض")
            is ChatClient.Reply.NoProvider -> Result.Failed("البوت مالقاش موديل")
            is ChatClient.Reply.Failed -> Result.Failed(r.reason)
        }
    }

    /** آخر أدوار الذاكرة المشتركة، عشان جهاز جديد يبدأ من نفس السياق. */
    fun recentShared(limit: Int): List<ChatTurnLine> = shared?.recent(limit) ?: emptyList()

    /** رد التطبيق بنفسه: الدورين بيتكتبوا عند البوت. بيرجع false لو الكتابة ماحصلتش. */
    fun rememberLocal(user: String, nova: String): Boolean {
        val s = shared ?: return false
        if (nova.isBlank()) return false
        val a = s.turn("user", user)
        val b = s.turn("assistant", nova)
        return a && b
    }

    /** الذاكرة رقيقة أو مش معروفة؟ ساعتها التاريخ بيتبعت. */
    fun thinMemory(): Boolean {
        val n = shared?.contextCount() ?: return true
        return n < THIN_TURNS
    }

    companion object {
        /** أقل من كده = لسه بداية، فالتاريخ بيساعد. */
        const val THIN_TURNS = 2
    }
}
