package com.builder.htmlapp.knowledge

/**
 * خطوة تأكيد درايف.
 *
 * اللي اتقاس (٢٥ ديسمبر، من غير حساب): `uc?export=download&id=…` بيرجّع ٢٠٠ ومحتواه صفحة HTML
 * فيها فورم واحد، `action=https://drive.usercontent.google.com/download` ومدخلات
 * `id` / `export=download` / `confirm=t` / `uuid=…`. وطلب الفورم بالباراميترز دي بيرجّع
 * `application/octet-stream` وأول بايتين `1f 8b` وبصمة مطابقة للجزء.
 *
 * القواعد: الباراميترز بتتقرا من الصفحة نفسها (مفيش تخمين لـuuid)، والتأكيد مرة واحدة بس
 * (مفيش حلقات)، وأي رد تالت = رفض بالسبب.
 *
 * كل المنطق هنا نقي (من غير أندرويد ومن غير شبكة) عشان يتست على الـJVM بصفحة اصطناعية.
 */
object DriveConfirm {

    data class Form(val action: String, val params: List<Pair<String, String>>)

    sealed class Decision {
        /** الرد بايتات أرشيف: كمّل تنزيل عادي. */
        object Download : Decision()
        /** الرد صفحة تأكيد: اعمل طلب تاني على الرابط ده. */
        data class Confirm(val url: String) : Decision()
        /** ارفض بالسبب الحقيقي. */
        data class Reject(val why: String) : Decision()
    }

    /** الباراميتر الواحد: `name` و`value` (بترتيب الظهور). */
    private val inputRe = Regex(
        "<input\\b[^>]*>",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val nameRe = Regex("name\\s*=\\s*[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)
    private val valueRe = Regex("value\\s*=\\s*[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)
    private val formRe = Regex("<form\\b[^>]*action\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>", RegexOption.IGNORE_CASE)

    /**
     * أول فورم في الصفحة: action + مدخلاته. بيرجّع null لو مفيش فورم https سليم،
     * أو لو الفورم مفيهوش أي مدخل — الصفحة ساعتها مش صفحة تأكيد.
     */
    fun parseForm(html: String?): Form? {
        if (html.isNullOrBlank()) return null
        val action = formRe.find(html)?.groupValues?.get(1)?.trim() ?: return null
        if (!action.startsWith("https://")) return null
        val params = ArrayList<Pair<String, String>>()
        for (m in inputRe.findAll(html)) {
            val tag = m.value
            val n = nameRe.find(tag)?.groupValues?.get(1)?.trim() ?: continue
            if (n.isEmpty()) continue
            val v = valueRe.find(tag)?.groupValues?.get(1) ?: ""
            params.add(n to v)
        }
        if (params.isEmpty()) return null
        return Form(action, params)
    }

    /** الرابط النهائي: action + الباراميترز مرمّزة. مفيش تخمين لأي قيمة. */
    fun confirmUrl(f: Form): String {
        val q = f.params.joinToString("&") { (k, v) -> enc(k) + "=" + enc(v) }
        return if (f.action.contains('?')) f.action + "&" + q else f.action + "?" + q
    }

    private fun enc(s: String): String = try {
        java.net.URLEncoder.encode(s, "UTF-8")
    } catch (t: Throwable) {
        s
    }

    /**
     * القرار بعد أي رد: بايتات (تنزيل)، صفحة تأكيد (طلب تاني مرة واحدة)، أو رفض.
     * [confirms] عدد خطوات التأكيد اللي اتعملت قبل كده — الحد الأقصى واحدة.
     */
    fun decide(contentType: String?, head: ByteArray?, body: String?, confirms: Int, expected: Long = 0L, got: Long = 0L): Decision {
        val ct = (contentType ?: "").lowercase()
        val html = ct.contains("text/html") || (body != null && body.trimStart().startsWith("<"))
        if (html) {
            if (confirms >= 1) return Decision.Reject("صفحة تأكيد تانية من درايف — مفيش حلقة، التنزيل اتوقف")
            val f = parseForm(body) ?: return Decision.Reject("درايف رجّع صفحة HTML من غير فورم تأكيد")
            return Decision.Confirm(confirmUrl(f))
        }
        if (body != null && !KnowledgeParts.headIsGzip(head)) {
            return Decision.Reject(KnowledgeParts.rejectReason(ct, head, expected, got).ifEmpty {
                "اللي وصل مش أرشيف gzip — مش بايتات المكتبة"
            })
        }
        return Decision.Download
    }
}
