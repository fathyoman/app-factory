package com.builder.htmlapp.engine

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * فعل حقيقي في نوفا، موصوف بالتصنيف والمورد ونوع الفعل.
 *
 * التعريف هنا مش تنفيذ: التنفيذ بيوصل من الطبقة الأصلية (الـbridge) في [NovaActions.invoke]،
 * واللي بيعمل الفعل بيتنادى في مكان واحد بس، بعد ما البوابة تقول سماح.
 */
class NovaAction(
    val id: String,
    val category: GateCategory,
    val effect: GateEffect = GateEffect.EXECUTE,
    val label: String = "",
    /**
     * الفعل بيسأل أول مرة لكل مورد، حتى لو التصنيف حالته «مسموح».
     *
     * السبب: قراءة صفحة من أي موقع هي الحاجة اللي فتحي طلبها، وتصنيف الويب افتراضيًا مسموح
     * (علشان جيميني وجيت هاب والموديلات ما يسألوش كل مرة). من غير العلم ده، أي صفحة في أي
     * رسالة تفتح الباب من غير ما حد يشوف المضيف. القاعدة اللي بتتكتب من جواب «دايماً» بتفضل
     * على المضيف نفسه بس، فالمرة الجاية ما بتسألش.
     */
    val askUnlessRule: Boolean = false,
    /* المورد آخر وسيط عن قصد: كل الفعالين الموجودين بيبعتوه لامدا في الآخر، ولو حطينا حاجة
       بعده اللغو بيمسكها وكل نداء قديم بيتكسر. */
    /** المورد اللي الفعل بيلمسه، من وسايط الفعل (مسار، حزمة، رقم، أداة). */
    val resource: (Map<String, String>) -> String = { "*" }
)

/**
 * مسودة رسالة: نوفا بتجهز النص والمستلم وتفتح شاشة الإرسال، وصاحب الجهاز هو اللي يدوس إرسال.
 * ده الفعل الوحيد المسموح لأي أداة إرسال في نوفا (قاعدة «ما تبعتش بدالي»).
 */
data class SendDraft(val action: String, val target: String, val body: String, val subject: String = "") {
    fun summary(): String = when (action) {
        "send_sms" -> "مسودة SMS لـ$target"
        "send_whatsapp" -> "مسودة واتساب لـ$target"
        "send_email" -> "مسودة إيميل لـ$target"
        "share" -> "مشاركة"
        else -> "مسودة $action"
    }
}

/** الفعل نفسه. بيرجع true لو نجح. */
fun interface Commit {
    fun run(): Boolean
}

/** فعل بيرجع نص بيتعرض في الصفحة (أدوات الجهاز مثلًا). */
fun interface TextBody {
    fun run(): String
}

/** استلام مسودة إرسال: الطبقة الأصلية بتفتح شاشة الإرسال من هنا. */
fun interface DraftSink {
    fun hand(draft: SendDraft)
}

sealed class NovaOutcome {
    /** الفعل اتنفّذ. [ok] من الفعل نفسه. */
    data class Ran(val ok: Boolean) : NovaOutcome()

    /** إرسال: اتعملت مسودة، والفعل ما اتنفذش ومش هيتنفذ من نوفا. */
    data class Drafted(val draft: SendDraft) : NovaOutcome()

    /**
     * محتاج موافقة. مفيش أي حاجة اتنفذت. [id] و[token] بيتقدموا لـ[answer]، والجواب بيترفض لو
     * الـtoken مش بتاع نفس الفعل أو لو [expiresAt] عدّى.
     */
    data class NeedsApproval(
        val id: String,
        val question: GateQuestion,
        val token: String = "",
        val expiresAt: Long = 0L
    ) : NovaOutcome()

    /** صاحب الجهاز وافق على أداة بترجع نص: الصفحة تعيد النداء، والسماح بيتمشّى مرة واحدة. */
    object Granted : NovaOutcome()

    /** صاحب الجهاز رفض، أو السؤال مش موجود. */
    data class Denied(val why: String) : NovaOutcome()

    /** ممنوع بقاعدة أو بتصنيف. */
    data class Blocked(val why: String) : NovaOutcome()

