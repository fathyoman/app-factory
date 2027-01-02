package com.builder.htmlapp.engine.keys

import org.json.JSONArray
import org.json.JSONObject

/**
 * مزوّد واحد بإعداده. [secret] مابيتطبعش ولا بيتكتب في أي رسالة: [toString] بيشيله.
 *
 * [baseUrl] هو جذر متوافق مع OpenAI (بيرضى `/chat/completions` في آخره)، وده اللي بيخلي نفس
 * [com.builder.htmlapp.engine.OpenAiCompatibleClient] يشتغل مع كل المزوّدين.
 */
data class ProviderKey(
    val id: String,
    val label: String,
    val baseUrl: String,
    val model: String,
    val secret: String,
    val enabled: Boolean = true,
    val priority: Int = 0
) {
    /** ينفع نبعته؟ (مفيش سر = سيرفر محلي زي Ollama، وده مسموح) */
    val usable: Boolean get() = enabled && baseUrl.isNotBlank() && model.isNotBlank() && id.isNotBlank()

    val hasSecret: Boolean get() = secret.isNotBlank()

    override fun toString(): String =
        "ProviderKey(id=" + id + ", label=" + label + ", baseUrl=" + baseUrl + ", model=" + model +
            ", secret=" + (if (secret.isEmpty()) "<none>" else "<redacted>") + ", enabled=" + enabled +
            ", priority=" + priority + ")"
}

/** تشفير السر عند الراحة. على الموبايل ده Keystore ([KeystoreSecretBox])، وفي التست بديل. */
interface SecretBox {
    /** بيشفّر. بيرمي لو مش قادر — السكوت هنا معناه مفتاح مكتوب باين. */
    fun seal(plain: String): String

    /** بيفك. null = مش قادر (مفتاح Keystore اتغيّر، أو القيمة مش من عندنا). */
    fun open(sealed: String): String?
}

/** التخزين الخام اللي السجلات بتتكتب فيه: SharedPreferences على الموبايل. */
interface RawPrefs {
    fun get(key: String): String?
    fun put(key: String, value: String)
    fun remove(key: String)
}

/** السجل: قراءة وكتابة كل المزوّدين. */
interface KeyVault {
    fun load(): List<ProviderKey>

    /** بيحفظ. بيرجّع ids اللي **ماتحفظوش** (السر ماقدرش يتشفّر) — مفيش نجاح صامت. */
    fun save(all: List<ProviderKey>): List<String>
}

/**
 * شكل السجل على القرص: JSON واحد، والسر جوّاه مشفّر.
 *
 * القراءة مابترميش أبدًا: سطر مش مفهوم بيتشال لوحده، والباقي بيفضل — سجل بايظ مايضيّعش
 * كل المفاتيح معاه.
 */
object KeyVaultText {

    const val PREFS_KEY = "provider_keys"

    fun toJson(all: List<ProviderKey>): String {
        val a = JSONArray()
        for (k in all) {
            a.put(
                JSONObject().put("id", k.id).put("label", k.label).put("baseUrl", k.baseUrl)
                    .put("model", k.model).put("secret", k.secret).put("enabled", k.enabled)
                    .put("priority", k.priority)
            )
        }
        return a.toString()
    }

    fun fromJson(raw: String?): List<ProviderKey> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val a = JSONArray(raw)
            val out = ArrayList<ProviderKey>()
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val id = o.optString("id").trim()
                if (id.isEmpty()) continue
                out.add(
                    ProviderKey(
                        id = id,
                        label = o.optString("label", id),
                        baseUrl = o.optString("baseUrl"),
                        model = o.optString("model"),
                        secret = o.optString("secret"),
                        enabled = o.optBoolean("enabled", true),
                        priority = o.optInt("priority", 0)
                    )
                )
            }
            out
        } catch (t: Throwable) {
            emptyList()
        }
    }
}

/**
 * السجل المشفّر: السر بيتخزن مشفّر، وبيتفك عند القراءة.
 *
 * لو الفك فشل (Keystore اتمسح، أو قيمة من نسخة تانية) السر بيرجع فاضي والمزوّد بيبقى مش جاهز —
 * مفيش تعطّل، ومفيش مفتاح بيتطبع في اللوج.
 */
