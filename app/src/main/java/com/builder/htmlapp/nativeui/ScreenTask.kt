package com.builder.htmlapp.nativeui

/**
 * مهمة كاملة على الشاشة: حلقة بتقرا، تقرر، تنفّذ، وتتأكد — بحدود صارمة.
 *
 * القرارات (اتفقت مع فا ١ يناير):
 * - الموديل بيقرر خطوة واحدة بس، بصيغة مغلقة ([parse]). أي رد مش في الصيغة = خطوة مرفوضة.
 * - ١٢ خطوة · ٩٠ ثانية · محاولتين للخطوة · ٣ إخفاقات متتالية = وقوف.
 * - كل خطوة لازم تغيّر نسخة الشاشة، وإلا بترجع محاولة فاشلة.
 * - إشارات خطر (صلاحية، باسورد، دفع، حذف، إرسال) بتوقف الحلقة **قبل** أي فعل، والتقرير بيقول السبب بالحرف.
 *
 * الملف ده من غير أندرويد بقصد: كل السقوف والحالات بتتقاس على الكمبيوتر.
 */
object ScreenTask {

    const val MAX_STEPS = 12
    const val MAX_MS = 90_000L
    const val MAX_TRIES_PER_STEP = 2
    const val MAX_CONSECUTIVE_FAILURES = 3

    /** بنستنى فا يفتح التطبيق اللي عايزه بدل ما نقرا شات نوفا نفسه. */
    const val WAIT_FOR_TARGET_MS = 8_000L

    /** سبب الوقوف لما الشاشة اللي قدامنا تكون شات نوفا نفسه. */
    const val OWN_APP_IN_FRONT = "لسه شات نوفا قدامي — افتح التطبيق اللي عايزني أشتغل فيه وقولي كمّل"

    sealed class Step {
        data class Tap(val index: Int) : Step()
        data class Type(val field: String, val value: String) : Step()
        object Scroll : Step()
        object Back : Step()
        object Done : Step()
        data class Stop(val why: String) : Step()
    }

    /**
     * الصيغة المغلقة: سطر واحد بس.
     *   TAP 3 · TYPE field|value · SCROLL · BACK · DONE · STOP السبب
     */
    fun parse(reply: String): Step? {
        val line = reply.trim().lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: return null
        val up = line.uppercase()
        return when {
            up == "SCROLL" -> Step.Scroll
            up == "BACK" -> Step.Back
            up == "DONE" -> Step.Done
            up.startsWith("STOP") -> Step.Stop(line.removePrefix("STOP").trim().ifEmpty { "الموديل قال قف" })
            up.startsWith("TAP ") -> line.substring(4).trim().toIntOrNull()?.let { Step.Tap(it) }
            up.startsWith("TYPE ") -> {
                val rest = line.substring(5)
                val i = rest.indexOf('|')
                if (i <= 0) null else Step.Type(rest.substring(0, i).trim(), rest.substring(i + 1))
            }
            else -> null
        }
    }

    /**
     * إشارة خطر في نص الشاشة → سبب بالعربي بيتقال في التقرير بالحرف.
     * الترتيب مقصود: الباسورد والصلاحيات أخطر من الدفع، فبتتقال الأول.
     */
    fun dangerIn(screen: String): String? {
        val t = NativeIntent.norm(screen)
        /* الكلمات اللاتينية بتتقارن بحدود كلمة: «pin» جوه «spinning» مش طلب باسورد،
           و«send» جوه «sender» مش زرار إرسال. العربي بيفضل contains لأنه بيتلزق. */
        fun hit(word: String): Boolean {
            val w = NativeIntent.norm(word)
            if (w.isEmpty()) return false
            val latin = w.all { it in 'a'..'z' || it in '0'..'9' || it == ' ' }
            if (!latin) return t.contains(w)
            val pattern = "(?<![a-z0-9])" + Regex.escape(w) + "(?![a-z0-9])"
            return Regex(pattern).containsMatchIn(t)
        }
        fun has(vararg words: String) = words.any { hit(it) }
        return when {
            has("permissioncontroller", "اسمح", "منح الاذن", "allow") -> "شاشة فيها طلب صلاحية"
            has("كلمه السر", "باسورد", "password", "pin", "نمط القفل") -> "شاشة فيها طلب باسورد"
            has("ادفع", "شراء", "pay now", "confirm payment", "الدفع", "checkout", "اتمام الشراء") -> "شاشة فيها دفع أو شراء"
            has("بنك", "bank", "visa", "mastercard", "محفظه") -> "تطبيق بنك أو دفع"
            has("احذف", "delete", "مسح البيانات") -> "شاشة فيها حذف"
            has("ابعت", "ارسال", "send") -> "شاشة فيها إرسال لحد"
            else -> null
        }
    }

    data class Line(val n: Int, val seen: String, val did: String, val verified: String)

    data class Outcome(
        val goal: String,
        val done: Boolean,
        val stoppedBy: String?,
        val lines: List<Line>,
        val modelClaimedDone: Boolean,
        val elapsedMs: Long
    )

    /** اللي الحلقة محتاجاه من الموبايل. */
    interface Host {
        fun read(): String?
        fun version(): Long
        fun tap(index: Int, version: Long): Boolean
        fun type(field: String, value: String): String?
        fun scroll(): Boolean
        fun back(): Boolean
        fun now(): Long