    /** فعل مش معروف. ما بيتنفذش. */
    data class Unknown(val id: String) : NovaOutcome()
}

/**
 * المكان الوحيد اللي فيه ترتيب التنفيذ في نوفا:
 *
 *   1. الفعل معروف؟ لأ → مفيش تنفيذ.
 *   2. إرسال؟ → مسودة بس. الـcommit ما بيتنادىش أبداً، حتى لو التصنيف مسموح بقاعدة دايمة.
 *   3. البوابة بتحكم → ممنوع: مفيش تنفيذ. بيسأل: سؤال بيتسجل، ومفيش تنفيذ لحد الجواب.
 *   4. مسموح (أو الجواب كان «مرة واحدة»/«دايماً») → الـcommit بيتنادى مرة واحدة هنا.
 *
 * الأدوات مش بتقرر ولا بتسأل ولا بتتنفذ لوحدها: كل واحدة بتبلّغ عن تصنيفها وموردها وبس.
 */
class NovaActions(
    private val gate: PermissionGate,
    private val log: ActionLog? = null,
    actions: List<NovaAction> = NovaCatalog.all,
    /** الساعة بتتقدم من بره، عشان الصلاحية تتحسب على البنش. */
    private val now: () -> Long = { System.currentTimeMillis() }
) {

    companion object {
        const val MAX_PENDING = 32
    }

    private class Pending(
        val action: NovaAction,
        val resource: String,
        /** null: أداة بترجع نص — مفيش تنفيذ مؤجل، الصفحة هي اللي بتعيد النداء بعد الموافقة. */
        val commit: Commit?,
        /** الوسايط اللي المستخدم شافها ووافق عليها بالظبط. */
        val args: Map<String, String> = emptyMap(),
        /**
         * اللي بيحصل بعد الموافقة لما اللي اتسأل عنه مش الـcommit: مسودة إرسال مثلًا، اللي لازم
         * تتقدم للصفحة مش تتنفذ.
         */
        val approve: (() -> NovaOutcome)? = null,
        /** بصمة الفعل + وقت انتهاء السؤال: الجواب لازم يطابقهم. */
        val ticket: GateTicket.Ticket
    )

    private val byId: Map<String, NovaAction> = actions.associateBy { it.id }
    private val pending = ConcurrentHashMap<String, Pending>()
    /**
     * سماح مرة واحدة لكل (فعل، وسايط بالظبط)، بيتاكل أول ما الفعل يتنفذ.
     * المفتاح فيه بصمة الوسايط، فموافقة على أمر جهاز واحد ما بتفتحش الباب لأمر تاني بنفس الأداة.
     */
    private val permits = ConcurrentHashMap<String, Int>()
    private val seq = AtomicLong(0)

    fun actions(): List<NovaAction> = byId.values.toList()

    fun action(id: String): NovaAction? = byId[id]

    /** عدد الأسئلة المعلّقة (اللي مستنية جواب). */
    fun pendingCount(): Int = pending.size

    /**
     * بيدخل فعل من البوابة. [commit] بيتنادى بس لو البوابة رجعت سماح، أو بعد ما صاحب الجهاز
     * يوافق في [answer]. بيرجع اللي حصل بالظبط، ومفيش استثناء بيطلع من هنا.
     */
    fun invoke(
        id: String,
        args: Map<String, String>,
        commit: Commit,
        onDraft: DraftSink = DraftSink { },
        permitOnly: Boolean = false,
        /**
         * طلب صاحب الجهاز بكلامه، لو الطبقة اللي فوق عندها. لو موجود، أي وسيط بيقول الفعل رايح فين
         * ولازم يكون اتقال فيه، وإلا بيتسأل. فاضي = مفيش مقارنة (نداء من مكان مش معاه الطلب).
         */
        request: String = ""
    ): NovaOutcome {
        val action = byId[id] ?: return NovaOutcome.Unknown(id)
        val resource = try {
            action.resource(args).trim().ifEmpty { "*" }
        } catch (t: Throwable) {
            "*"
        }

        // قاعدة «ما تبعتش بدالي»: مفيش تنفيذ لإرسال، مهما كانت البوابة مسموحة.
        if (action.category == GateCategory.SEND) {
            val d = gate.decide(action.category, resource, action.effect, args)
            if (d.state == GateState.BLOCKED) {
                log?.record(id, resource, ActionLog.Outcome.REFUSED, d.why)
                return NovaOutcome.Blocked(d.why)
            }
            /* الوجهة لازم تكون من كلامه: مسودة لمستلم جاي من الشاشة مش حاجة هو طلبها. */
            val untraced = untracedFor(request, args)
            if (untraced.isNotEmpty()) {
                return ask(action, resource, commit, permitOnly, args, untraced) {
                    handDraft(id, resource, args, onDraft)
                }
            }
            return handDraft(id, resource, args, onDraft)
        }

        // سماح اتمنح قبل كده لنفس الفعل ونفس المورد: بيمشي مرة واحدة من غير سؤال تاني.
        if (consumePermit(id, args)) {
            log?.record(id, resource, ActionLog.Outcome.OK, "سماح مرة واحدة")
            return run(action, resource, commit, "سماح مرة واحدة")
        }

        val untraced = untracedFor(request, args)
        if (untraced.isNotEmpty()) return ask(action, resource, commit, permitOnly, args, untraced)

        val decision = gate.decide(action.category, resource, action.effect, args)
        if (decision.state == GateState.BLOCKED) {
            log?.record(id, resource, ActionLog.Outcome.REFUSED, decision.why)
            return NovaOutcome.Blocked(decision.why)
        }
        /* فعل بيسأل أول مرة لكل مورد: مفيش قاعدة على المورد ده يعني سؤال، مهما كان التصنيف. */
        if (action.askUnlessRule && decision.rule < 0) {
            return ask(action, resource, commit, permitOnly, args, emptyList())
        }
        if (decision.state == GateState.ASK) {
            return ask(action, resource, commit, permitOnly, args, emptyList())
        }

        return run(action, resource, commit, "مسموح")
    }

    /**
     * جواب صاحب الجهاز على سؤال معلّق. «دايماً» بتتحول لقاعدة دايمة قبل التنفيذ،
     * فالمرة الجاية مش هتسأل. الرفض بينفّذ ولا حاجة.
     */
    fun answer(id: String, token: String, answer: GateAnswer): NovaOutcome {
        pruneExpired()
        val p = pending[id] ?: return NovaOutcome.Denied("مفيش سؤال بالرقم ده، أو انتهت صلاحيته")
        /* الجواب لازم يكون للسؤال ده بالظبط، وفي وقته. رقم لوحده مش كفاية.
           السؤال ما بيتحرقش بجواب غلط: اللي مش مطابق بيترفض والسؤال بيفضل مستني صاحبه. */
        if (!GateTicket.accepts(p.ticket, token, now())) {
            log?.record(p.action.id, p.resource, ActionLog.Outcome.DENIED, "جواب مش مطابق للسؤال")
            return NovaOutcome.Denied("الجواب مش مطابق للسؤال ده، أو السؤال انتهت صلاحيته. اطلب الفعل تاني.")
        }
        pending.remove(id)
        if (answer == GateAnswer.REJECT) {
            log?.record(p.action.id, p.resource, ActionLog.Outcome.DENIED, "المستخدم رفض")
            return NovaOutcome.Denied("مرفوض")
        }
        /* سؤال عن قيمة مش من كلامه مش سؤال عن تصنيف: الموافقة عليه بتغطي الفعل ده بس، ومفيش
           قاعدة دايمة بتتكتب منه، لأن القيمة اللي جاية من الشاشة مش قاعدة. */
        p.approve?.let { it() }?.let { return it }
        /* «دايماً» بنفس ضيق «مرة واحدة»: قاعدة على نفس الوسايط بالظبط، مش على الأداة كلها. */
        if (answer == GateAnswer.ALWAYS) gate.remember(p.action.category, p.resource, GateState.ALLOWED, p.args)
        val commit = p.commit
        if (commit == null) {
            // أداة بترجع نص: بنمنح سماح مرة واحدة، والصفحة بتعيد النداء فتتنفذ وترجع نصها.
            permits[permitKey(p.action.id, p.args)] = 1
            log?.record(p.action.id, p.resource, ActionLog.Outcome.OK, "سماح، والصفحة هتعيد النداء")
            return NovaOutcome.Granted
        }
        return run(p.action, p.resource, commit, if (answer == GateAnswer.ALWAYS) "مسموح دايماً" else "مسموح مرة واحدة")
    }

    /** مسودة الإرسال: بتتقدم للصفحة، والفعل نفسه ما بيتنفذش من هنا أبداً. */
    private fun handDraft(id: String, resource: String, args: Map<String, String>, onDraft: DraftSink): NovaOutcome {
        val draft = SendDraft(
            action = id,
            target = resource,
            body = args["text"] ?: args["body"] ?: "",
            subject = args["subject"] ?: ""
        )
        log?.record(id, resource, ActionLog.Outcome.OK, "مسودة بس، مفيش إرسال")
        onDraft.hand(draft)
        return NovaOutcome.Drafted(draft)
    }

    /** الوسايط اللي بتقول الفعل رايح فين ومش من كلام صاحب الجهاز. */
    private fun untracedFor(request: String, args: Map<String, String>): List<Pair<String, String>> =
        if (request.isBlank()) emptyList() else Provenance.untraced(request, args)

    /** سؤال واحد، بالسبب اللي خلّاه يتسأل: وسيط مش من كلامه، أو تصنيف البوابة بيسأل. */
    private fun ask(
        action: NovaAction,
        resource: String,
        commit: Commit,
        permitOnly: Boolean,
        args: Map<String, String>,
        untraced: List<Pair<String, String>>,
        onApprove: (() -> NovaOutcome)? = null
    ): NovaOutcome {
        pruneExpired()
        if (pending.size >= MAX_PENDING) {
            log?.record(action.id, resource, ActionLog.Outcome.DENIED, "أسئلة كتير معلّقة")
            return NovaOutcome.Denied("فيه أسئلة كتير مستنية موافقة. خلّصها الأول.")
        }
        val qid = "gate-" + seq.incrementAndGet()
        val ticket = GateTicket.Ticket(qid, GateTicket.hash(action.id, resource, args), now() + GateTicket.TTL_MS)
        pending[qid] = Pending(action, resource, if (permitOnly) null else commit, args.toMap(), onApprove, ticket)
        log?.record(action.id, resource, ActionLog.Outcome.DENIED,
            if (untraced.isEmpty()) "مستني موافقة" else "مستني موافقة: مش من كلام المستخدم")
        val note = if (untraced.isEmpty()) "" else Provenance.why(untraced)
        return NovaOutcome.NeedsApproval(
            qid, GateQuestion(action.id, action.category, resource, action.effect, args, note),
            ticket.hash, ticket.expiresAt)
    }

    private fun permitKey(id: String, args: Map<String, String>): String =
        id + "|" + PermissionGate.fingerprint(args)

    /** بياخد السماح لو موجود. مرة واحدة بس، ومحدش يقدر يستخدمه مرتين. */
    private fun consumePermit(id: String, args: Map<String, String>): Boolean {
        val key = permitKey(id, args)
        while (true) {
            val n = permits[key] ?: return false
            if (n <= 1) {
                if (permits.remove(key, n)) return true
            } else {
                if (permits.replace(key, n, n - 1)) return true
            }
        }
    }

    /** الأسئلة اللي عدّى وقتها مابتستناش جواب: بتتشال، وأي جواب عليها بيترفض. */
    fun pruneExpired() {
        val t = now()
        val it = pending.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            if (!GateTicket.fresh(e.value.ticket, t)) it.remove()
        }
    }

    /** بيصفّي الأسئلة المعلّقة. مثلاً لما الصفحة تتعاد. */
    fun dropPending() {
        pending.clear()
        permits.clear()
    }

    private fun run(action: NovaAction, resource: String, commit: Commit, why: String): NovaOutcome {
        val ok = try {
            commit.run()
        } catch (t: Throwable) {
            log?.record(action.id, resource, ActionLog.Outcome.FAILED, t.javaClass.simpleName)
            return NovaOutcome.Ran(false)
        }
        log?.record(action.id, resource, if (ok) ActionLog.Outcome.OK else ActionLog.Outcome.FAILED, why)
        return NovaOutcome.Ran(ok)
    }
}

