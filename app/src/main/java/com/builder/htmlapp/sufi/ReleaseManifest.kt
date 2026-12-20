package com.builder.htmlapp.sufi

/**
 * فين بيان الكتب الأحدث — من قايمة الإصدارات نفسها، مش من "آخر إصدار".
 *
 * السبب: `releases/latest` مش بيعتبر الـpre-release إصدار، فالتطبيق كان بيقرا بيان 1284 وكل النسخ
 * اللي بعدها (1287 لحد 1292) مش شايفها. القايمة (`/releases`) فيها كل حاجة، فالاختيار بيتم منها:
 * أعلى رقم `nova-<n>` عنده ملف `manifest.txt`، ومش draft.
 *
 * مفيش مكتبة JSON هنا عن قصد: الدالة دي بتتّست على JVM من غير أندرويد، فبتقرا الشكلين اللي
 * GitHub بيرجّعهم بالظبط، ولو الشكل اتغيّر بترجّع null (والتطبيق بيكمّل باللي عنده) بدل ما تخترع رابط.
 */
object ReleaseManifest {

    private val TAG = Regex("\"tag_name\"\\s*:\\s*\"nova-(\\d+)\"")
    private val ASSET = Regex("\"browser_download_url\"\\s*:\\s*\"([^\"]*manifest\\.txt)\"")
    private val DRAFT = Regex("\"draft\"\\s*:\\s*true")

    /** رابط بيان أحدث نسخة منشورة، أو null لو مفيش ولا نسخة فيها بيان. */
    fun pick(releasesJson: String): String? {
        val text = releasesJson ?: return null
        val tags = TAG.findAll(text).toList()
        if (tags.isEmpty()) { return null }
        var bestSeq = -1L
        var bestUrl: String? = null
        for ((i, m) in tags.withIndex()) {
            val seq = m.groupValues[1].toLongOrNull() ?: continue
            /* كل إصدار من الـtag بتاعه لحد الـtag اللي بعده: ده اللي بيخلي الرابط اللي بنلاقيه
               بتاع الإصدار ده مش إصدار تاني. */
            val from = m.range.first
            val to = if (i + 1 < tags.size) tags[i + 1].range.first else text.length
            val block = text.substring(from, to)
            if (DRAFT.containsMatchIn(block)) { continue }
            val url = ASSET.find(block)?.groupValues?.get(1) ?: continue
            if (seq > bestSeq) { bestSeq = seq; bestUrl = url }
        }
        return bestUrl
    }
}
