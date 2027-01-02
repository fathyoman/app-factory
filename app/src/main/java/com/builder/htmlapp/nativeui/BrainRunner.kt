package com.builder.htmlapp.nativeui

/**
 * حالة طلب واحد للمخ: مين شغال، والمهلة، والخيط اللي علّق.
 *
 * المشكلة اللي بيحلها: المهلة كانت بتقول «اتأخر» والمحرك بيكمّل، والخيط الوحيد بيفضل مشغول —
 * فالسؤال اللي بعده بيصطف وراه ويستنى مهلة تانية. هنا، لو الخيط ما رجعش بعد الإلغاء بمهلة قصيرة،
 * بنوقفه وبنفتح خيط جديد، وأي نتيجة جاية من القديم بتبقى من غير أثر (رقم الجيل بيتغيّر).
 *
 * الجدولة والإلغاء والتوقيف بيتحقنوا، عشان المسار ده يتجرّب بالتشغيل مش بالبحث في النص.
 */
class BrainRunner(
    private val schedule: (Long, () -> Unit) -> Unit,
    private val cancelEngine: () -> Unit,
    private val retireWorker: () -> Unit,
    private val watchdogMs: Long,
    private val graceMs: Long,
) {

    @Volatile
    var inFlight: Boolean = false
        private set

    /** رقم الجيل: أي نتيجة من جيل قديم مالهاش أثر على الحالة الحالية. */
    @Volatile
    var generation: Int = 0
        private set

    /**
     * true = الطلب اتقبل. false = فيه رد شغال، والنداء بيقول للمستخدم يستنى أو يوقف.
     * [onTimeout] بيتنادى بعد الإلغاء: هو اللي بيبلّغ المستخدم، مش الحالة دي.
     */
    fun begin(onTimeout: () -> Unit): Boolean {
        if (inFlight) return false
        inFlight = true
        val mine = ++generation
        schedule(watchdogMs) { onTimeout(mine, onTimeout) }
        return true
    }

    /** الخيط خلّص (نجح أو فشل): القفل بيتفك لو لسه نفس الجيل. */
    fun finish(gen: Int) {
        if (gen == generation) inFlight = false
    }

    private fun onTimeout(mine: Int, report: () -> Unit) {
        if (mine != generation) return
        /* الإلغاء الأول: قبل كده المهلة كانت بتتكلم وبس. */
        try {
            cancelEngine()
        } catch (_: Throwable) {
        }
        try {
            report()
        } catch (_: Throwable) {
        }
        schedule(graceMs) {
            if (mine == generation && inFlight) {
                /* الخيط ما رجعش: بنوقفه وبنفتح واحد جديد. القفل ما بيتفكّش ونسيبه في الطابور —
                   ده كان بيرجّع نفس الانتظار الطويل اللي المهلة وعدت بإلغائه. */
                generation++
                try {
                    retireWorker()
                } catch (_: Throwable) {
                }
                inFlight = false
            }
        }
    }
}
