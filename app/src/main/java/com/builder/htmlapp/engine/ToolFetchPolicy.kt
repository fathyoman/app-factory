package com.builder.htmlapp.engine

/**
 * جلب الويب من حلقة الأدوات (`/tool`) بيمر على البوابة زي أي فعل تاني.
 *
 * السبب: [com.builder.htmlapp.NovaCommands.runToolLoop] كان بيجيب أي رابط بموديل يختاره هو،
 * بـ`HttpURLConnection` على طول — من غير بوابة ومن غير سجل، يعني طلب خارج الجهاز ما حدش وافق
 * عليه وما حدش شافه. البوابة عندها تصنيف «ويب» ومُعرِّف `NovaCatalog.WEB_FETCH` من الأول،
 * فالفعل ده بيتنفّذ من [NovaGate.gatedText] بنفس المُعرِّف، وبيتسجل.
 *
 * القرار هنا (مش في جافا) عشان يتستى في JVM: إيه اللي يتجلب (http/https بس)، ومين المورد
 * اللي البوابة بتحكم عليه (الـhost)، وإيه الرفض لما مفيش بوابة.
 */
object ToolFetchPolicy {

    /** الرفض لما البوابة مش متركّبة: مفيش تنفيذ قبل البوابة. */
    const val NO_GATE = "مرفوض: البوابة مش متركّبة — مفيش جلب قبل الموافقة"

    /** الرفض لما الرابط مش ويب. */
    const val NOT_WEB = "مرفوض: الجلب للويب بس (http أو https)"

    /** وضع الأوفلاين يمنع الجلب حتى لو البوابة سمحت بالمضيف. */
    const val OFFLINE = "مرفوض: وضع بدون إنترنت شغال — لم يتم جلب الصفحة."

    /** الرفض لما الرابط مش مفهوم. */
    const val NO_HOST = "مرفوض: الرابط مش فيه host"

    /** host المورد اللي البوابة بتحكم عليه، أو "" لو الرابط مش صالح. */
    fun host(url: String?): String {
        val u = url?.trim().orEmpty()
        if (u.isEmpty()) return ""
        val afterScheme = when {
            u.startsWith("http://", true) -> u.substring(7)
            u.startsWith("https://", true) -> u.substring(8)
            else -> return ""
        }
        val authority = afterScheme.takeWhile { it != '/' && it != '?' && it != '#' }
        val hostPort = authority.substringAfterLast('@')
        val host = hostPort.substringBefore(':')
        return host.trim().lowercase()
    }

    /** هل الرابط http/https؟ (مفيش file:// ولا content:// من هنا) */
    fun isWeb(url: String?): Boolean {
        val u = url?.trim().orEmpty()
        return u.startsWith("http://", true) || u.startsWith("https://", true)
    }

    /** سبب الرفض، أو null لو الجلب يعدي على البوابة. */
    fun refuseReason(url: String?, gateInstalled: Boolean, offline: Boolean = false): String? = when {
        offline -> OFFLINE
        !gateInstalled -> NO_GATE
        !isWeb(url) -> NOT_WEB
        host(url).isEmpty() -> NO_HOST
        else -> null
    }
}
