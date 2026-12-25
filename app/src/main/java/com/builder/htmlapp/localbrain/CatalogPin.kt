package com.builder.htmlapp.localbrain

import android.content.SharedPreferences
import org.json.JSONObject

/**
 * موديل اختاره فتحي من كتالوج الموديلات، محفوظ كـpin المحرك بيشغّله زي التلاتة المثبتين.
 *
 * القواعد اللي الملف ده بيحرسها:
 *  - المحرك مايتغيّرش: الناتج [GgufPin]، و`url()` بتاعه بيتكوّن من repo/revision/file زي أي pin.
 *  - النسخة لازم تكون كوميت كامل: الفرع بيتحرك، والملف اللي بيتنزّل النهارده مش هو اللي بكره.
 *  - مفيش تنزيل من غير بصمة: صفحة بتقول «نزّل» من غير sha256 بترجع رفض، مش تخمين.
 *  - المساحة المطلوبة ماتقلّش عن حجم الملف: الرقم ده هو اللي بيتقال لفتحي قبل أول بايت.
 *  - اسم الملف في جذر المستودع بس: مفيش `/` ولا `..`، فالملف مايتكتبش بره مجلد الموديلات.
 *
 * كل رفض بيرجع سبب بالعربي، والشاشة بتقوله زي ما هو.
 */
object CatalogPin {
    /** بادئة النوع في `tier`، عشان الموديل الكتالوجي مايتلخبطش مع "4b"/"1.7b"/"0.6b". */
    const val TIER_PREFIX = "cat:"

    private const val KEY = "catalogPin"
    private val ID = Regex("^[a-z0-9][a-z0-9._-]{0,63}$")
    private val REPO = Regex("^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$")
    private val REV = Regex("^[0-9a-f]{40}$")
    private val SHA = Regex("^[0-9a-f]{64}$")

    sealed class Parsed {
        data class Ok(val pin: GgufPin) : Parsed()
        data class Bad(val why: String) : Parsed()
    }

    fun idOf(pin: GgufPin): String = pin.tier.removePrefix(TIER_PREFIX)

    /** البيانات اللي بتيجي من الصفحة → pin، أو رفض بسبب. */
    fun parse(json: String?): Parsed {
        if (json.isNullOrBlank()) return Parsed.Bad("مفيش بيانات للموديل.")
        val o = try {
            JSONObject(json)
        } catch (t: Throwable) {
            return Parsed.Bad("بيانات الموديل مش مقروءة.")
        }
        val id = o.optString("id", "").trim()
        if (!ID.matches(id)) return Parsed.Bad("معرّف الموديل مش مقبول.")
        val label = o.optString("label", "").trim()
        if (label.isEmpty() || label.length > 60) return Parsed.Bad("اسم الموديل مش مقبول.")
        val repo = o.optString("repo", "").trim()
        if (!REPO.matches(repo)) return Parsed.Bad("المصدر لازم يكون owner/name على Hugging Face.")
        val rev = o.optString("revision", "").trim().lowercase()
        if (!REV.matches(rev)) return Parsed.Bad("النسخة لازم تكون كوميت كامل (٤٠ حرف)، مش اسم فرع.")
        val file = o.optString("file", "").trim()
        if (!file.endsWith(".gguf") || file.contains('/') || file.contains("..")) {
            return Parsed.Bad("اسم الملف لازم يكون ملف gguf في جذر المستودع.")
        }
        val bytes = o.optLong("bytes", 0L)
        if (bytes <= 0L) return Parsed.Bad("حجم الملف مش معروف.")
        val sha = o.optString("sha256", "").trim().lowercase()
        if (!SHA.matches(sha)) return Parsed.Bad("بصمة الملف ناقصة — مش هينزل من غيرها.")
        val ram = o.optLong("needFreeRamBytes", 0L)
        if (ram <= 0L) return Parsed.Bad("رام الموديل مش معروفة.")
        val disk = o.optLong("needFreeDiskBytes", 0L)
        if (disk < bytes) return Parsed.Bad("المساحة المطلوبة أقل من حجم الملف.")
        return Parsed.Ok(
            GgufPin(
                tier = TIER_PREFIX + id,
                label = label,
                model = label,
                repo = repo,
                revision = rev,
                file = file,
                bytes = bytes,
                sha256 = sha,
                needFreeRamBytes = ram,
                needFreeDiskBytes = disk
            )
        )
    }

    /** نفس البيانات راجعة للصفحة، عشان الشاشة تقرا اختيارها من مكان واحد. */
    fun toJson(pin: GgufPin): String = JSONObject()
        .put("id", idOf(pin))
        .put("label", pin.label)
        .put("repo", pin.repo)
        .put("revision", pin.revision)
        .put("file", pin.file)
        .put("bytes", pin.bytes)
        .put("sha256", pin.sha256)
        .put("needFreeRamBytes", pin.needFreeRamBytes)
        .put("needFreeDiskBytes", pin.needFreeDiskBytes)
        .put("url", pin.url())
        .toString()

    /** الاختيار المحفوظ. بيانات بايظة بترجع null — مش بتوقف التطبيق. */
    fun load(prefs: SharedPreferences): GgufPin? {
        val raw = try {
            prefs.getString(KEY, null)
        } catch (t: Throwable) {
            null
        }
        return (parse(raw) as? Parsed.Ok)?.pin
    }

    fun store(prefs: SharedPreferences, pin: GgufPin?) {
        val e = prefs.edit()
        if (pin == null) e.remove(KEY) else e.putString(KEY, toJson(pin))
        e.apply()
    }

    fun clear(prefs: SharedPreferences) = store(prefs, null)
}
