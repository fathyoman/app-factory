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
