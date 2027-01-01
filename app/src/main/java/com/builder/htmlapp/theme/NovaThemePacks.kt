package com.builder.htmlapp.theme

import org.json.JSONObject

/**
 * ثيمات الحزم: الثيم بقى ملف JSON في حزمة، مش كود جوّه الـAPK.
 *
 * ليه الملف ده موجود: الثيمات الـ١١ اللي في [NovaThemes] مكتوبة Java، فأي ثيم جديد (أو تغيير
 * في واحد قديم) محتاج نسخة تطبيق كاملة. فا طلب من أول يوم إن الشكل يتغير من غير APK. هنا
 * الثيم بيتقرا من `packs/<id>/current/theme.json` — نفس مكان الحزم اللي [com.builder.htmlapp.packs.PackInstall]
 * بيثبت فيها — وبيتحوّل لـ[NovaTheme] زي أي ثيم مبني.
 *
 * القاعدة اللي بتحمي الشكل: **مفاتيح الـtokens بتتقرا من الثيم المبني نفسه** ([NovaThemes] ·
 * classic)، مش من قايمة مكتوبة هنا. يعني لو مفتاح جديد اتضاف للثيمات المبنيّة، أي حزمة ناقصة
 * المفتاح ده بترفض لوحدها — مفيش قايمة تانية تتنسى.
 *
 * اللي الملف ما بيعملهوش: ما بينزّلش حزمة، وما بيتحققش من توقيعها (ده شغل [com.builder.htmlapp.pkg.PkgSign]
 * و[com.builder.htmlapp.pkg.PkgCompat]). هنا قراءة ملف ثيم مثبّت وفحص شكله بس.
 */
object NovaThemePacks {

    /** اسم ملف الثيم جوّه مجلد الحزمة النشط. */
    const val FILE = "theme.json"

    private val ID_RE = Regex("^[a-z0-9][a-z0-9_-]{1,40}$")
    private val COLOR_RE = Regex("^#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})$")

    data class Loaded(val themes: List<NovaTheme>, val dropped: List<String>)

    /** مفاتيح الـtokens اللي أي ثيم لازم يوفّرها كلها. بتتقرا من الثيم المبني الافتراضي. */
    fun requiredTokens(): Set<String> {
        val base = NovaThemes.get(NovaThemes.DEFAULT)
        return LinkedHashSet(base.tokens.keys)
    }

    /**
     * بيقرا الحزم المثبتة. `packIds` أسماء المجلدات تحت مجلد الحزم، و`read` بيقرا ملف بالنسبة
     * لاسم الحزمة (زي `orbit` → `theme.json`). الاتنين دوال عشان التست يشتغل من غير أندرويد.
     */
    fun load(packIds: () -> List<String>, read: (String, String) -> String?): Loaded {
        val required = requiredTokens()
        val out = ArrayList<NovaTheme>()
        val dropped = ArrayList<String>()
        val seen = HashSet<String>(NovaThemes.all().map { it.id })
        for (pack in packIds().sorted()) {
            val text = read(pack, FILE) ?: continue
            val parsed = parseOne(text, required)
            when (parsed) {
                is One.Bad -> dropped.add(pack + ": " + parsed.why)
                is One.Ok -> {
                    val theme = parsed.theme
                    if (!seen.add(theme.id)) {
                        dropped.add(pack + ": المعرّف " + theme.id + " مستخدم بالفعل")
                    } else {
                        out.add(theme)
                    }
                }
            }
        }
        return Loaded(out, dropped)
    }

    private sealed class One {
        data class Ok(val theme: NovaTheme) : One()
        data class Bad(val why: String) : One()
    }

    private fun parseOne(text: String, required: Set<String>): One {
        val root = try {
            JSONObject(text)
        } catch (e: Exception) {
            return One.Bad("ملف الثيم مش JSON صحيح")
        }
        val id = root.optString("id").trim()
        if (!ID_RE.matches(id)) return One.Bad("معرّف ثيم مش صالح: " + (if (id.isEmpty()) "(فاضي)" else id))
        val titleAr = root.optString("title_ar").trim()
        if (titleAr.isEmpty()) return One.Bad("الثيم " + id + " مالوش اسم عربي")
        val titleEn = root.optString("title_en").trim()
        val bars = ArrayList<Int>()
        for (key in listOf("status_bar", "nav_bar", "splash")) {
            val raw = root.optString(key).trim()
            if (!COLOR_RE.matches(raw)) return One.Bad("لون " + key + " مش صالح في " + id + ": " + raw)
            bars.add(parseColor(raw))
        }
        val tokensObj = root.optJSONObject("tokens") ?: return One.Bad("الثيم " + id + " مالوش tokens")
        val tokens = LinkedHashMap<String, String>()
        for (key in required) {
            val v = tokensObj.optString(key, "")
            if (v.isEmpty()) return One.Bad("الثيم " + id + " ناقص token: " + key)
            tokens[key] = v
        }
        return One.Ok(NovaTheme(id, titleAr, titleEn, bars[0], bars[1], bars[2], tokens))
    }

    /** #rrggbb أو #aarrggbb → اللون اللي أندرويد بيفهمه. */
    fun parseColor(raw: String): Int {
        val hex = raw.trim().removePrefix("#")
        val value = hex.toLong(16)
        return if (hex.length == 8) value.toInt() else (0xFF000000L or value).toInt()
    }
}
