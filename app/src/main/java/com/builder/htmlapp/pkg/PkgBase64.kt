package com.builder.htmlapp.pkg

/**
 * base64 قياسي، مكتوب هنا بدل `android.util.Base64` أو `java.util.Base64`.
 *
 * السبب: `java.util.Base64` محتاج أندرويد ٨ (API 26) والتطبيق بيشتغل من ٧ (minSdk 24)،
 * و`android.util.Base64` مش موجود في تستات الكمبيوتر (بيرمي «not mocked»). التوقيع لازم
 * يتحقق بنفس الكود في التست وعلى الموبايل، وإلا التست بيثبت حاجة والجهاز بيعمل حاجة تانية.
 *
 * اللي بيقبله: الأبجدية القياسية بس، والـ`=` في **آخر** النص فقط، وبيتجاهل الأسطر الجديدة
 * (التوقيع في البيان سطر واحد، بس التست بيقارن بنصوص متعددة الأسطر).
 *
 * ليه صارم كده: النسخة الأولى كانت بتقبل `=` في وسط النص وبتكمّل بعده، يعني
 * `aGVsbG8=AAAA` كانت بترجع ٩ بايت بدل ما تترفض — وده بالظبط شكل الحيلة اللي بتلزق بيانات
 * زيادة على توقيع أو مفتاح. القاعدة دلوقتي: طول النص (بالـ`=` بتاعه) لازم يكون مضاعف ٤،
 * والـ`=` في آخر حرفين بس (واحد أو اتنين)، ومجموع الطول من غير الـ`=` مش ممكن يكون ١ زيادة
 * عن مضاعف ٤، وأي حرف برّه الأبجدية = رفض. النص الفاضي مرفوض كمان: مش base64 لأي حاجة.
 */
object PkgBase64 {

    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    /** بيرجع البايتات، أو null لو النص مش base64 سليم. مفيش استثناء بيطلع من هنا. */
    fun decode(text: String?): ByteArray? {
        if (text == null) return null
        val s = text.replace("\n", "").replace("\r", "").trim()
        if (s.isEmpty()) return null
        if (s.length % 4 != 0) return null
        /* الـpadding: واحد أو اتنين في آخر النص بس. أي '=' قبل كده بيبقى حرف برّه الأبجدية
           وهيتشال في الفحص تحت، فمفيش حاجة بتعدّي من النص. */
        val pad = when {
            s.endsWith("==") -> 2
            s.endsWith("=") -> 1
            else -> 0
        }
        val body = s.length - pad
        if (body == 0) return null
        if (body % 4 == 1) return null
        val out = java.io.ByteArrayOutputStream(s.length)
        var i = 0
        while (i < s.length) {
            val last = i + 4 == s.length
            val twoBytes = last && pad == 2
            val threeBytes = last && pad == 1
            val c0 = ALPHABET.indexOf(s[i])
            val c1 = ALPHABET.indexOf(s[i + 1])
            if (c0 < 0 || c1 < 0) return null
            val c2 = if (twoBytes) 0 else ALPHABET.indexOf(s[i + 2])
            val c3 = if (twoBytes || threeBytes) 0 else ALPHABET.indexOf(s[i + 3])
            if (!twoBytes && c2 < 0) return null
            if (!twoBytes && !threeBytes && c3 < 0) return null
            out.write((c0 shl 2) or (c1 shr 4))
            if (!twoBytes) out.write(((c1 and 15) shl 4) or (c2 shr 2))
            if (!twoBytes && !threeBytes) out.write(((c2 and 3) shl 6) or c3)
            i += 4
        }
        return out.toByteArray()
    }
}