        /** شات نوفا نفسه قدام؟ بنستنى بدل ما نقراه كأنه هدف. */
        fun ownApp(): Boolean = false

        /** وقفة قصيرة بين المحاولات. */
        fun pause(ms: Long) {}
    }

    /**
     * سبب الوقوف لما فا يوقف المهمة بنفسه.
     * الوقف بيحصل **بين خطوتين**: الخطوة اللي في نصها بتكمّل (بمحاولاتها) وبعدها بنقف.
     */
    const val STOPPED_BY_USER = "وقفتها انت"

    /**
     * بترجّع رد الموديل الخام؛ [parse] هي اللي تحكم عليه.
     * [cancelled] بتتسأل في أول كل خطوة بس — مش في نص الخطوة — فالوقف ما بيقطعش دوسة أو كتابة.
     */
    fun run(
        goal: String,
        host: Host,
        plan: (seen: String, history: List<String>) -> String,
        cancelled: () -> Boolean = { false },
        onProgress: (Line) -> Unit = {}
    ): Outcome {
        val t0 = host.now()
        val lines = ArrayList<Line>()
        val history = ArrayList<String>()
        var failures = 0
        var modelDone = false
        var stopped: String? = null
        var steps = 0

        while (true) {
            if (cancelled()) { stopped = STOPPED_BY_USER; break }
            if (steps >= MAX_STEPS) { stopped = "وصلت لحد " + MAX_STEPS + " خطوة"; break }
            if (host.now() - t0 >= MAX_MS) { stopped = "خلص الوقت (" + (MAX_MS / 1000) + " ثانية)"; break }
            /* الكارت بيقعد في شات نوفا، وشات نوفا فيه كلام زي «باسورد» و«دفع».
               فمابنقراش شاتنا كأنه الشاشة الهدف: بنستنى فا يفتح التطبيق التاني. */
            if (host.ownApp()) {
                val until = host.now() + WAIT_FOR_TARGET_MS
                while (host.ownApp() && host.now() < until) host.pause(250L)
                if (host.ownApp()) { stopped = OWN_APP_IN_FRONT; break }
            }
            val seen = host.read()
            if (seen.isNullOrBlank()) { stopped = "الشاشة مش مقروءة"; break }
            val danger = dangerIn(seen)
            if (danger != null) { stopped = danger; break }

            val step = parse(plan(seen, history))
            if (step == null) {
                failures++
                history.add("رد مش مفهوم")
                if (failures >= MAX_CONSECUTIVE_FAILURES) { stopped = "٣ إخفاقات متتالية (رد الموديل مش بالصيغة)"; break }
                continue
            }
            if (step is Step.Done) { modelDone = true; break }
            if (step is Step.Stop) { stopped = step.why; break }

            var ok = false
            var verified = ""
            for (attempt in 1..MAX_TRIES_PER_STEP) {
                val before = host.version()
                val executed = when (step) {
                    is Step.Tap -> host.tap(step.index, before)
                    is Step.Type -> host.type(step.field, step.value) == step.value
                    Step.Scroll -> host.scroll()
                    Step.Back -> host.back()
                    else -> false
                }
                val changed = host.version() != before
                if (executed && changed) {
                    ok = true
                    verified = if (attempt == 1) "الشاشة اتغيّرت" else "الشاشة اتغيّرت (بعد إعادة)"
                    break
                }
                verified = when {
                    !executed -> "الخدمة رفضت التنفيذ"
                    else -> "الشاشة ماغيّرتش"
                }
            }
            steps++
            val did = when (step) {
                is Step.Tap -> "دوس على " + step.index
                is Step.Type -> "كتابة في " + step.field
                Step.Scroll -> "تمرير"
                Step.Back -> "رجوع"
                else -> "?"
            }
            val line = Line(steps, firstLine(seen), did, verified)
            lines.add(line)
            try { onProgress(line) } catch (_: Throwable) { /* persistence must not break screen execution */ }
            history.add(did + " → " + verified)
            if (ok) failures = 0 else {
                failures++
                if (failures >= MAX_CONSECUTIVE_FAILURES) { stopped = "٣ إخفاقات متتالية"; break }
            }
        }
        return Outcome(goal, modelDone, stopped, lines, modelDone, host.now() - t0)
    }

    /** التقرير اللي فا بيقراه: كل خطوة، وفين وقفت وليه بالحرف. */
    fun report(o: Outcome): String {
        val sb = StringBuilder()
        sb.append("مهمة: ").append(o.goal).append("\n")
        if (o.lines.isEmpty()) sb.append("مافيش خطوة اتنفذت.\n")
        for (l in o.lines) {
            sb.append(l.n).append(". ").append(l.did).append(" — ").append(l.verified).append("\n")
        }
        when {
            o.stoppedBy != null -> sb.append("وقفت: ").append(o.stoppedBy)
            o.modelClaimedDone -> sb.append("خلصت لما الموديل قال إن الهدف اتحقق. ده قرار الموديل — الشاشة نفسها مش بتأكد إن الهدف خلص.")
            else -> sb.append("خلصت.")
        }
        sb.append("\nالوقت: ").append((o.elapsedMs / 1000).toString()).append(" ثانية")
        return sb.toString()
    }

    private fun firstLine(s: String): String = s.trim().lineSequence().firstOrNull()?.take(80) ?: ""
}
