package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.Risk
import com.builder.htmlapp.engine.ToolSkill
import org.json.JSONObject

/**
 * البحث في مكتبة الكتب من الشات الأصلي.
 *
 * العيب اللي الملف ده بيقفله: مسار الكتب كان موجود في [com.builder.htmlapp.localbrain.NovaBrain]
 * بس — يعني في الصفحة. الشل الكوتلن ماعندهوش ولا أداة واحدة بتلمس فهرس الكتب، فالسؤال كان
 * بيتجاوب من الموديل لوحده، وفا يشوف «ما فيش كتب على التطبيق».
 */
object NativeBookSkills {

    const val ID = "search_books"
    const val ARG_QUERY = "query"

    /** نتيجة البحث: مقاطع، أو سبب واضح. [inBooks] = فيه مقطع فعلًا. */
    data class Outcome(val inBooks: Boolean, val text: String, val reason: String)

    /**
     * الأداة نفسها. [lookup] بيرجّع JSON زي اللي [com.builder.htmlapp.brain.BrainAnswer] بيطلّعه،
     * فالمعالجة كلها بتتختبر من غير أندرويد ولا قاعدة.
     */
    fun build(lookup: (String) -> String): ToolSkill = object : ToolSkill {
        override val id: String get() = ID

        override val description: String
            get() = "ابحث في مكتبة الكتب المحمّلة على الموبايل. الوسيط " + ARG_QUERY +
                " هو السؤال أو الكلمات. استخدمها لأي سؤال عن الكتب أو الاقتباسات أو مؤلف قبل ما تجاوب " +
                "من معرفتك انت."

        /* قراءة بحتة: مفيش كتابة ولا إرسال ولا فلوس. */
        override fun risk(args: Map<String, String>): Risk = Risk.SAFE

        override fun execute(args: Map<String, String>): Pair<Boolean, String> {
            val q = (args[ARG_QUERY] ?: "").trim()
            if (q.isEmpty()) return false to "مفيش كلمة أدوّر بيها."
            val out = try {
                outcomeOf(lookup(q))
            } catch (t: Throwable) {
                return false to ("البحث في الكتب وقع: " + t.javaClass.simpleName)
            }
            return out.inBooks to out.text
        }
    }

    /**
     * بيفك JSON البحث. كل حالة ليها كلمة مختلفة عن قصد: «مفيش في الكتب» حاجة، و«الكتب مش منزّلة»
     * حاجة تانية، و«البحث وقع» حاجة تالتة. خلطهم هو اللي بيخلي المستخدم يفتكر إن الكتب موجودة.
     */
    fun outcomeOf(json: String): Outcome {
        val o = try {
            JSONObject(json)
        } catch (t: Throwable) {
            return Outcome(false, "رد البحث مش مفهوم.", "unreadable")
        }
        val ok = o.optBoolean("ok", false)
        val inBooks = o.optBoolean("inBooks", false)
        val reason = o.optString("reason", "")
        val answer = o.optString("answer", "").trim()
        if (ok && inBooks && answer.isNotEmpty()) return Outcome(true, answer, "")
        if (reason == "corpus-not-installed") {
            return Outcome(
                false,
                "مكتبة الكتب مش منزّلة على الموبايل، فمفيش حاجة أدوّر فيها." +
                    (if (answer.isEmpty()) "" else " " + answer),
                reason
            )
        }
        if (!ok) {
            return Outcome(
                false,
                "البحث في الكتب ماقدرش يشتغل (" + reason.ifEmpty { "من غير سبب" } + ")." +
                    (if (answer.isEmpty()) "" else " " + answer),
                reason
            )
        }
        return Outcome(false, if (answer.isEmpty()) "مفيش مقطع في الكتب عن السؤال ده." else answer, reason)
    }

    /** سقف الرد اللي بيروح الطابور. فوقه الطابور بيرفض أو بيقص، فبنقص هنا بوعي. */
    const val QUEUE_CAP = 3000

    /** رد الطابور: نجح ولا لأ، والنص اللي بيرجع لصاحبه. */
    data class QueueAnswer(val ok: Boolean, val output: String)

    /**
     * نفس البحث، بس بشكل يروح الطابور: المقاطع بعناوين الكتب ومواضعها، الأفضل الأول، ومقصوصة على
     * [cap] عند آخر مقطع كامل. ولو الكتب مش موجودة أو البحث وقع: `ok=false` بسبب قصير — مفيش جواب
     * متخايل.
     */
    fun queueAnswer(json: String, limit: Int = 6, cap: Int = QUEUE_CAP): QueueAnswer {
        val o = try {
            JSONObject(json)
        } catch (t: Throwable) {
            return QueueAnswer(false, "رد البحث مش مفهوم.")
        }
        val ok = o.optBoolean("ok", false)
        val reason = o.optString("reason", "")
        /* السبب بيتفحص قبل «نجح ولا لأ»: البحث بيرجّع ok=false للكتب المش منزّلة، والرسالة
           المخصوصة أوضح من «ماقدرش يشتغل». */
        if (reason == "corpus-not-installed") return QueueAnswer(false, "مكتبة الكتب مش منزّلة على الموبايل.")
        if (!ok) {
            return QueueAnswer(false, "البحث في الكتب ماقدرش يشتغل: " + reason.ifEmpty { "من غير سبب" })
        }
        if (o.optBoolean("inBooks", false).not()) {
            return QueueAnswer(false, "مفيش مقطع في الكتب عن السؤال ده.")
        }
        val cites = o.optJSONArray("citations")
        val lines = ArrayList<String>()
        var used = 0
        if (cites != null) {
            for (i in 0 until cites.length()) {
                if (lines.size >= limit) break
                val c = cites.optJSONObject(i) ?: continue
                val book = c.optString("book", "").trim()
                val heading = c.optString("heading", "").trim()
                val text = c.optString("text", "").replace("\n", " ").trim()
                if (text.isEmpty()) continue
                val line = (lines.size + 1).toString() + ") [" + book.ifEmpty { "كتاب" } + "]" +
                    (if (heading.isEmpty()) "" else " " + heading) + " — " + text
                /* آخر مقطع كامل بس: القطع في نص المقطع بيخلي الرد يبان مبتور. */
                if (used + line.length + 1 > cap) break
                lines.add(line)
                used += line.length + 1
            }
        }
        if (lines.isEmpty()) {
            val answer = o.optString("answer", "").trim()
            return if (answer.isEmpty()) QueueAnswer(false, "مفيش مقطع في الكتب عن السؤال ده.")
            else QueueAnswer(true, answer.take(cap))
        }
        return QueueAnswer(true, lines.joinToString("\n"))
    }

