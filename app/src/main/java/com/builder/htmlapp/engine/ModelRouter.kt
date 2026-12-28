package com.builder.htmlapp.engine

/**
 * Chooses the model for a task. Simple device commands and short tasks go to the local
 * Ollama model. Long or complex tasks go to Gemini, only if the owner saved a key on the
 * phone. The key is never in the repo. If Gemini fails (offline, rate limit), the local
 * model answers instead. A failed local model never falls back to Gemini on its own,
 * so screen text only leaves the phone for tasks routed to Gemini.
 */
object ModelRouter {
    enum class Target { OLLAMA, GEMINI }

    const val GEMINI_URL = "https://generativelanguage.googleapis.com/v1beta/openai"
    const val GEMINI_MODEL = "gemini-3.8-flash"
    const val LONG_TASK_CHARS = 280

    private val simpleVerbs = listOf(
        "open", "play", "search", "call", "back", "home", "scroll", "launch",
        "افتح", "شغل", "شغّل", "ابحث", "دور", "ارجع", "اطفي", "اقفل"
    )
    private val complexWords = listOf(
        "analyze", "summarize", "summarise", "write code", "translate", "compare", "plan", "explain",
        "حلل", "لخص", "لخّص", "اكتب كود", "ترجم", "قارن", "خطط", "اشرح"
    )

    @JvmStatic
    @JvmOverloads
    fun choose(task: String, geminiKeyPresent: Boolean, foregroundPackage: String? = null): Target {
        if (!geminiKeyPresent) return Target.OLLAMA
        // Banking, wallet and password apps on screen: the screen text stays on the phone.
        if (foregroundPackage != null && PrivacyGuard.isSensitivePackage(foregroundPackage)) return Target.OLLAMA
        // Money, passwords, banking, ID and card words: never leave the phone.
        if (PrivacyGuard.mustStayLocal(task)) return Target.OLLAMA
        val t = task.trim().lowercase()
        if (t.length > LONG_TASK_CHARS) return Target.GEMINI
        if (RiskMatcher.hit(IntentRouter.normalize(task), complexWords)) return Target.GEMINI
        val first = t.split(Regex("\\s+")).firstOrNull().orEmpty()
        if (first in simpleVerbs && t.length <= LONG_TASK_CHARS) return Target.OLLAMA
        // Short but not a clear device command: keep it local.
        return Target.OLLAMA
    }

    private fun failed(reply: String) =
        reply.startsWith("خطأ من مزوّد النموذج") || reply.startsWith("فشل الاتصال بمزوّد النموذج")

    /** Remote first, local on failure. */
    class FallbackClient(private val primary: ModelClient, private val fallback: ModelClient) : ModelClient {
        override fun decide(system: String, user: String): String {
            val r = primary.decide(system, user)
            return if (failed(r)) fallback.decide(system, user) else r
        }
    }

    /**
     * Offline mode is fail-closed: use only the on-device GGUF model. Never fall back to Ollama
     * (which may be remote) or Gemini. A missing/failed local model stops the task explicitly.
     */
    class OfflineOnlyClient(private val local: ModelClient?) : ModelClient {
        override fun decide(system: String, user: String): String {
            val client = local ?: throw IllegalStateException("الوضع بدون إنترنت شغال، لكن مفيش موديل محلي متاح. لم يتم الاتصال بأي خدمة خارجية.")
            return try { client.decide(system, user) }
            catch (e: Exception) {
                throw IllegalStateException("تعذر تشغيل الموديل المحلي. الوضع بدون إنترنت مستمر، ولم يتم الاتصال بأي خدمة خارجية.", e)
            }
        }
    }

    /**
     * Checked on every step: the agent can move between apps during one task. If the foreground
     * app is sensitive, or cannot be read (null), the local model answers. Fails closed.
     */
    class GuardedClient(
        private val remote: ModelClient,
        private val local: ModelClient,
        private val foreground: () -> String?
    ) : ModelClient {
        override fun decide(system: String, user: String): String {
            val pkg = try { foreground() } catch (e: Exception) { null }
            return if (pkg == null || PrivacyGuard.isSensitivePackage(pkg)) local.decide(system, user)
            else remote.decide(system, user)
        }
    }

    @JvmStatic
    @JvmOverloads
    fun clientFor(
        task: String,
        local: ModelSettings,
        geminiKey: String?,
        geminiModel: String?,
        foreground: (() -> String?)? = null,
        llama: ModelClient? = null,
        offline: Boolean = false
    ): ModelClient {
        if (offline) return OfflineOnlyClient(llama)
        val key = geminiKey?.trim().orEmpty()
        // On-device llama first when it is ready; otherwise the existing local backend (Ollama).
        val localClient = if (llama != null) LlamaFirstClient(llama, local.client()) else local.client()
        val startPkg = try { foreground?.invoke() } catch (e: Exception) { null }
        if (choose(task, key.isNotEmpty(), startPkg) == Target.GEMINI) {
            val m = geminiModel?.trim().takeUnless { it.isNullOrEmpty() } ?: GEMINI_MODEL
            val remote = FallbackClient(OpenAiCompatibleClient(GEMINI_URL, key, m), localClient)
            return if (foreground == null) remote else GuardedClient(remote, localClient, foreground)
        }
        return localClient
    }
}
