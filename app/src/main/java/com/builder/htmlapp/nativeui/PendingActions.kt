package com.builder.htmlapp.nativeui

/**
 * كارت التأكيد: الأداة اللي بتغيّر حاجة مابتنفّذش. بتحط الطلب هنا وترجّع كارت بيتعرض على الشاشة.
 *
 * فا بيدوس «أيوه، اعملها» → التنفيذ. بيدوس «ما تعملش» أو قال بالصوت «ما تعملش» → بتتلغي.
 * لو ماردش: الطلب بيقعد مستني، وبعد [TTL_MS] بيتشال من غير ما ينفّذ — مفيش تنفيذ لوحده أبدًا.
 */
object PendingActions {

    /** الطلب بيتشال بعد عشر دقايق من غير تنفيذ. */
    const val TTL_MS = 600_000L

    data class Card(
        val id: String,
        val title: String,
        val body: String,
        val approveLabel: String = "أيوه، اعملها",
        val cancelLabel: String = "ما تعملش"
    )

    private class Entry(val card: Card, val createdAt: Long, val run: () -> Pair<Boolean, String>)

    private val lock = Any()
    private val entries = LinkedHashMap<String, Entry>()
    private var counter = 0L

    /** بيحط الطلب ويرجّع الكارت. مفيش تنفيذ هنا. */
    fun create(title: String, body: String, now: Long, run: () -> Pair<Boolean, String>): Card = synchronized(lock) {
        sweep(now)
        counter += 1
        val card = Card("act-" + now.toString(36) + "-" + counter.toString(36), title, body)
        entries[card.id] = Entry(card, now, run)
        card
    }

    /** الموافقة: بتنفّذ مرة واحدة بس. أي محاولة تانية بترجع null. */
    fun approve(id: String, now: Long): Pair<Boolean, String>? {
        val e = synchronized(lock) {
            sweep(now)
            entries.remove(id)
        } ?: return null
        return try {
            e.run()
        } catch (t: Throwable) {
            false to "الطلب وقع قبل ما ينفّذ، فما اعتبرتوش حصل."
        }
    }

    /** الإلغاء: بيشيل الطلب وبيرجّع الكارت اللي اتلغي (أو null لو مش موجود). */
    fun cancel(id: String, now: Long): Card? = synchronized(lock) {
        sweep(now)
        entries.remove(id)?.card
    }

    fun pending(now: Long): List<Card> = synchronized(lock) {
        sweep(now)
        entries.values.map { it.card }
    }

    fun clear() = synchronized(lock) { entries.clear() }

    /** الطلبات القديمة بتتشال — من غير تنفيذ. */
    private fun sweep(now: Long) {
        val dead = entries.values.filter { now - it.createdAt > TTL_MS }.map { it.card.id }
        for (id in dead) entries.remove(id)
    }
}
