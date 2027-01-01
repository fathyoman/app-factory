package com.builder.htmlapp.nativeui

/**
 * أدوات النص: تنقية الأسرار، فحص الأسرار المسرّبة، مقارنة نصين، وفحص رابط.
 *
 * كلها من غير أندرويد ومن غير شبكة: الرابط بيتبص عليه شكله، ما بيتفتحش. ده فرق مهم — أداة
 * «افحص الرابط» اللي بتفتح الرابط بتبقى هي الخطر اللي بتدور عليه.
 */
object ToolText {

    data class Out(val ok: Boolean, val text: String)

    private val email = Regex("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}")
    private val cardLike = Regex("\\b(?:\\d[ \\-]?){13,19}\\b")
    private val iban = Regex("\\b[A-Z]{2}\\d{2}[A-Z0-9]{10,30}\\b")
    private val egPhone = Regex("(?:\\+?20|0)?1[0125]\\d{8}\\b")

    /** بيمسح اللي بيتعرّف عليه كبيانات شخصية. اللي مش متأكد منه بيسيبه. */
    fun redact(text: String): Out {
        if (text.isBlank()) return Out(false, "مفيش نص.")
        var out = text
        var n = 0
        fun mask(r: Regex, label: String) {
            out = r.replace(out) { _ -> n++; label }
        }
        mask(iban, "[IBAN]")
        mask(email, "[بريد]")
        mask(egPhone, "[تليفون]")
        out = cardLike.replace(out) { m ->
            val digits = m.value.filter { it.isDigit() }
            if (digits.length in 13..19) {
                n++
                "[رقم]"
            } else {
                m.value
            }
        }
        /* النص بيرجع زي ما هو لما مفيش حاجة اتمسحت: الأداة وظيفتها ترجّع النص، مش تقول «مفيش». */
        return Out(true, out)
    }

    private val secretPatterns = listOf(
        "مفتاح Google" to Regex("AIza[0-9A-Za-z_\\-]{20,}"),
        "مفتاح OpenAI/Stripe" to Regex("\\b(?:sk|pk)[-_][0-9A-Za-z_\\-]{16,}"),
        "توكن GitHub" to Regex("\\bgh[pousr]_[0-9A-Za-z]{20,}"),
        "توكن Slack" to Regex("\\bxox[baprs]-[0-9A-Za-z\\-]{10,}"),
        "مفتاح خاص" to Regex("-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----"),
        "JWT" to Regex("\\beyJ[0-9A-Za-z_\\-]{10,}\\.[0-9A-Za-z_\\-]{10,}\\.[0-9A-Za-z_\\-]{5,}"),
        "Bearer" to Regex("(?i)bearer\\s+[0-9A-Za-z._\\-]{16,}")
    )

    /** بيدوّر على مفاتيح مسرّبة في نص أو كود، وبيرجّع النوع والسطر — مش المفتاح نفسه. */
    fun secretScan(text: String): Out {
        if (text.isBlank()) return Out(false, "مفيش نص.")
        val found = ArrayList<String>()
        for ((label, r) in secretPatterns) {
            val m = r.find(text) ?: continue
            val line = text.substring(0, m.range.first).count { it == '\n' } + 1
            found.add("• " + label + " — سطر " + line)
        }
        return if (found.isEmpty()) {
            Out(true, "مفيش مفاتيح أو توكنات باينة في النص ده.")
        } else {
            Out(true, "لقيت حاجات مسرّبة:\n" + found.joinToString("\n") + "\n\nمتشاركش النص ده زي ما هو.")
        }
    }

    /** مقارنة سطر بسطر: اللي اتشال، اللي اتضاف، وعدد اللي اتغيّر. */
    fun compare(a: String, b: String): Out {
        val x = a.split('\n')
        val y = b.split('\n')
        val removed = x.filter { it.isNotBlank() && y.none { o -> o == it } }
        val added = y.filter { it.isNotBlank() && x.none { o -> o == it } }
        if (removed.isEmpty() && added.isEmpty()) return Out(true, "النصين زي بعض في السطور.")
        val sb = StringBuilder()
        sb.append("اتشال ").append(removed.size).append(" سطر، واتضاف ").append(added.size).append(" سطر.")
        if (removed.isNotEmpty()) {
            sb.append("\n\nاتشال:")
            removed.take(10).forEach { sb.append("\n- ").append(cut(it)) }
            if (removed.size > 10) sb.append("\n… و").append(removed.size - 10).append(" كمان")
        }
        if (added.isNotEmpty()) {
            sb.append("\n\nاتضاف:")
            added.take(10).forEach { sb.append("\n+ ").append(cut(it)) }
            if (added.size > 10) sb.append("\n… و").append(added.size - 10).append(" كمان")
        }
        return Out(true, sb.toString())
    }

    /**
     * فحص شكلي للرابط من غير ما يتفتح: http بدل https، عنوان IP، شرطة في النطاق، @ في العنوان،
     * نطاق فرعي كتير، امتداد مشهور، أو نطاق مش عربي.
     */
    fun linkCheck(url: String): Out {
        val u = url.trim()
        if (u.isEmpty()) return Out(false, "مفيش رابط.")
        val lower = u.lowercase()
        val host = Regex("^[a-z]+://([^/?#]+)").find(lower)?.groupValues?.get(1)
            ?: lower.substringBefore('/').substringBefore('?')
        val bare = host.substringAfter('@').substringBefore(':')
        val signs = ArrayList<String>()
        if (lower.startsWith("http://")) signs.add("مش مشفّر (http مش https)")
        if (Regex("^\\d{1,3}(\\.\\d{1,3}){3}$").matches(bare)) signs.add("عنوان IP بدل اسم موقع")
        if (u.contains("@")) signs.add("فيه @ في العنوان — اللي قبله ممكن يخدعك")
        if (bare.count { it == '.' } >= 4) signs.add("نطاق فرعي كتير")
        if (bare.split('.').any { it.startsWith("xn--") }) signs.add("اسم دولي مشفّر (xn--)")
        val shorteners = listOf("bit.ly", "t.co", "tinyurl.com", "goo.gl", "cutt.ly", "is.gd", "rb.gy")
        if (shorteners.any { bare == it || bare.endsWith(".$it") }) signs.add("مختصر رابط — الوجهة مخفية")
        val lookalike = listOf("whatsapp", "telegram", "facebook", "instagram", "google", "paypal", "vodafone")
        for (brand in lookalike) {
            if (bare.contains(brand) && !bare.endsWith("$brand.com") && !bare.endsWith("$brand.net") &&
                !bare.endsWith("$brand.org")
            ) {
                signs.add("بيشبه " + brand + " بس مش موقعه")
                break
            }
        }
        if (bare.count { it == '-' } >= 4) signs.add("شرطات كتير في الاسم")
        return if (signs.isEmpty()) {
            Out(true, "شكله عادي: " + bare + ". ده فحص شكلي بس، مش ضمان — متدخلش بياناتك قبل ما تتأكد من المصدر.")
        } else {
            Out(true, "خلي بالك من " + bare + ":\n- " + signs.joinToString("\n- ") +
                "\n\nده فحص شكلي بس. متفتحش الرابط ولا تدخل بيانات من حد مش متأكد منه.")
        }
    }

    private fun cut(s: String): String {
        val t = s.trim()
        return if (t.length > 100) t.substring(0, 100) + "…" else t
    }
}
