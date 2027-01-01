package com.builder.htmlapp.nativeui

/** سطر واحد في الشات الأصلي. */
data class ChatLine(val role: String, val text: String, val ts: Long, val failed: Boolean = false)

/**
 * حالة الدور، والبرومبت اللي بيتوهب للدماغ المحلي.
 *
 * من غير أي نوع من أندرويد بقصد: التست بتاع الـJVM بيشغّلها زي ما هي، فالحاجات اللي بتتكسر
 * (سطر فاضي، دورين مع بعض، برومبت بيكبر) بتتقاس من غير موبايل.
 */
class NativeChatSession(
    private val system: String,
    private val maxTurns: Int = 8,
    private val maxChars: Int = 1500,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {

    companion object {
        const val USER = "user"
        const val NOVA = "nova"
        const val MAX_INPUT = 4000
        /** اسم المحادثة الأصلية في مخزن الموبايل — مكان واحد يعرفه الشات والأدوات. */
        const val CONV = "native-chat"
        const val USER_LABEL = "فتحي"
        const val NOVA_LABEL = "نوفا"
    }

    private val lines = ArrayList<ChatLine>()

    /** دور شغال؟ النداء التاني بيرجع false بدل ما يبعت سؤالين على نفس الموديل. */
    @Volatile
    var busy: Boolean = false
        private set

    fun lines(): List<ChatLine> = synchronized(this) { ArrayList(lines) }

    /** بتحمّل تاريخ محفوظ قبل أي سطر جديد. */
    fun seed(history: List<ChatLine>) {
        synchronized(this) {
            lines.clear()
            lines.addAll(history)
        }
    }

    /** السطر لو اتقبل، وnull لو فاضي أو أطول من السقف. */
    fun addUser(text: String): ChatLine? {
        val t = text.trim()
        if (t.isEmpty() || t.length > MAX_INPUT) return null
        val line = ChatLine(USER, t, clock())
        synchronized(this) { lines.add(line) }
        return line
    }

    fun addNova(text: String, failed: Boolean = false): ChatLine {
        val line = ChatLine(NOVA, text.trim(), clock(), failed)
        synchronized(this) { lines.add(line) }
        return line
    }

    fun beginTurn(): Boolean = synchronized(this) {
        if (busy) {
            false
        } else {
            busy = true
            true
        }
    }

    /** محادثة جديدة مسموحة بس لما مفيش دور شغال: مسح الذاكرة تحت رد جاري بيسيب رد بلا سياق. */
    fun canReset(): Boolean = synchronized(this) { !busy }

    fun endTurn() {
        synchronized(this) { busy = false }
    }

    /**
     * آخر [maxTurns] سطر، من غير السطور اللي فشلت، وكل سطر مقطوع عند [maxChars].
     *
     * السطر اللي فشل بيفضل على الشاشة (عشان صاحبه يشوف إيه اللي حصل) لكنه مايدخلش البرومبت:
     * رسالة خطأ بتتقرا كمثال للرد في الدور اللي بعده.
     */
    fun prompt(): String {
        val snapshot = synchronized(this) { ArrayList(lines) }
        val ok = snapshot.filter { !it.failed && it.text.isNotEmpty() }
        val recent = if (ok.size > maxTurns) ok.subList(ok.size - maxTurns, ok.size) else ok
        val sb = StringBuilder()
        for (l in recent) {
            val who = if (l.role == USER) USER_LABEL else NOVA_LABEL
            val body = if (l.text.length > maxChars) l.text.substring(0, maxChars) else l.text
            sb.append(who).append(": ").append(body).append('\n')
        }
        sb.append(NOVA_LABEL).append(':')
        return sb.toString()
    }

    fun system(): String = system
}