    /** البحث للطابور: نفس [lookup] اللي الأداة بتستخدمه، فالمسار واحد. */
    fun queueSearch(lookup: (String) -> String, query: String, limit: Int = 6): QueueAnswer {
        val q = query.trim()
        if (q.isEmpty()) return QueueAnswer(false, "مفيش كلمة أدوّر بيها.")
        return try {
            queueAnswer(lookup(q), limit)
        } catch (t: Throwable) {
            QueueAnswer(false, "البحث في الكتب وقع: " + t.javaClass.simpleName)
        }
    }

    /** نتيجة البحث في الكتب قبل أي موديل. */
    sealed class Lookup {
        /** الكتب فيها الجواب: النص ده هو الرد، والمقاطع بتروح للبوت كمان. */
        data class Found(val text: String, val passages: List<Passage> = emptyList()) : Lookup()

        /** الكتب موجودة ومفهاش السؤال: الموديل يجاوب. */
        object NotFound : Lookup()

        /** البحث ماخلصش في الوقت المسموح: الموديل يجاوب، والحقيقة تتكتب في اللوج. */
        object TooSlow : Lookup()

        /** البحث وقع أو المكتبة مش منزّلة: الموديل يجاوب، والسبب معروف. */
        data class Failed(val reason: String) : Lookup()
    }

    /**
     * الكتب الأول، وبميزانية وقت.
     *
     * كل سؤال بيدخل هنا قبل الموديل (توجيه فا: الكتب الأول، والنت جايه بدال). بس البحث دلوقت
     * بياخد ثواني طويلة، فمن غير ميزانية كان كل سؤال هيستنى البحث. الميزانية دي بتخلي المسار
     * ينفع النهاردة، وبتفضل شغالة بعد ما البحث يبقى سريع: لو خلص في الوقت، الكتب بترد؛ ولو
     * اتأخر، الموديل بيرد والسبب بيتسجل — مفيش صمت ومفيش ادّعاء إن الكتب ردت.
     */
    fun searchFirst(lookup: (String) -> String, question: String, budgetMs: Long): Lookup {
        val q = question.trim()
        if (q.isEmpty()) return Lookup.NotFound
        val task = java.util.concurrent.FutureTask<String> { lookup(q) }
        val worker = Thread(task, "nova-books-first")
        worker.isDaemon = true
        worker.start()
        val raw = try {
            task.get(budgetMs, java.util.concurrent.TimeUnit.MILLISECONDS)
        } catch (e: java.util.concurrent.TimeoutException) {
            task.cancel(true)
            return Lookup.TooSlow
        } catch (t: Throwable) {
            return Lookup.Failed(t.javaClass.simpleName)
        }
        val out = outcomeOf(raw)
        return when {
            out.inBooks -> Lookup.Found(out.text, passages(raw))
            out.reason == "corpus-not-installed" -> Lookup.Failed(out.text)
            out.reason.startsWith("search-failed") || out.reason == "unreadable" -> Lookup.Failed(out.text)
            else -> Lookup.NotFound
        }
    }

    /**
     * مقطع جاهز للبوت: كتاب، عنوان، نص — نفس الـcitations اللي البحث بيرجّعها.
     *
     * ليه: لما الرد يتبني عند البوت (/chat)، لازم المقاطع تروح معاه؛ وإلا الرد بيرجع من معرفة
     * الموديل عن الكتب مش من الكتب نفسها، وده بالظبط اللي بنحاول نمنعه.
     */
    data class Passage(val book: String, val heading: String, val text: String)

    /** المقاطع من رد البحث. فاضية لو مفيش citations — مش بنخترع مقطع من نص الرد. */
    fun passages(json: String, limit: Int = 6): List<Passage> {
        val o = try {
            JSONObject(json)
        } catch (t: Throwable) {
            return emptyList()
        }
        val cites = o.optJSONArray("citations") ?: return emptyList()
        val out = ArrayList<Passage>()
        for (i in 0 until cites.length()) {
            if (out.size >= limit) break
            val c = cites.optJSONObject(i) ?: continue
            val text = c.optString("text", "").replace("\n", " ").trim()
            if (text.isEmpty()) continue
            out.add(Passage(c.optString("book", "").trim(), c.optString("heading", "").trim(), text))
        }
        return out
    }

    /** الميزانية الافتراضية: ثانيتين. فوقها السؤال بيتأخر أكتر من اللي فا مستعد يستناه. */
    const val DEFAULT_BUDGET_MS = 2_000L
}
