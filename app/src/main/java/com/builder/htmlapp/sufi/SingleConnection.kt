package com.builder.htmlapp.sufi

import java.io.Closeable

/**
 * اتصال واحد بيفضل مفتوح طول عمر العملية.
 *
 * قبل كده كان كل بحث بيفتح قاعدة الكتب ويقفلها. على فهرس ١٢١ ميجا ده كان ببلاش تقريبًا،
 * وعلى فهرس ١ جيجا الفتح لوحده بقى أغلى من البحث نفسه. فبقى فيه اتصال واحد بيتفتح أول مرة،
 * وبيفضل مفتوح لحد ما حد يقفله (الذاكرة قلت) أو الاتصال يبوظ.
 *
 * [get] و[drop] و[close] متزامنين، فمفيش اتصال بيتقفل مرتين ولا بيتفتح مرتين في نفس اللحظة.
 */
class SingleConnection<T : Closeable>(
    /**
     * هل الاتصال لسه صالح؟ اتصال اتقفل من بره (حد نادى close على قاعدة البيانات نفسها، أو
     * الفهرس اتبدل) لازم مايتسلّمش تاني: قبل كده كان بيتسلّم لكل نداء للأبد، وكل بحث كان
     * بيرجع "attempt to re-open an already-closed object" لحد ما التطبيق يتقفل.
     *
     * باراميتر أول عشان النداء القديم `SingleConnection { path -> ... }` يفضل زي ما هو.
     */
    private val alive: (T) -> Boolean = { true },
    private val opener: (String) -> T?
) {

    private var conn: T? = null
    private var path: String = ""

    /** عدد مرات الفتح الفعلي. للاختبار وللتشخيص. */
    var opens: Int = 0
        private set

    /** الاتصال الحالي، أو واحد جديد لو مفيش، أو لو المطلوب ملف تاني. */
    @Synchronized
    fun get(target: String): T? {
        val current = conn
        if (current != null && path == target) {
            if (alive(current)) return current
            /* اتصال ميت في الكاش: بنقفله وبنفتح واحد جديد بدل ما نسلّمه تاني. */
            closeQuietly()
        }
        closeQuietly()
        val fresh = try {
            opener(target)
        } catch (t: Throwable) {
            null
        }
        if (fresh != null) {
            conn = fresh
            path = target
            opens++
        }
        return fresh
    }

    /**
     * استعارة محسوبة: الاتصال مابيتقفلش وحد لسه بيقرا منه.
     *
     * العيب (٢٤ ديسمبر، تقرير فتحي): `attempt to re-open an already-closed object`. السبب إن
     * [close] (استبدال الفهرس، أو ضغط ذاكرة، أو drop من خيط تاني) كان بيقفل الاتصال اللي خيط
     * قارئ لسه ماسكه بين `get` والاستعلام. العدّاد هنا بيخلّي القفل يستنى لحد ما آخر مستعير
     * يخلّص، وبعدها يتنفّذ.
     */
    private var users: Int = 0
    private var closeWhenIdle: Boolean = false

    /** عدد المستعيرين الحاليين — للتشخيص وللتست. */
    @Synchronized
    fun users(): Int = users

    /**
     * الفتح وزيادة العدّاد في نفس القفل.
     *
     * السبب (٢٤ ديسمبر، مراجعة سلمى، بند ٢): [borrow] كان بينادي [get] في قفل، وبعدين `users++` في
     * قفل تاني. في الفراغ بينهم خيط تاني كان يقدر ينادي [close]، يشوف `users==0`، فيقفل الاتصال
     * اللي المستعير لسه ماسكه — نفس عَرَض «attempt to re-open an already-closed object» اللي العدّاد
     * اتعمل عشانه. دلوقتي مفيش فراغ: القفل واحد، و[get] نفسه `@Synchronized` فإعادة الدخول آمنة.
     */
    @Synchronized
    private fun acquire(target: String): T? {
        val c = get(target) ?: return null
        users++
        return c
    }

    fun <R> borrow(target: String, block: (T) -> R): R? {
        val c = acquire(target) ?: return null
        try {
            return block(c)
        } finally {
            /* القفل والتنفيذ في نفس البلوك: قبل كده كان `users--` جوه القفل و`closeQuietly()` بره،
               فاستعارة جديدة تقدر تاخد نفس الاتصال في الفراغ ده ويتقفل تحتها. ده اللي التست
               التزامني لقطه (٢٥ ديسمبر). */
            synchronized(this) {
                users--
                if (users <= 0 && closeWhenIdle) { closeWhenIdle = false; closeQuietly() }
            }
        }
    }

    /** الاتصال يبوظ (استعلام رجع خطأ): بنقفله، والنداء الجاي بيفتح واحد جديد. */
    @Synchronized
    fun drop() = closeQuietly()

    /** الذاكرة قلت: بنقفل من غير ما نكسر حاجة، والنداء الجاي بيفتح تاني. */
    fun close() {
        /* نفس القاعدة: القرار والقفل في نفس البلوك، وإلا استعارة تدخل بينهم وتقرا من اتصال مقفول. */
        synchronized(this) {
            if (users > 0) { closeWhenIdle = true } else closeQuietly()
        }
    }

    @Synchronized
    fun isOpen(): Boolean = conn != null

    @Synchronized
    private fun closeQuietly() {
        val current = conn
        conn = null
        path = ""
        try {
            current?.close()
        } catch (_: Throwable) {
        }
    }
}
