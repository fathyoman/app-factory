package com.builder.htmlapp.see

import com.builder.htmlapp.engine.CapturePolicy
import com.builder.htmlapp.engine.CheckpointGuard

/**
 * «شوف معايا»: قواعد الوضع النقية، من غير أندرويد خالص عشان تتختبر على الـJVM.
 *
 * الوضع نفسه (الخدمة والحلقة) بيتنادى على الدوال دي قبل أي قراءة أو فعل، فالقرار
 * «أقرا ولا أقف» و«أفهم الأمر إزاي» مكان واحد، مش متفرق على الكود.
 */
object SeeWithMe {

    /** الأمر اللي اتقرا من الكلام. مفيش أمر = NONE، مش تخمين. */
    enum class Cmd { DESCRIBE, READ, TAP, TYPE, SCROLL, BACK, HOME, WAIT, TASK, STOP, NONE }

    data class Order(val cmd: Cmd, val arg: String = "")

    /** ليه الوضع وقف قبل ما يقرا الشاشة، بالنص اللي يتقال لفتحي. */
    data class Halt(val kind: String, val line: String)

    const val MAX_READ = 500
    private const val MAX_ITEMS = 6

    /* أ/إ/آ = ا، ة = ه، ى = ي، ئ = ي، ؤ = و. تحويل حرف بحرف عشان موضع
       الكلمة في النص المعدّل يفضل هو هو في النص الأصلي، والوسيطة تتقص من الأصل. */
    private val FOLD = mapOf(
        'أ' to 'ا', 'إ' to 'ا', 'آ' to 'ا', 'ٱ' to 'ا',
        'ة' to 'ه', 'ى' to 'ي', 'ئ' to 'ي', 'ؤ' to 'و', 'ک' to 'ك', 'ی' to 'ي'
    )

    fun fold(raw: String): String {
        val b = StringBuilder(raw.length)
        for (ch in raw) b.append(FOLD[ch] ?: ch.lowercaseChar())
        return b.toString()
    }

    /* الأنماط بتتطوى زي الكلام بالظبط: «الرئيسية» في النمط لازم تبقى «الرئيسيه» قبل المقارنة،
       وإلا الكلمة اللي فيها همزة أو تاء مربوطة عمرها ما تطابق. */
    private fun has(n: String, vararg words: String) = words.any { n.contains(fold(it)) }

    private fun starts(n: String, vararg words: String) =
        words.any { val w = fold(it); n == w || n.startsWith("$w ") }

    /**
     * الأمر من الكلام العادي. الترتيب مقصود: «اقفلي» قبل أي حاجة، والوصف قبل القراية،
     * والفعل قبل المهمة، عشان «دوس على افتح» ميبقاش مهمة.
     */
    fun parse(raw: String): Order {
        val original = raw.trim()
        if (original.isEmpty()) return Order(Cmd.NONE)
        val n = fold(original)

        if (has(n, "اقفلي", "قفلي", "اقفل الوضع", "خلصنا", "بطلي", "كفايه", "كفاية", "بطّل", "اقفل شوف معايا")) {
            return Order(Cmd.STOP)
        }
        if (starts(n, "استني", "استنى", "ثواني", "لحظه", "لحظة")) return Order(Cmd.WAIT)

        if (has(n, "شايفه ايه", "شايف ايه", "انت شايفه", "ايه اللي قدامي", "اللي قدامي ايه", "وصفي", "وصف الشاشه", "ايه ده")) {
            return Order(Cmd.DESCRIBE)
        }
        if (starts(n, "اقرا", "اقري", "اقرالي", "اقرالي", "قرالي") || has(n, "اقرا اللي مكتوب", "اقري اللي مكتوب", "اقرا الشاشه")) {
            return Order(Cmd.READ)
        }
        if (starts(n, "انزل", "نزل", "طلع", "اسكرول") || has(n, "انزل تحت", "طلع فوق")) return Order(Cmd.SCROLL)
        if (starts(n, "ارجع", "رجوع") || n == "باك") return Order(Cmd.BACK)
        if (has(n, "الرئيسيه", "روح للرئيسيه") || n == "هوم") return Order(Cmd.HOME)

        val tapVerb = listOf("دوسلي", "دوس", "اضغط").firstOrNull { n == it || n.startsWith("$it ") }
        if (tapVerb != null) {
            var arg = original.substring(tapVerb.length).trim()
            if (fold(arg).startsWith("علي ")) arg = arg.substring(4).trim()
            return Order(Cmd.TAP, arg)
        }
        val typeVerb = listOf("اكتبي", "اكتب", "كتب").firstOrNull { n == it || n.startsWith("$it ") }
        if (typeVerb != null) {
            return Order(Cmd.TYPE, original.substring(typeVerb.length).trim())
        }
        if (starts(n, "افتح", "روح على", "روح ل", "اعمل", "ابعت", "نفذ", "شغل", "دور على", "ابحث")) {
            return Order(Cmd.TASK, original)
        }
        return Order(Cmd.NONE)
    }

    /**
     * هل الشاشة دي تتقرا؟ [CapturePolicy] هي القاعدة نفسها اللي بتحمي المشاركة وخدمة الوصول،
     * مش نسخة تانية منها. و[CheckpointGuard] بيوقف على أي شاشة بتطلب حاجة من صاحب التلفون.
     */
    fun halt(foregroundPackage: String?, ownPackage: String, screen: String): Halt? {
        if (!CapturePolicy.allows(foregroundPackage, ownPackage)) {
            return Halt("private", "الشاشة دي مش هقراها. اقفل الوضع أو افتح حاجة تانية.")
        }
        CheckpointGuard.check(screen)?.let {
            return Halt(it.kind, "الشاشة بتطلب ${it.why}. محتاج تدخل منك إنت، وهستنى.")
        }
        return null
    }

    /** أهم اللي على الشاشة، من النص المقروء نفسه: العناوين اللي بين علامتي تنصيص. */
    fun labels(screen: String): List<String> {
        val out = ArrayList<String>(MAX_ITEMS)
        var i = 0
        while (i < screen.length) {
            val open = screen.indexOf('"', i)
            if (open < 0) break
            val close = screen.indexOf('"', open + 1)
            if (close < 0) break
            val label = screen.substring(open + 1, close).trim()
            i = close + 1
            if (label.length < 2) continue
            if (label == "اتقطع" || label == "•••") continue
            if (out.any { it == label }) continue
            out.add(label)
            if (out.size >= MAX_ITEMS) break
        }
        return out
    }

    /** «إنت شايفة إيه» من الشاشة اللي قدامها فعلًا، مش من الذاكرة. */
    fun describe(appLabel: String?, screen: String): String {
        val head = if (appLabel.isNullOrBlank()) "قدامك شاشة" else "قدامك $appLabel"
        val items = labels(screen)
        if (items.isEmpty()) return "$head، ومفيش نص مقروء فيها."
        return "$head، وأهم اللي فيها: " + items.joinToString("، ")
    }

    /** القراية بصوت: النص زي ما هو، مقصوص بس عشان الرد ميطولش. */
    fun read(screen: String): String {
        val t = screen.trim()
        if (t.isEmpty()) return "مفيش نص مقروء على الشاشة."
        return if (t.length <= MAX_READ) t else t.take(MAX_READ) + "… والباقي كتير."
    }
}
