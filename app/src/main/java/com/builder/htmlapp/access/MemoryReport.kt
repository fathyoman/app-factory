package com.builder.htmlapp.access

/** Parses only Android's actual meminfo process table. Missing values are never estimated. */
internal object MemoryReport {
    private val summary = Regex("^\\s*(Total RAM|Free RAM|Used RAM|Lost RAM|ZRAM):\\s*(.+)$", RegexOption.IGNORE_CASE)
    private val process = Regex("^\\s*([0-9,]+)K:\\s+([^\\s]+)(?:\\s+\\(pid [0-9]+\\))?.*$")

    data class Entry(val packageName: String, val label: String, val pssKb: Long)

    fun entries(raw: String, labels: Map<String, String> = emptyMap()): List<Entry> {
        val lines = raw.lineSequence().toList()
        val start = lines.indexOfFirst { it.trim().equals("Total PSS by process:", ignoreCase = true) }
        if (start < 0) return emptyList()
        val found = ArrayList<Entry>()
        for (line in lines.drop(start + 1)) {
            val trimmed = line.trim()
            if (trimmed.startsWith("Total PSS by ", ignoreCase = true)) break
            val m = process.matchEntire(line) ?: continue
            val kb = m.groupValues[1].replace(",", "").toLongOrNull() ?: continue
            val processName = m.groupValues[2]
            if (processName == "TOTAL") continue
            val pkg = processName.substringBefore(':')
            val label = labels[pkg] ?: labels[processName] ?: pkg
            found.add(Entry(pkg, label, kb))
        }
        return found.sortedByDescending { it.pssKb }.take(12)
    }

    fun render(raw: String, labels: Map<String, String> = emptyMap()): String {
        if (raw.isBlank()) return "أندرويد مرجّعش تقرير ذاكرة."
        val out = StringBuilder("تقرير الرام من أندرويد (dumpsys meminfo)\n")
        var totals = 0
        for (line in raw.lineSequence()) {
            val m = summary.find(line) ?: continue
            out.append(m.groupValues[1]).append(": ").append(m.groupValues[2].trim()).append('\n')
            totals++
        }
        val rows = entries(raw, labels)
        if (rows.isNotEmpty()) {
            out.append("\nأعلى التطبيقات/العمليات حسب PSS:\n")
            rows.forEachIndexed { index, e ->
                out.append(index + 1).append(". ").append(e.label)
                    .append(" (").append(e.packageName).append(") — ")
                    .append(e.pssKb).append(" KB\n")
            }
        } else {
            out.append("\nأندرويد لم يعرض قائمة PSS لكل التطبيقات في التقرير ده؛ مش هخمن استهلاك أي تطبيق.\n")
        }
        if (totals == 0) out.append("ملخص الرام مش ظاهر في صيغة التقرير دي.\n")
        out.append("\nPSS قياس من النظام وقت الفحص، مش وعد بمقدار الرام اللي هترجع بعد الإغلاق.\n")
        return out.toString().trim()
    }
}