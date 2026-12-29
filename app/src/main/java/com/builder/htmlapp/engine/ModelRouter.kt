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
        "and then", "after that", "fill in", "scroll to", "tap on", "select the", "change the setting",
        "حلل", "لخص", "لخّص", "اكتب كود", "ترجم", "قارن", "خطط", "اشرح",
        "وبعدين", "وبعد كده", "وبعدها", "بعدها", "بعد كده", "ثم", "املأ", "املا", "عبّي", "عبي", "مرر الشاشة", "اسكرول", "اختار", "غير الإعداد", "غيّر الإعداد"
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

    /** Remote vision with a text-only local fallback when the provider fails. */
    class VisionFallbackClient(
        private val primary: ImageModelClient,
        private val fallback: ModelClient
    ) : ImageModelClient {
        @Volatile private var lastImageSucceeded = true

        override fun decide(system: String, user: String): String {
            val reply = primary.decide(system, user)
            return if (failed(reply)) fallback.decide(system, user) else reply
        }

        override fun decideWithImage(system: String, user: String, imageBase64: String): String {
            val reply = primary.decideWithImage(system, user, imageBase64)
            lastImageSucceeded = !failed(reply) && primary.lastImageRequestSucceeded()
            return if (!lastImageSucceeded) fallback.decide(system, user) else reply
        }

        override fun providerLabel(): String = primary.providerLabel()
        override fun canUseImage(): Boolean = primary.canUseImage()
        override fun lastImageRequestSucceeded(): Boolean = lastImageSucceeded
    }

    /**
     * Keeps the existing per-step sensitive-app guard and only permits a screenshot when the
     * foreground package was positively read and is not sensitive. With no foreground callback,
     * text routing stays compatible with the old client, but image capture is disabled.
     */
    class GuardedVisionClient(
        private val remote: ImageModelClient,
        private val local: ModelClient,
        private val foreground: (() -> String?)?
    ) : ImageModelClient {
        private fun currentPackage(): String? = try { foreground?.invoke()?.takeIf { it.isNotBlank() } } catch (e: Exception) { null }
        private fun remoteAllowed(): Boolean {
            if (foreground == null) return true
            val pkg = currentPackage() ?: return false
            return !PrivacyGuard.isSensitivePackage(pkg)
        }

        override fun canUseImage(): Boolean {
            val pkg = currentPackage() ?: return false
            return foreground != null && !PrivacyGuard.isSensitivePackage(pkg) && remote.canUseImage()
        }

        override fun decide(system: String, user: String): String =
            if (remoteAllowed()) remote.decide(system, user) else local.decide(system, user)

        override fun decideWithImage(system: String, user: String, imageBase64: String): String =
            if (canUseImage()) remote.decideWithImage(system, user, imageBase64)
            else if (foreground == null) remote.decide(system, user)
            else local.decide(system, user)

        override fun providerLabel(): String = remote.providerLabel()
        override fun lastImageRequestSucceeded(): Boolean = remote.lastImageRequestSucceeded()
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
            val remote = VisionFallbackClient(OpenAiVisionClient(GEMINI_URL, key, m), localClient)
            return GuardedVisionClient(remote, localClient, foreground)
        }
        return localClient
    }
}