/**
 * الأفعال الحقيقية اللي في نوفا النهاردة، واللي البوابة بتحكم عليها.
 * كل واحدة ليها مستدعى في الطبقة الأصلية (شوف MainActivity / AccessApi).
 */
object NovaCatalog {

    const val SHARE = "share"
    const val SEND_SMS = "send_sms"
    const val SEND_WHATSAPP = "send_whatsapp"
    const val SEND_EMAIL = "send_email"
    const val SAVE_FILE = "save_file"
    const val READ_FILE = "read_file"
    const val DOWNLOAD_MODEL = "download_model"
    const val DEVICE_COMMAND = "device_command"
    const val OPEN_APP = "open_app"
    /** فتح شاشة الاتصال برقم جاهز: زي فتح تطبيق، مفيش مكالمة بتطلع منه. */
    const val DIAL = "dial"
    /** مكالمة فعلية: تصنيف «أوامر» يعني سؤال كل مرة، ومحتاجة صلاحية الاتصال كمان. */
    const val PLACE_CALL = "place_call"
    /** فتح الكاميرا لصورة واحدة: مفيش ملف بيتحفظ برة مجلد الكاش بتاع التطبيق. */
    const val CAPTURE_PHOTO = "capture_photo"
    const val WEB_FETCH = "web_fetch"
    /** قراءة صفحة من أي مضيف (مش قايمة المضيفين المسموحين): بتسأل أول مرة لكل مضيف. */
    const val READ_PAGE = "read_page"
    /** الكتابة في خانة جوه تطبيق تاني: كل كتابة فعل لوحده، وبتسأل المستخدم كل مرة. */
    const val TYPE_INTO_FIELD = "type_into_field"

