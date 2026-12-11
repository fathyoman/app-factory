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

    /**
     * Retrieval only, no model call: the same walk the answer uses, reported in numbers.
     *
     * The self-test needs to know whether the corpus opened, what the question turned into, and how
     * many passages came back, without waiting on a model or spending a generation.
     */
    fun probe(ctx: Context, question: String): String {
        val out = JSONObject()
        try {
            out.put("question", question)
            out.put("diag", diag(ctx))
            val corpus = SufiStore.open(ctx)
            if (corpus == null) {
                out.put("ok", false)
                out.put("reason", "corpus-not-installed")
                return out.toString()
            }
            val graph = if (BrainWalk.GRAPH_HOPS) BrainGraph.open(ctx) else null
            val w = BrainWalk.walk(
                BrainWalk.SqliteRows(corpus),
                graph?.let { BrainWalk.SqliteRows(it) },
                question
            )
            out.put("ok", true)
            out.put("graph", BrainGraph.status(ctx))
            out.put("inBooks", !w.notInBooks)
            out.put("terms", JSONArray(w.terms))
            out.put("hits", w.hits.size)
            out.put("topBook", w.hits.firstOrNull()?.book ?: "")
            out.put("topHeading", w.hits.firstOrNull()?.heading ?: "")
            out.put("topHow", w.hits.firstOrNull()?.how ?: "")
            out.put("coverage", w.hits.firstOrNull()?.coverage ?: 0.0)
            out.put("reason", w.reason)
        } catch (t: Throwable) {
            try {
                out.put("ok", false)
                out.put("reason", t.javaClass.simpleName + ": " + (t.message ?: ""))
            } catch (_: Throwable) {}
        }
        return out.toString()
    }

    /** The book pack as the runtime sees it: manifest, file, size, readiness. Never throws. */
    private fun diag(ctx: Context): JSONObject {
        val d = JSONObject()
        try {
            val m = com.builder.htmlapp.sufi.SufiPack.manifest(ctx)
            d.put("manifest", if (m == null) "bad: " + com.builder.htmlapp.sufi.SufiPack.manifestProblem(ctx) else "ok")
            d.put("wantBytes", m?.bytes ?: 0L)
            d.put("wantBooks", m?.books ?: 0)
            val f = SufiStore.dbFile(ctx)
            d.put("path", f.absolutePath)
            d.put("exists", f.isFile)
            d.put("haveBytes", if (f.isFile) f.length() else 0L)
            d.put("ready", com.builder.htmlapp.sufi.SufiPackInstaller.isReady(ctx))
            d.put("lastError", com.builder.htmlapp.sufi.SufiPackInstaller.lastError(ctx))
            d.put("opens", SufiStore.openCount())
        } catch (t: Throwable) {
            try { d.put("diagError", t.javaClass.simpleName + ": " + (t.message ?: "")) } catch (_: Throwable) {}
        }
        return d
    }

    /** How many passages the owner sees when the books answer. */
    const val SHOWN_PASSAGES = 3

    /** How much of one passage is quoted. Long enough for a full thought, short enough to read. */
    const val QUOTE_CHARS = 700

    /**
     * The answer is the passage itself.
     *
     * The walk already found the words that answer the question, so those words are what the owner
     * reads: no model writes over them, and nothing here can invent a sentence that is not in the
     * book. Two or three passages, in the order the walk ranked them, each with the book it came
     * from and its heading.
     */
    fun passageAnswer(
        w: BrainWalk.Walk,
        max: Int = SHOWN_PASSAGES,
        quoteChars: Int = QUOTE_CHARS
    ): String {
        val shown = w.hits.take(if (max > 0) max else w.hits.size)
        if (shown.isEmpty()) return BrainWalk.NOT_IN_BOOKS_AR
        val sb = StringBuilder()
        for (h in shown) {
            if (sb.isNotEmpty()) sb.append("\n\n")
            sb.append("«").append(h.book).append("»")
            if (h.heading.isNotBlank()) sb.append(" — ").append(h.heading)
            sb.append("\n").append(quote(h.text, quoteChars))
        }
        return sb.toString()
    }

    /**
     * Cuts on a sentence end, never inside a word: a quote that stops mid-word reads as a mistake
     * and makes the owner doubt the whole passage. When no sentence ends early enough, the cut
     * falls back to the last space and says so with an ellipsis.
     */
    fun quote(text: String, maxChars: Int): String {
        val t = text.trim()
        if (maxChars <= 0 || t.length <= maxChars) return t
        val window = t.substring(0, maxChars)
        val enders = charArrayOf('.', '!', '?', '\u061F', '\u06D4', ':', '\n')
        var cut = -1
        for (i in window.indices.reversed()) {
            if (window[i] in enders) { cut = i; break }
        }
        if (cut >= maxChars / 3) return window.substring(0, cut + 1).trim()
        val space = window.lastIndexOf(' ')
        return if (space > maxChars / 3) window.substring(0, space).trim() + " …" else window.trim() + " …"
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
    fun answer(
        ctx: Context,
        question: String,
        generate: Generate? = null,
        useModel: Boolean = false
    ): String {
        val out = JSONObject()
        val started = System.currentTimeMillis()
        try {
            out.put("question", question)
            val corpus = SufiStore.open(ctx)
            if (corpus == null) {
                out.put("ok", false)
                out.put("inBooks", false)
                out.put("reason", "corpus-not-installed")
                /* Which link of the chain broke, in numbers: a shipped pack that never opened looks
                   exactly like a missing one from the outside. */
                out.put("diag", diag(ctx))
                out.put("answer", "الكتب مش منزّلة على الموبايل. نزّلها الأول من إعدادات الكتب.")
                return out.toString()
            }
            val graph = if (BrainWalk.GRAPH_HOPS) BrainGraph.open(ctx) else null
            val w = BrainWalk.walk(
                BrainWalk.SqliteRows(corpus),
                graph?.let { BrainWalk.SqliteRows(it) },
                question
            )
            out.put("terms", JSONArray(w.terms))
            try {
                out.put("diag", diag(ctx).put("terms", w.terms.size).put("hits", w.hits.size)
                    .put("graph", BrainGraph.status(ctx))
                    .put("reason", w.reason))
            } catch (_: Throwable) {}
            val cites = JSONArray()
            for (h in w.hits.take(6)) {
                cites.put(JSONObject().put("book", h.book).put("heading", h.heading)
                    .put("how", h.how).put("via", h.via).put("coverage", h.coverage)
                    .put("text", quote(h.text, 400)))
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

            /* The books answer with the passage itself. The model is a separate mode that the
               caller has to ask for by name, so the main path cannot fail on a generation. */
            if (!useModel || generate == null) {
                out.put("ok", true)
                out.put("answer", passageAnswer(w))
                out.put("answeredFromBooks", true)
                out.put("reason", "passages")
                out.put("passages", minOf(w.hits.size, SHOWN_PASSAGES))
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
