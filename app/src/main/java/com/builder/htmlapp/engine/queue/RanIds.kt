package com.builder.htmlapp.engine.queue

/** مكان الأرقام اللي اتنفّذت: SharedPreferences على الموبايل، وذاكرة في التستات. */
interface RanStore {
    fun load(): List<String>
    fun save(rows: List<String>)
}

/**
 * «الأمر ده اتنفّذ قبل كده؟»
 *
 * السيرفر بيعيد دفع أمر مابعترلوش نتيجة، فالتكرار ممكن — سواء لأن البلاغ ضاع أو لأن السوكت وقع
 * في نص التنفيذ. القاعدة: الأمر بيتنفّذ مرة واحدة، والتاني بيتبلّغ بنفس نتيجة الأول ومابيتنفّذش.
 * النتيجة بتتخزن مع الرقم عشان الأمر اللي فشل مايتبلّغش «نجح» في المرة التانية.
 *
 * الأرقام بتتخزن على الجهاز: إعادة تشغيل التطبيق مش سبب لتنفيذ أمر تاني.
 */
class RanIds(private val store: RanStore, private val cap: Int = 200) {

    private val outcomes = LinkedHashMap<Long, Boolean>()

    init {
        for (row in store.load()) {
            val p = split(row) ?: continue
            outcomes[p.first] = p.second
        }
    }

    /** null = ماتنفّذش قبل كده. غير كده: النتيجة اللي كان عليها. */
    fun outcomeOf(id: Long): Boolean? = outcomes[id]

    fun mark(id: Long, ok: Boolean) {
        if (id <= 0L) return
        outcomes.remove(id)
        outcomes[id] = ok
        while (outcomes.size > cap) {
            val first = outcomes.keys.firstOrNull() ?: break
            outcomes.remove(first)
        }
        store.save(outcomes.map { it.key.toString() + ":" + (if (it.value) "1" else "0") })
    }

    private fun split(row: String): Pair<Long, Boolean>? {
        val c = row.indexOf(':')
        if (c <= 0) return null
        val id = row.substring(0, c).trim().toLongOrNull() ?: return null
        return id to (row.substring(c + 1).trim() == "1")
    }

    /** للمسارات اللي مالهاش تخزين (التستات، وأول تشغيل قبل أي حفظ). */
    class Memory : RanStore {
        private var rows: List<String> = emptyList()
        override fun load(): List<String> = rows
        override fun save(rows: List<String>) {
            this.rows = ArrayList(rows)
        }
    }
}