    val all: List<NovaAction> = listOf(
        NovaAction(SHARE, GateCategory.SEND, GateEffect.EXECUTE, "مشاركة نص من الصفحة") { "share" },
        NovaAction(SEND_SMS, GateCategory.SEND, GateEffect.EXECUTE, "رسالة SMS") { it["target"].orEmpty() },
        NovaAction(SEND_WHATSAPP, GateCategory.SEND, GateEffect.EXECUTE, "رسالة واتساب") { it["target"].orEmpty() },
        NovaAction(SEND_EMAIL, GateCategory.SEND, GateEffect.EXECUTE, "إيميل") { it["target"].orEmpty() },
        NovaAction(SAVE_FILE, GateCategory.FILES, GateEffect.WRITE, "حفظ ملف في التنزيلات") { "downloads" },
        NovaAction(READ_FILE, GateCategory.FILES, GateEffect.READ, "قراءة ملف") { it["path"].orEmpty() },
        NovaAction(DOWNLOAD_MODEL, GateCategory.FILES, GateEffect.WRITE, "تنزيل موديل") { it["model"].orEmpty() },
        NovaAction(DEVICE_COMMAND, GateCategory.COMMANDS, GateEffect.EXECUTE, "أمر على الجهاز") { it["tool"].orEmpty() },
        NovaAction(OPEN_APP, GateCategory.APPS, GateEffect.EXECUTE, "فتح تطبيق") { it["pkg"].orEmpty() },
        /* الاتصال شاشة بتتفتح، فتصنيفه زي فتح تطبيق. المكالمة نفسها أمر على الجهاز: سؤال كل مرة. */
        NovaAction(DIAL, GateCategory.APPS, GateEffect.EXECUTE, "فتح شاشة الاتصال برقم") { it["number"].orEmpty() },
        NovaAction(PLACE_CALL, GateCategory.COMMANDS, GateEffect.EXECUTE, "مكالمة فعلية") { it["number"].orEmpty() },
        NovaAction(CAPTURE_PHOTO, GateCategory.APPS, GateEffect.EXECUTE, "فتح الكاميرا لصورة") { "camera" },
        NovaAction(WEB_FETCH, GateCategory.WEB, GateEffect.READ, "قراءة صفحة ويب") { it["host"].orEmpty() },
        /* مضيف بره القايمة: أول مرة بيسأل، وجواب «دايماً» بيبقى قاعدة على المضيف ده وحده. */
        NovaAction(READ_PAGE, GateCategory.WEB, GateEffect.READ, "قراءة صفحة من مضيف جديد", askUnlessRule = true) { it["host"].orEmpty() },
        /* تصنيف «أوامر» معناه سؤال كل مرة (نفس افتراضي أوامر الشل)، فمفيش قاعدة دايمة بتخليها تعدي. */
        NovaAction(TYPE_INTO_FIELD, GateCategory.COMMANDS, GateEffect.WRITE, "كتابة في خانة جوه تطبيق تاني") { it["field"].orEmpty() }
    )
}

