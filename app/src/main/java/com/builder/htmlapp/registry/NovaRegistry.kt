package com.builder.htmlapp.registry

import org.json.JSONObject

/**
 * سجل نوفا: كل عنصر في التطبيق بمعرّف ثابت، في مكان واحد.
 *
 * ليه الملف ده موجود: قبل كده الأزرار والأدوات والجسور كانت معروفة من الكود بس — يعني مفيش
 * مكان واحد تقدر تسأل فيه «إيه العناصر اللي عندي، ووظيفة كل واحد إيه، ومين بيستخدمه». وكل
 * زرار مالوش `id` في الصفحة (١٣٥ زرار) مكانش ليه معرّف أصلًا.
 *
 * السجل بيتولّد من الكود بـ`scripts/gen-registry.mjs` وبيتحفظ في `assets/nova-registry.json`،
 * فالصفحة بتقراه بـ`Android.readAsset` والشل بيقراه من الأصول: مصدر واحد للاتنين.
 *
 * اللي الملف ده بيعمله: بيقرا السجل وبيتحقق منه وقت التشغيل. اللي ما بيعملهوش: ما بيخترعش عنصر
 * ولا بيصلّح سجل بايظ — العنصر الغلط بيتشال بسبب، والعيوب بتترجع في [Loaded.problems] عشان
 * تظهر بدل ما تتغطى.
 */
object NovaRegistry {

    /** اسم الملف في الأصول. */
    const val ASSET = "nova-registry.json"

    /**
     * مجلد الحزم المثبّتة، نسبةً لـ`filesDir`. الاتفاق ده هو اللي [withInstalled] بيقرا منه،
     * ومدير الحزم هو اللي بيكتب فيه — عشان السجل يقرا الحزم المثبتة، لازم يبقى فيه مكان واحد
     * متفق عليه. مفيش مجلد = مفيش حزم مثبتة، مش خطأ.
     */
    const val PACKS_DIR = "packs"

    /** اسم ملف الثيم جوّه نسخة الحزمة النشطة على الجهاز. */
    const val PACK_THEME = "theme.json"

    /** عنصر واحد: مين هو، شكله إيه، ومين بينفّذه. */
    data class Entry(
        val id: String,
        val kind: String,
        val surface: String,
        val titleAr: String,
        val owner: String,
        val function: String,
        val state: String,
        val version: Int,
        val testRefs: List<String>,
    )

    /** نتيجة القراءة: اللي دخل، واللي اتشال وليه. */
    data class Loaded(val entries: List<Entry>, val dropped: List<String>) {

        val broken: Int get() = entries.count { it.state == "broken" }

        fun byId(id: String): Entry? = entries.firstOrNull { it.id == id }

        fun ofKind(kind: String): List<Entry> = entries.filter { it.kind == kind }

        /**
         * عيوب في السجل نفسه: معرّف مكرر، عنصر بلا وظيفة، نسخة مش صالحة. القايمة فاضية = سليم.
         * الفحص هنا هو قاعدة فا: ممنوع عنصر مالوش وظيفة حقيقية.
         */
        fun problems(): List<String> {
            val out = ArrayList<String>()
            val seen = HashSet<String>()
            for (e in entries) {
                if (!seen.add(e.id)) out.add("معرّف مكرر: " + e.id)
                if (e.function.isBlank()) out.add("عنصر بلا وظيفة: " + e.id)
                if (e.version < 1) out.add("نسخة مش صالحة: " + e.id)
            }
            return out
        }
    }

    /** حزمة مثبّتة على الجهاز، زي ما السجل بيسجّلها: المعرّف والاسم والنسخة. */
    data class InstalledPack(val id: String, val titleAr: String, val version: Int)

    /**
     * بيضم الحزم المثبّتة على الجهاز للسجل المقروء من الأصول.
     *
     * ليه: السجل في الأصول بيتولّد وقت البناء، فهو عارف حزم `packs/dist` بس. اللي بيتثبت على
     * الجهاز بعد كده مش موجود فيه، فسؤال «إيه الثيمات اللي عندي» كان هيتقسم على مكانين. الدالة
     * دي بتخلي السجل هو المصدر الوحيد للاتنين: الأزرار والثيمات، المبني والمثبّت.
     *
     * القواعد: معرّف الحزمة بيبقى `pack.<id>` (نفس اللي المولّد بيكتبه)، فالحزمة اللي في الريبو
     * واللي على الجهاز بيتحلّوا على نفس الصف — والمثبّت بيكسب لأن حالته الحقيقية على الجهاز.
     * الحزمة بلا معرّف أو المكررة بتتشال بسبب في [Loaded.dropped]، مش بتختفي بصمت.
     */
    fun withInstalled(loaded: Loaded, installed: List<InstalledPack>): Loaded {
        if (installed.isEmpty()) return loaded
        val entries = ArrayList(loaded.entries)
        val dropped = ArrayList(loaded.dropped)
        val at = HashMap<String, Int>()
        for (i in entries.indices) at[entries[i].id] = i
        val seen = HashSet<String>()
        for (pack in installed) {
            val id = pack.id.trim()
            if (id.isEmpty()) {
                dropped.add("حزمة مثبّتة بلا معرّف")
                continue
            }
            if (!seen.add(id)) {
                dropped.add("حزمة مثبّتة مكررة: " + id)
                continue
            }
            val entry = Entry(
                id = "pack." + id,
                kind = "pack",
                surface = "installed",
                titleAr = if (pack.titleAr.isBlank()) id else pack.titleAr,
                owner = "الجهاز",
                function = "حزمة ثيم مثبّتة على الجهاز: بتتقرا من packs/ وبتظهر في السجل زي أي عنصر",
                state = "on",
                version = if (pack.version < 1) 1 else pack.version,
                testRefs = emptyList(),
            )
            val i = at[entry.id]
            if (i != null) entries[i] = entry else {
                at[entry.id] = entries.size
                entries.add(entry)
            }
        }
        return Loaded(entries, dropped)
    }

