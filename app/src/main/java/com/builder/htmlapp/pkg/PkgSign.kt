package com.builder.htmlapp.pkg

import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

/**
 * توقيع الحزم: مفتاح منفصل عن مفتاح الـAPK.
 *
 * ليه مفتاح تاني: مفتاح الـAPK بيوقّع التطبيق نفسه، ولو استخدم نفسه للحزم، أي تسريب للمفتاح
 * اللي بيوقّع حزمة يبقى تسريب للمفتاح اللي بيوقّع نسخة تطبيق كاملة. الفصل ده هو اللي بيخلي
 * أسوأ حالة «حزمة مزوّرة» مش «تطبيق مزوّر».
 *
 * اللي بيتوقّع: **جسم البيان** بالحرف ([PkgManifests.bodyOf]) — يعني المعرّف والنوع والنسخة
 * وأقل نسخة تطبيق والصلاحيات والاعتمادات وبصمة كل ملف. أي تغيير في واحد منهم بيكسر التوقيع،
 * وده اللي بيمنع إن حد ياخد بيان موقّع ويستبدل ملفاته.
 *
 * الخوارزمية: ECDSA على P-256 مع SHA-256 (توقيع DER، ~٧٠ بايت). متاحة على أندرويد من زمان،
 * وNode بيوقّع بيها بنفس الشكل، فالمفتاح بيتولد ويوقّع برّه التطبيق والتحقق جوّاه.
 *
 * اللي الملف ما بيعملهوش: ما بيديرش مفاتيح. توليد المفتاح في `scripts/pkg-key.mjs`، والمفتاح
 * الخاص بيتحفظ سرّ في GitHub Actions — مش في الكود ومش في الشات.
 */
object PkgSign {

    /** خوارزمية التوقيع. الاسم لازم يطابق اللي Node بيوقّع بيه بالظبط. */
    const val ALG = "SHA256withECDSA"

    /**
     * المفتاح العام المثبّت (SPKI DER, base64). بيتكتب مرة واحدة من
     * `node scripts/pkg-key.mjs generate`، وأي تغيير له معناه إن كل الحزم القديمة بقت مرفوضة.
     *
     * فاضي = مفيش حزمة موقّعة بتتقبل. ده مقصود: أمان بيفشل مقفول، مش بيفشل مفتوح.
     *
     * المفتاح ده اتولّد في ١ يناير ٢٠٢٧ بأمر `node scripts/pkg-key.mjs generate`، والجزء الخاص
     * منه سرّ في GitHub Actions (`PKG_SIGNING_KEY`) — مش في الريبو ومش في الشات ومش عند الوكيل.
     * اللي هنا الجزء العام بس، وهو اللي بيوقّع بيه workflow «Sign packages (packs/dist)».
     * مفتاح الفيكستشر في qa/pkg-fixtures مفتاح تجريبي مختلف: بيانه ما بيتحققش بالمفتاح ده.
     */
    const val PINNED_PUBLIC_KEY =
        "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAELl0f39rzVv90mqy+WkC8wg/Jew/S82Fn5C3/FcH1G6OH7LQnyRT+TJ2rOgMXzr2wy9VybRsjFTa7N6jhxfdHCA=="

    sealed class Result {
        object Ok : Result()
        data class Bad(val why: String) : Result()
    }

    /** المفتاح العام مثبّت ولا لأ — الشاشة اللي بتقول «الحزم الموقّعة شغالة» بتقرا ده. */
    fun pinned(): Boolean = PINNED_PUBLIC_KEY.isNotBlank()

    /**
     * بيتحقق من توقيع جسم البيان. `publicKeyB64` بيتمرر في التستات بس؛ التطبيق بيستخدم
     * المفتاح المثبّت.
     */
    fun verify(body: ByteArray, signatureB64: String, publicKeyB64: String = PINNED_PUBLIC_KEY): Result {
        if (publicKeyB64.isBlank()) return Result.Bad("مفيش مفتاح عام مثبّت، فمفيش حزمة موقّعة بتتقبل")
        if (signatureB64.isBlank()) return Result.Bad("التوقيع فاضي")
        if (body.isEmpty()) return Result.Bad("جسم البيان فاضي")
        val keyBytes = PkgBase64.decode(publicKeyB64) ?: return Result.Bad("المفتاح العام مش base64 صحيح")
        val sigBytes = PkgBase64.decode(signatureB64) ?: return Result.Bad("التوقيع مش base64 صحيح")
        val key = try {
            KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(keyBytes))
        } catch (e: Exception) {
            return Result.Bad("المفتاح العام مش مفتاح EC صالح")
        }
        return try {
            val s = Signature.getInstance(ALG)
            s.initVerify(key)
            s.update(body)
            if (s.verify(sigBytes)) Result.Ok else Result.Bad("التوقيع مش مطابق للبيان")
        } catch (e: Exception) {
            Result.Bad("التحقق من التوقيع فشل: " + e.javaClass.simpleName)
        }
    }

    /** نفس التحقق على بيان مقروء: بيرجع نتيجة القراءة الأول، وبعدها التوقيع. */
    fun verifyManifest(text: String?, publicKeyB64: String = PINNED_PUBLIC_KEY): Result {
        return when (val parsed = PkgManifests.parse(text)) {
            is PkgManifests.Parsed.Rejected -> Result.Bad(parsed.why)
            is PkgManifests.Parsed.Ok -> verify(
                parsed.body.toByteArray(Charsets.UTF_8),
                parsed.manifest.signature,
                publicKeyB64,
            )
        }
    }
}
