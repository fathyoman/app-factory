package com.builder.htmlapp.engine.keys

import android.content.Context
import com.builder.htmlapp.engine.ChatPayload
import com.builder.htmlapp.engine.ModelClient
import com.builder.htmlapp.engine.ModelRouter
import com.builder.htmlapp.engine.PrivacyGuard

/**
 * عميل الوكيل على المزوّدين: بيجرّبهم بالترتيب اللي [CandidateRouter] بيحدده، واللي بيوقع
 * (كوتة، مفتاح مرفوض، سيرفر واقع) بيتبدّل بغيره بدل ما المهمة تقف.
 *
 * قاعدتان متوارثتان من اللي قبله، مش جديدتين:
 * ١) الوضع بدون نت = الموديل المحلي بس، ومفيش أي اتصال خارجي (نفس [ModelRouter.OfflineOnlyClient]).
 * ٢) التطبيق اللي على الشاشة حساس أو مش مقروء = الموديل المحلي، وده بيتقرر **كل خطوة** مش مرة
 *    للمهمة، زي [ModelRouter.GuardedClient].
 */
class MultiProviderClient(
    private val vault: KeyVault,
    private val health: ProviderHealthStore,
    private val local: ModelClient,
    private val foreground: (() -> String?)?,
    private val now: () -> Long,
    private val geminiAllowed: Boolean = true,
    private val http: ProviderHttp = ProviderHttp()
) : ModelClient {

    /** نفس السجل، بس من غير Gemini لو المفتاح اللي في الإعدادات مقفول (`allowGemini`). */
    private val usable: KeyVault = object : KeyVault {
        override fun load(): List<ProviderKey> =
            vault.load().filter { geminiAllowed || it.id != KeyMigration.ID_GEMINI }

        override fun save(all: List<ProviderKey>): List<String> = vault.save(all)
    }

    override fun decide(system: String, user: String): String {
        val pkg = try {
            foreground?.invoke()
        } catch (t: Throwable) {
            null
        }
        /* مش مقروء أو حساس: محلي. فشل مقفول، زي GuardedClient بالحرف. */
        if (foreground != null && (pkg == null || PrivacyGuard.isSensitivePackage(pkg))) {
            return local.decide(system, user)
        }
        val router = CandidateRouter(usable, health, now)
        val caller = ProviderCaller(usable, router, health, now) { key ->
            http.post(key, ChatPayload.build(key.model, system, user))
        }
        val r = caller.run(false, false)
        if (r.ok) return r.text
        /* كل المزوّدين مشغولين: المحلي بياخد فرصة، ولو ماردّش بنقول مين مستني بدل «فشل». */
        val fallback = try {
            local.decide(system, user)
        } catch (t: Throwable) {
            ""
        }
        return if (fallback.isNotBlank()) fallback else FAILED_PREFIX + r.text
    }

    companion object {
        /** نفس بادئة الفشل القديمة، عشان أي غلاف بيفحصها يفضل شغال زي ما هو. */
        const val FAILED_PREFIX = "خطأ من مزوّد النموذج: "
    }
}

/** المدخل اللي MainActivity بينادي عليه بدل `ModelRouter.clientFor`. */
object NovaAgentClient {

    @JvmStatic
    @JvmOverloads
    fun forTask(
        context: Context,
        local: ModelClient,
        foreground: (() -> String?)? = null,
        llama: ModelClient? = null,
        offline: Boolean = false,
        geminiAllowed: Boolean = true,
        now: () -> Long = { System.currentTimeMillis() }
    ): ModelClient {
        if (offline) return ModelRouter.OfflineOnlyClient(llama)
        return MultiProviderClient(
            NovaKeys.vault(context), NovaKeys.health(context), local, foreground, now, geminiAllowed
        )
    }
}