    /** مهارة جاية من حزمة مثبّتة: معرّفها في مكتبة المهارات، واسمها، وسطر «امتى»، واسم حزمتها. */
    data class InstalledSkill(val id: String, val titleAr: String, val whenLine: String, val pack: String)

    /**
     * بيضم مهارات الحزم المثبّتة للسجل، زي ما [withInstalled] بتعمل مع الثيمات.
     *
     * ليه: الحزمة بتغيّر سلوك الموديل (المهارة بتتحقن في الـprompt)، فالسؤال «إيه المهارات اللي
     * دخلت من حزم» لازم يبقى ليه إجابة في السجل، مش في مجلد على الجهاز بس. المعرّف `skill.<id>`
     * هو نفسه اللي المولّد بيكتبه للمهارات المشحونة، فالصفوف بتتحلّ على واحد — والمثبّت بيكسب.
     */
    fun withInstalledSkills(loaded: Loaded, skills: List<InstalledSkill>): Loaded {
        if (skills.isEmpty()) return loaded
        val entries = ArrayList(loaded.entries)
        val dropped = ArrayList(loaded.dropped)
        val at = HashMap<String, Int>()
        for (i in entries.indices) at[entries[i].id] = i
        val seen = HashSet<String>()
        for (s in skills) {
            val id = s.id.trim()
            if (id.isEmpty()) {
                dropped.add("مهارة مثبّتة بلا معرّف")
                continue
            }
            if (!seen.add(id)) {
                dropped.add("مهارة مثبّتة مكررة: " + id)
                continue
            }
            val entry = Entry(
                id = "skill." + id,
                kind = "skill",
                surface = "installed",
                titleAr = if (s.titleAr.isBlank()) id else s.titleAr,
                owner = if (s.pack.isBlank()) "الجهاز" else "الحزمة " + s.pack,
                function = if (s.whenLine.isBlank()) "مهارة مثبتة من حزمة" else s.whenLine,
                state = "on",
                version = 1,
                testRefs = emptyList(),
            )
            val i = at[entry.id]
            if (i != null) entries[i] = entry else {
                at[entry.id] = entries.size
                entries.add(entry)
            }
        }
        return Loaded(entries, dropped)
    }

    /**
     * بيقرا نص السجل. `null` أو فاضي مش استثناء: بيرجع سجل فاضي بسبب واضح، لأن شاشة الحالة
     * لازم تقول «مش مقروء» بدل ما تقع.
     */
    fun parse(json: String?): Loaded {
        if (json.isNullOrBlank()) return Loaded(emptyList(), listOf("السجل مش موجود"))
        val root = try {
            JSONObject(json)
        } catch (e: Exception) {
            return Loaded(emptyList(), listOf("السجل مش مقروء: " + e.javaClass.simpleName))
        }
        val arr = root.optJSONArray("entries") ?: return Loaded(emptyList(), listOf("مفيش قايمة entries"))
        val dropped = ArrayList<String>()
        val out = ArrayList<Entry>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id").trim()
            if (id.isEmpty()) {
                dropped.add("عنصر رقم " + i + " بلا معرّف")
                continue
            }
            val refs = o.optJSONArray("test_refs")
            val tests = ArrayList<String>()
            if (refs != null) for (j in 0 until refs.length()) tests.add(refs.optString(j))
            out.add(
                Entry(
                    id = id,
                    kind = o.optString("kind"),
                    surface = o.optString("surface"),
                    titleAr = o.optString("title_ar"),
                    owner = o.optString("owner"),
                    function = o.optString("function"),
                    state = o.optString("state"),
                    version = o.optInt("version", 0),
                    testRefs = tests,
                )
            )
        }
        return Loaded(out, dropped)
    }
}
