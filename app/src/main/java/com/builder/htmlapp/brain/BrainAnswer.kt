package com.builder.htmlapp.brain

import android.content.Context
import com.builder.htmlapp.sufi.SufiStore
import org.json.JSONArray
import org.json.JSONObject

/**
 * The answer step, and the only place allowed to decide that the books do not answer a question.
 *
 * The model never sees the question on its own. It sees the question plus the passages the walk
 * found, and it is told that those passages are all it knows. If the walk found nothing, the model
 * is not called at all: the app answers with the plain line that the books do not cover it. That is
 * what stops an answer being invented and dressed up with citations.
 */
object BrainAnswer {

    const val SYSTEM_AR =
        "انت بتجاوب من الكتب اللي بين ايديك بس. " +
        "ممنوع تجاوب من معرفتك الخاصة، وممنوع تخترع كلام أو أسماء أو صفحات. " +
        "لو الكتب اللي بين ايديك مش فيها إجابة السؤال، قول بالحرف: " +
        "«" + BrainWalk.NOT_IN_BOOKS_AR + "». " +
        "لو فيها إجابة، جاوب بالعربي بجُمل قصيرة، واذكر اسم الكتاب اللي جبت منه الكلام."

    /** The model call, injected so this can be tested without a phone or a model. */
    fun interface Generate {
        fun run(system: String, user: String): String
    }

    fun userPrompt(w: BrainWalk.Walk): String {
        val sb = StringBuilder()
        sb.append("السؤال: ").append(w.question).append("\n\n")
        sb.append("المقاطع اللي لقيتها في الكتب:\n\n")
        sb.append(w.evidence())
        sb.append("\n\nجاوب من المقاطع دي بس. لو مش كفاية قول إن الكتب مش فيها الإجابة.")
        return sb.toString()
    }

    /**
     * Walk, then answer. [generate] is only called when the walk found evidence.
     * Returns a JSON object the page can render as is.
     */
    fun answer(ctx: Context, question: String, generate: Generate): String {
        val out = JSONObject()
        val started = System.currentTimeMillis()
        try {
            out.put("question", question)
            val corpus = SufiStore.open(ctx)
            if (corpus == null) {
                out.put("ok", false)
                out.put("inBooks", false)
                out.put("reason", "corpus-not-installed")
                out.put("answer", "الكتب مش منزّلة على الموبايل. نزّلها الأول من إعدادات الكتب.")
                return out.toString()
            }
            val graph = BrainGraph.open(ctx)
            val w = BrainWalk.walk(
                BrainWalk.SqliteRows(corpus),
                graph?.let { BrainWalk.SqliteRows(it) },
                question
            )
            out.put("terms", JSONArray(w.terms))
            val cites = JSONArray()
            for (h in w.hits.take(6)) {
                cites.put(JSONObject().put("book", h.book).put("heading", h.heading)
                    .put("how", h.how).put("via", h.via).put("coverage", h.coverage)
                    .put("text", h.text.take(400)))
            }
            out.put("citations", cites)
            out.put("inBooks", !w.notInBooks)

            if (w.notInBooks) {
                /* No evidence, no model call. This is the whole point. */
                out.put("ok", true)
                out.put("answer", BrainWalk.NOT_IN_BOOKS_AR)
                out.put("answeredFromBooks", false)
                out.put("reason", w.reason)
                return out.toString()
            }

            val text = try {
                generate.run(SYSTEM_AR, userPrompt(w)).trim()
            } catch (t: Throwable) {
                out.put("ok", false)
                out.put("reason", "model-failed: " + t.javaClass.simpleName + ": " + (t.message ?: ""))
                return out.toString()
            }
            if (text.isEmpty()) {
                out.put("ok", false)
                out.put("reason", "model-empty")
                return out.toString()
            }
            out.put("ok", true)
            out.put("answer", text)
            /* A model that decided the passages were not enough says so in its own words; the page
               treats that the same as the walk refusing. */
            out.put("answeredFromBooks", !text.contains(BrainWalk.NOT_IN_BOOKS_AR))
        } catch (t: Throwable) {
            try {
                out.put("ok", false)
                out.put("reason", t.javaClass.simpleName + ": " + (t.message ?: ""))
            } catch (_: Throwable) {}
        } finally {
            try { out.put("elapsedMs", System.currentTimeMillis() - started) } catch (_: Throwable) {}
        }
        return out.toString()
    }
}
