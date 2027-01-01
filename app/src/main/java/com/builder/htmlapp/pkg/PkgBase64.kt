package com.builder.htmlapp.pkg

/**
 * base64 قياسي، مكتوب هنا بدل `android.util.Base64` أو `java.util.Base64`.
 *
 * السبب: `java.util.Base64` محتاج أندرويد ٨ (API 26) والتطبيق بيشتغل من ٧ (minSdk 24)،
 * و`android.util.Base64` مش موجود في تستات الكمبيوتر (بيرمي «not mocked»). التوقيع لازم
 * يتحقق بنفس الكود في التست وعلى الموبايل، وإلا التست بيثبت حاجة والجهاز بيعمل حاجة تانية.
 *
 * اللي بيقبله: الأبجدية القياسية مع `=` في الآخر، وبيتجاهل الأسطر الجديدة (التوقيع في البيان
 * سطر واحد، بس التست بيقارن بنصوص متعددة الأسطر).
 */
object PkgBase64 {

    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    /** بيرجع البايتات، أو null لو النص مش base64 سليم. */
    fun decode(text: String?): ByteArray? {
        if (text == null) return null
        val s = text.replace("\n", "").replace("\r", "").trim()
        if (s.isEmpty()) return ByteArray(0)
        if (s.length % 4 != 0) return null
        val out = java.io.ByteArrayOutputStream(s.length)
        var i = 0
        while (i < s.length) {
            val c0 = ALPHABET.indexOf(s[i])
            val c1 = ALPHABET.indexOf(s[i + 1])
            val pad2 = s[i + 2] == '='
            val pad3 = s[i + 3] == '='
            val c2 = if (pad2) 0 else ALPHABET.indexOf(s[i + 2])
            val c3 = if (pad3) 0 else ALPHABET.indexOf(s[i + 3])
            if (c0 < 0 || c1 < 0 || (!pad2 && c2 < 0) || (!pad3 && c3 < 0)) return null
            if (pad2 && !pad3) return null
            if (pad2 && i + 4 != s.length) return null
            out.write((c0 shl 2) or (c1 shr 4))
            if (!pad2) {
                out.write(((c1 and 15) shl 4) or (c2 shr 2))
                if (!pad3) out.write(((c2 and 3) shl 6) or c3)
            }
            i += 4
        }
        return out.toByteArray()
    }
}
