package com.builder.htmlapp.engine.queue

/**
 * مصدر الأمر: بولينج دلوقت، وسوكت بعدين.
 *
 * الحلقة مابتشوفش الشبكة، فتبديل البولينج بسوكت (Durable Object) هو كلاس جديد بيقول
 * «الأمر الجاي إيه» — مش إعادة كتابة. والسوكت اللي بيقع بيرجع للبولينج جواه.
 */
interface CommandSource {
    /** الأمر الجاي. البولينج بيرجع على طول لما مفيش أمر، والسوكت بيستنى الحدث. */
    fun next(): CommandQueueClient.Pending
}

/** البولينج: GET /pending كل لفة، والبلاغ على /result. ده اللي بيشتغل لما السوكت يقع. */
class PollingSource(private val client: CommandQueueClient) : CommandSource, CommandSink {
    override fun next(): CommandQueueClient.Pending = client.pending()
    override fun report(id: Long, ok: Boolean, output: String): Boolean = client.result(id, ok, output)
}

/**
 * حلقة الطابور: تسأل، تنفّذ، تبلّغ، وتنام.
 *
 * القواعد:
 *  - أمر واحد في اللفة، والبلاغ بيتبعت في [CommandRunner] مش هنا.
 *  - «مفيش أمر» مش خطأ: الحلقة بتنخفض للوتيرة البطيئة وبترجع تسأل.
 *  - التوكن المرفوض بيوقف الحلقة (مفيش فايدة من سؤال مرفوض كل ٦٠ ثانية)، واللي فوق بيقرر
 *    يوقف الإشعار ويقول لفا.
 *  - أي فشل شبكة = انتظار أطول، مش حلقة إعادة محاولة سريعة.
 */
class QueueLoop(
    private val source: CommandSource,
    private val runner: CommandRunner,
    private val idleMs: Long,
    private val busyMs: Long,
    private val failedMs: Long = idleMs,
    private val sleep: (Long) -> Unit,
    private val stillWanted: () -> Boolean = { true },
    private val onEvent: (String) -> Unit = {}
) {

    /** نتيجة لفة واحدة. */
    enum class Step { RAN, IDLE, UNAUTHORIZED, FAILED }

    fun tick(): Step {
        val p = source.next()
        return when (p) {
            is CommandQueueClient.Pending.One -> {
                val out = runner.handle(p.command)
                onEvent("ran id=" + p.command.id + " ok=" + out.ok + " posted=" + out.posted)
                Step.RAN
            }
            is CommandQueueClient.Pending.Empty -> {
                onEvent("idle")
                Step.IDLE
            }
            is CommandQueueClient.Pending.Unauthorized -> {
                onEvent("unauthorized: " + p.error)
                Step.UNAUTHORIZED
            }
            is CommandQueueClient.Pending.Failed -> {
                onEvent("failed: " + p.reason)
                Step.FAILED
            }
        }
    }

    /** بتلف لحد ما حد يطلب الوقوف، أو لحد [maxSteps]. بترجع عدد اللفات. */
    fun run(maxSteps: Int = Int.MAX_VALUE): Int {
        var n = 0
        while (n < maxSteps && stillWanted()) {
            val step = tick()
            n++
            if (step == Step.UNAUTHORIZED) return n
            if (n >= maxSteps || !stillWanted()) break
            val wait = when (step) {
                Step.RAN -> busyMs
                Step.IDLE -> idleMs
                Step.FAILED -> failedMs
                Step.UNAUTHORIZED -> idleMs
            }
            sleep(wait)
        }
        return n
    }

    companion object {
        /** فيه أمر حالًا: اسأل تاني بسرعة، يمكن فيه واحد وراه. */
        const val BUSY_MS = 2_000L

        /** مفيش أمر: ٦٠ ثانية = ١٤٤٠ طلب في اليوم. أبطأ من السوكت، بس البطارية بتستحمل. */
        const val IDLE_MS = 60_000L

        /** فشل شبكة أو رد غير مفهوم: نفس الانتظار، مش حلقة إعادة محاولة. */
        const val FAILED_MS = 60_000L
    }
}