/**
 * البوابة اللي الطبقة الأصلية بتكلّمها. بتتركّب مرة واحدة عند بداية النشاط، وكل نداء من الصفحة
 * بيعدي من هنا. لو ما اتركّبتش، كل فعل بيترفض: مفيش تنفيذ قبل البوابة.
 */
object NovaGate {

    @Volatile
    private var actions: NovaActions? = null

    @Volatile
    private var gate: PermissionGate? = null

    /** بيركّب البوابة: قراءة وحفظ القواعد الدايمة، وسجل الأفعال. */
    @JvmStatic
    @Synchronized
    fun install(from: GateLoad, to: GateSave, log: ActionLog? = null) {
        val g = PermissionGate(from, to)
        gate = g
        actions = NovaActions(g, log)
    }

    @JvmStatic
    fun installed(): Boolean = actions != null

    /** بوابة القواعد، للعرض والتعديل من الواجهة. null لو ما اتركّبتش. */
    @JvmStatic
    fun gate(): PermissionGate? = gate

    /** وسايط فعل من أزواج (اسم، قيمة)، عشان نداء جافا يفضل سطر واحد. */
    @JvmStatic
    fun args(vararg pairs: String): Map<String, String> {
        val m = LinkedHashMap<String, String>()
        var i = 0
        while (i + 1 < pairs.size) {
            m[pairs[i]] = pairs[i + 1]
            i += 2
        }
        return m
    }

