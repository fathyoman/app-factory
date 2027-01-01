package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.Risk
import com.builder.htmlapp.engine.ToolSkill

/**
 * أدوات تحليل من غير أي كتابة: مصفوفة قرار، وتقرير الأسبوع من البيانات المحفوظة.
 *
 * الاتنين بيقروا من حاجة موجودة (وسايط أو المخزن) وبيرجّعوا حساب — مفيش تخمين ومفيش كتابة.
 */
object NativeThinkSkills {

    const val ARG_OPTIONS = "options"
    const val ARG_WEIGHTS = "weights"
    const val ARG_DAYS = "days"

    /**
     * مصفوفة قرار: كل سطر «اسم:قيمة١,قيمة٢,...» والأوزان «٠.٦,٠.٤».
     * بيرجّع ترتيب بالمجموع المرجّح. عدد القيم لازم يساوي عدد الأوزان، وإلا رفض.
     */
    fun matrix(options: String, weights: String): Pair<Boolean, String> {
        val ws = weights.split(",", " ").filter { it.isNotBlank() }.map { it.trim().toDoubleOrNull() }
        if (ws.isEmpty() || ws.any { it == null }) return false to "الأوزان لازم تكون أرقام مفصولة بفاصلة."
        val w = ws.map { it!! }
        val rows = ArrayList<Triple<String, List<Double>, Double>>()
        for (line in options.split("\n")) {
            val l = line.trim()
            if (l.isEmpty()) continue
            val name = l.substringBefore(":").trim()
            val vals = l.substringAfter(":", "").split(",").filter { it.isNotBlank() }
                .map { it.trim().toDoubleOrNull() ?: return false to ("قيمة مش رقم في «" + name + "».") }
            if (name.isEmpty()) return false to "سطر من غير اسم."
            if (vals.size != w.size) {
                return false to ("«" + name + "» فيها " + vals.size + " قيمة والأوزان " + w.size + " — لازم يتساووا.")
            }
            val score = vals.indices.sumOf { vals[it] * w[it] }
            rows.add(Triple(name, vals, score))
        }
        if (rows.isEmpty()) return false to "مفيش بدائل أقارنها."
        val ranked = rows.sortedByDescending { it.third }
        val sb = StringBuilder("الترتيب بالمجموع المرجّح:\n")
        ranked.forEachIndexed { i, r ->
            sb.append(i + 1).append(". ").append(r.first).append(" = ")
                .append(String.format(java.util.Locale.US, "%.2f", r.third))
            if (i == 0 && ranked.size > 1) sb.append("  ← الأعلى")
            sb.append("\n")
        }
        return true to sb.toString().trimEnd()
    }

    /** تقرير الأسبوع من المخزن: مهام، وقت، ورد، حفظ، محاسبة. مفيش كتابة. */
    fun weekly(store: NovaStore, now: Long, days: Int): Pair<Boolean, String> {
        val since = now - days * 86_400_000L
        val tasks = store.readAll("tasks")
        val done = tasks.count { it.fields["done"] == "1" }
        val open = tasks.size - done
        val minutes = store.readAll("time_log")
            .filter { (it.text("ts").toLongOrNull() ?: 0L) >= since }
            .sumOf { it.number("minutes") }
        val wirdDays = store.readAll("wird").filter { (it.text("ts").toLongOrNull() ?: 0L) >= since }
            .map { it.text("day") }.toSet().size
        val hifz = store.readAll("hifz").filter { (it.text("ts").toLongOrNull() ?: 0L) >= since }.size
        val scores = store.readAll("muhasaba").takeLast(days).map { it.number("score") }
        val avg = if (scores.isEmpty()) null else scores.average()
        val sb = StringBuilder()
        sb.append("آخر ").append(days).append(" يوم:\n")
        sb.append("مهام: خلصت ").append(done).append(" ومفتوحة ").append(open).append("\n")
        sb.append("وقت مسجل: ").append(minutes).append(" دقيقة\n")
        sb.append("أيام الورد: ").append(wirdDays).append(" من ").append(days).append("\n")
        sb.append("مدخلات الحفظ: ").append(hifz).append("\n")
        sb.append("المحاسبة: ").append(
            if (avg == null) "مفيش" else String.format(java.util.Locale.US, "%.1f", avg) + "/10"
        )
        return true to sb.toString()
    }

    fun ids(enabled: Boolean, store: NovaStore): List<String> = build(enabled, store) { 0L }.map { it.id }

    fun build(enabled: Boolean, store: NovaStore, now: () -> Long): List<ToolSkill> {
        if (!enabled) return emptyList()
        return listOf(
            tool(
                "decision_matrix",
                "قارن بدائل بأوزان. الوسايط: " + ARG_OPTIONS + " (سطر لكل بديل «اسم:قيمة,قيمة»)، " + ARG_WEIGHTS + ".",
                mapOf(ARG_OPTIONS to "البدائل", ARG_WEIGHTS to "الأوزان")
            ) { args -> matrix(args[ARG_OPTIONS] ?: "", args[ARG_WEIGHTS] ?: "") },
            tool(
                "weekly_report",
                "تقرير الأسبوع من البيانات المحفوظة. الوسيط " + ARG_DAYS + " اختياري (٧ افتراضيًا).",
                emptyMap()
            ) { args -> weekly(store, now(), (args[ARG_DAYS]?.toIntOrNull() ?: 7).coerceIn(1, 90)) }
        )
    }

    private fun tool(
        id: String,
        description: String,
        required: Map<String, String>,
        run: (Map<String, String>) -> Pair<Boolean, String>
    ): ToolSkill = object : ToolSkill {
        override val id: String get() = id
        override val description: String
            get() = if (required.isEmpty()) description
            else description + " الوسايط المطلوبة: " + required.keys.joinToString(", ") + "."
        override fun risk(args: Map<String, String>): Risk = Risk.SAFE
        override fun execute(args: Map<String, String>): Pair<Boolean, String> {
            for (k in required.keys) {
                if ((args[k] ?: "").isBlank()) return false to "ناقص وسيط: " + k + "."
            }
            return try { run(args) } catch (t: Throwable) { false to "الأداة وقعت قبل ما تخلص." }
        }
    }
}
