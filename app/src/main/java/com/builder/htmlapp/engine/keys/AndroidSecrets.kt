package com.builder.htmlapp.engine.keys

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * الـprefs على الموبايل: نفس الملف اللي التطبيق بيستخدمه (`nova`)، عشان الترقية من المفاتيح
 * القديمة تقرا من نفس المكان.
 */
class SharedPrefsRawPrefs(context: Context, name: String = NovaKeys.PREFS) : RawPrefs {

    private val prefs = context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)

    override fun get(key: String): String? = try {
        prefs.getString(key, null)
    } catch (t: Throwable) {
        null
    }

    override fun put(key: String, value: String) {
        try {
            prefs.edit().putString(key, value).apply()
        } catch (_: Throwable) {
        }
    }

    override fun remove(key: String) {
        try {
            prefs.edit().remove(key).apply()
        } catch (_: Throwable) {
        }
    }
}

/**
 * تشفير الأسرار بمفتاح AES-GCM جوّه Android Keystore: المفتاح نفسه مابيسيبش الجهاز، واللي
 * بيتخزن هو `iv:ciphertext` بـbase64.
 *
 * من غير أي مكتبة زيادة: `KeyGenParameterSpec` و`KeyGenerator` من الـSDK نفسه (من API 23،
 * والحد الأدنى هنا 24).
 */
class KeystoreSecretBox(private val alias: String = DEFAULT_ALIAS) : SecretBox {

    override fun seal(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val body = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(body, Base64.NO_WRAP)
    }

    override fun open(sealed: String): String? = try {
        val cut = sealed.indexOf(':')
        if (cut <= 0) {
            null
        } else {
            val iv = Base64.decode(sealed.substring(0, cut), Base64.NO_WRAP)
            val body = Base64.decode(sealed.substring(cut + 1), Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, iv))
            String(cipher.doFinal(body), Charsets.UTF_8)
        }
    } catch (t: Throwable) {
        /* مفتاح Keystore اتغيّر أو القيمة مش من عندنا: السجل بيفضل، والسر بيرجع فاضي. */
        null
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance(PROVIDER)
        ks.load(null)
        val existing = ks.getEntry(alias, null)
        if (existing is KeyStore.SecretKeyEntry) return existing.secretKey
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        gen.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return gen.generateKey()
    }

    companion object {
        const val DEFAULT_ALIAS = "nova_provider_keys"
        private const val PROVIDER = "AndroidKeyStore"
        private const val TRANSFORM = "AES/GCM/NoPadding"
        private const val TAG_BITS = 128
    }
}

/**
 * المدخل الواحد: أي حاجة عايزة السجل أو الحالة بتاخدهم من هنا، فالأسلاك في مكان واحد.
 *
 * لسه مش موصولة بـ[com.builder.htmlapp.engine.ModelRouter] ولا بـMainActivity: الاتنين ملفات
 * محمية بحارس الكود، والربط محتاج إذن فا.
 */
object NovaKeys {

    const val PREFS = "nova"

    fun vault(context: Context): KeyVault =
        EncryptedKeyVault(SharedPrefsRawPrefs(context), KeystoreSecretBox())

    fun health(context: Context): ProviderHealthStore = ProviderHealthStore(SharedPrefsRawPrefs(context))

    fun router(context: Context, now: () -> Long): CandidateRouter = CandidateRouter(vault(context), health(context), now)
}