class EncryptedKeyVault(private val prefs: RawPrefs, private val box: SecretBox) : KeyVault {

    override fun load(): List<ProviderKey> =
        KeyVaultText.fromJson(prefs.get(KeyVaultText.PREFS_KEY)).map { k ->
            if (k.secret.isEmpty()) k else k.copy(secret = openOrEmpty(k.secret))
        }

    override fun save(all: List<ProviderKey>): List<String> {
        val failed = ArrayList<String>()
        val sealed = ArrayList<ProviderKey>()
        for (k in all) {
            if (k.secret.isEmpty()) {
                sealed.add(k)
                continue
            }
            val s = try {
                box.seal(k.secret)
            } catch (t: Throwable) {
                failed.add(k.id)
                continue
            }
            sealed.add(k.copy(secret = s))
        }
        prefs.put(KeyVaultText.PREFS_KEY, KeyVaultText.toJson(sealed))
        return failed
    }

    private fun openOrEmpty(sealed: String): String = try {
        box.open(sealed) ?: ""
    } catch (t: Throwable) {
        ""
    }
}

/**
 * المفاتيح القديمة كانت سلسلتين عريانتين في نفس الـprefs (`apiKey`, `geminiKey`). بنقراها ونعمل
 * منها سجلات مشفّرة — **ومابنمسحش الأصل**: قاعدة فا إن مفيش حاجة بتتمسح غير لما يطلبها، ولازم
 * تتقال في نوتات الإصدار إنها لسه هناك.
 */
object KeyMigration {

    const val LEGACY_API_KEY = "apiKey"
    const val LEGACY_GEMINI_KEY = "geminiKey"
    const val LEGACY_GEMINI_MODEL = "geminiModel"

    const val ID_GEMINI = "gemini"
    const val ID_CUSTOM = "custom"

    /**
     * اللي بيتحوّل من الشكل القديم. [geminiBase] و[geminiModel] بيتجابوا من برّه (ثوابت
     * `ModelRouter`) عشان الملف ده يفضل من غير اعتماد على الأندرويد.
     */
    fun records(prefs: RawPrefs, geminiBase: String, geminiModel: String): List<ProviderKey> {
        val out = ArrayList<ProviderKey>()
        val geminiKey = prefs.get(LEGACY_GEMINI_KEY)?.trim().orEmpty()
        if (geminiKey.isNotEmpty()) {
            out.add(
                ProviderKey(
                    id = ID_GEMINI,
                    label = "Gemini",
                    baseUrl = geminiBase,
                    model = prefs.get(LEGACY_GEMINI_MODEL)?.trim().takeUnless { it.isNullOrEmpty() } ?: geminiModel,
                    secret = geminiKey,
                    priority = 10
                )
            )
        }
        val apiKey = prefs.get(LEGACY_API_KEY)?.trim().orEmpty()
        val apiBase = prefs.get("baseUrl")?.trim().orEmpty()
        val apiModel = prefs.get("model")?.trim().orEmpty()
        if (apiKey.isNotEmpty() || apiBase.isNotEmpty()) {
            out.add(
                ProviderKey(
                    id = ID_CUSTOM,
                    label = "مزوّد متوافق مع OpenAI",
                    baseUrl = apiBase,
                    model = apiModel,
                    secret = apiKey,
                    priority = 20
                )
            )
        }
        return out
    }

    /**
     * بيضيف اللي مش موجود بالسجل ومابيلمسش الموجود. بيرجّع ids اللي اتضافت.
     * الأصل القديم بيفضل في مكانه.
     */
    fun migrate(prefs: RawPrefs, vault: KeyVault, geminiBase: String, geminiModel: String): List<String> {
        val existing = vault.load().map { it.id }.toSet()
        val add = records(prefs, geminiBase, geminiModel).filter { it.id !in existing }
        if (add.isEmpty()) return emptyList()
        val failed = vault.save(vault.load() + add)
        /* اللي ماتحفظش مابنقولش عنه اتضاف. */
        return add.map { it.id }.filter { it !in failed }
    }
}