    /**
     * نفس [invoke] لكن للأدوات اللي بترجع نص للصفحة (زي أدوات الجهاز): النص بيتحول لجواب واحد،
     * والتنفيذ لسه في مكان واحد. أي حاجة غير السماح بترجع نص بيتعرض، ومفيش تنفيذ.
     */
    @JvmStatic
    fun gatedText(id: String, args: Map<String, String>, body: TextBody): String {
        val a = actions ?: return "مرفوض: البوابة مش متركّبة"
        var out = ""
        val r = a.invoke(id, args, Commit { out = body.run(); true }, DraftSink { }, permitOnly = true)
        return when (r) {
            is NovaOutcome.Ran -> out
            is NovaOutcome.NeedsApproval -> "محتاج موافقة: " + r.question.text()
            is NovaOutcome.Blocked -> "ممنوع: " + r.why
            is NovaOutcome.Denied -> "مرفوض: " + r.why
            is NovaOutcome.Drafted -> ""
            NovaOutcome.Granted -> "اتوافق عليها. أعد النداء."
            is NovaOutcome.Unknown -> "أداة مش معروفة: " + id
        }
    }

    /** للأفعال اللي مش إرسال: مفيش مسودة تتنادى. */
    @JvmStatic
    fun invoke(id: String, args: Map<String, String>, commit: Commit): NovaOutcome =
        invoke(id, args, commit, DraftSink { })

    @JvmStatic
    fun invoke(id: String, args: Map<String, String>, commit: Commit, onDraft: DraftSink): NovaOutcome {
        val a = actions ?: return NovaOutcome.Denied("البوابة مش متركّبة: مفيش تنفيذ")
        return a.invoke(id, args, commit, onDraft)
    }

    @JvmStatic
    fun answer(id: String, token: String, answer: GateAnswer): NovaOutcome {
        val a = actions ?: return NovaOutcome.Denied("البوابة مش متركّبة: مفيش تنفيذ")
        return a.answer(id, token, answer)
    }

    /** للتستات ولإعادة التركيب بعد تغيير الإعدادات. */
    @JvmStatic
    @Synchronized
    fun reset() {
        actions?.dropPending()
        actions = null
        gate = null
    }
}
