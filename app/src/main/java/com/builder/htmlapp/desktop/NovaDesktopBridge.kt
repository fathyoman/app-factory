package com.builder.htmlapp.desktop

import android.content.Context
import android.webkit.JavascriptInterface
import org.json.JSONObject

/**
 * جسر «الكمبيوتر»: الشاشة بتلزق كود الإقران، والجهاز بيتحفظ هنا، وكل نداء بعد كده بيتوقّع.
 *
 * الشبكة المحلية بس: العنوان بيتفحص بـ[DesktopClient.isLanHost] قبل أي اتصال، ومفيش أي مسار
 * بيوصل للإنترنت من هنا. أي عملية ليها أثر مابتنفذش في الجسر: بترجع pending + approval_id،
 * والقرار (موافقة/رفض) قرار المستخدم على الموبايل — الجسر مابيوافقش بدل حد أبدًا.
 */
class NovaDesktopBridge(private val ctx: Context, private val trusted: () -> Boolean) {

    private val prefs = ctx.getSharedPreferences("nova_desktop", Context.MODE_PRIVATE)

    private fun client(): DesktopClient? {
        val host = prefs.getString("host", "") ?: ""
        val port = prefs.getInt("port", 0)
        if (host.isEmpty() || port <= 0) return null
        return DesktopClient("http://$host:$port")
    }

    private fun identity(): DesktopClient.Identity? {
        val id = prefs.getString("clientId", "") ?: ""
        val secret = prefs.getString("clientSecret", "") ?: ""
        if (id.isEmpty() || secret.isEmpty()) return null
        return DesktopClient.Identity(id, secret, prefs.getString("deviceId", "") ?: "", prefs.getString("deviceName", "") ?: "")
    }

    /** حالة الشاشة: متوصل ولا لأ، وبمين، وعلى أي عنوان. */
    @JavascriptInterface
    fun status(): String {
        if (!trusted()) return "{}"
        return JSONObject()
            .put("ok", true)
            .put("paired", identity() != null)
            .put("host", prefs.getString("host", "") ?: "")
            .put("port", prefs.getInt("port", 0))
            .put("deviceName", prefs.getString("deviceName", "") ?: "")
            .put("clientId", prefs.getString("clientId", "") ?: "")
            .toString()
    }

    /**
     * الإقران مرة واحدة: بيجيب deviceId من الجهاز، بيشتق المفتاح من الكود، بيفك الرد المختوم،
     * وبيحفظ الهوية على الموبايل. المفتاح المشترك مابيرجعش للصفحة ولا بيتعرض في أي مكان.
     */
    @JavascriptInterface
    fun pair(host: String, port: Int, code: String): String {
        if (!trusted()) return "{}"
        val h = host.trim()
        if (!DesktopClient.isLanHost(h)) return JSONObject().put("ok", false).put("why", "العنوان ده مش على الشبكة المحلية").toString()
        if (port !in 1..65535) return JSONObject().put("ok", false).put("why", "المنفذ مش صحيح").toString()
        return try {
            val c = DesktopClient("http://$h:$port")
            val info = c.unsignedGet("/v1/pairing/info")
            if (!info.ok) return JSONObject().put("ok", false).put("why", "الجهاز مش بيرد (" + info.code + ")").toString()
            val deviceId = JSONObjectLite(info.body).str("deviceId")
                ?: return JSONObject().put("ok", false).put("why", "رد الجهاز مش مفهوم").toString()
            val id = c.pair(code, "فون فتحي", deviceId)
            prefs.edit()
                .putString("host", h).putInt("port", port)
                .putString("clientId", id.clientId).putString("clientSecret", id.clientSecret)
                .putString("deviceId", id.deviceId).putString("deviceName", id.deviceName)
                .apply()
            JSONObject().put("ok", true).put("deviceName", id.deviceName).put("clientId", id.clientId).toString()
        } catch (t: Throwable) {
            JSONObject().put("ok", false).put("why", (t.message ?: t.javaClass.simpleName)).toString()
        }
    }

    /** نسيان الجهاز: بيمسح الهوية من الموبايل. الإقران على الكمبيوتر بيتشال من عنده. */
    @JavascriptInterface
    fun forget(): String {
        if (!trusted()) return "{}"
        prefs.edit().clear().apply()
        return JSONObject().put("ok", true).toString()
    }

    /**
     * نداء واحد موقّع. [method] GET أو POST، و[path] من البروتوكول، و[body] JSON نصي أو فاضي.
     * بيرجّع `{ok, code, body}` — والـbody زي ما الجهاز بعته، والصفحة هي اللي بتعرضه.
     */
    @JavascriptInterface
    fun call(method: String, path: String, body: String): String {
        if (!trusted()) return "{}"
        val c = client() ?: return JSONObject().put("ok", false).put("why", "مفيش جهاز متوصل").toString()
        val id = identity() ?: return JSONObject().put("ok", false).put("why", "مفيش إقران محفوظ").toString()
        val m = method.trim().uppercase()
        if (m != "GET" && m != "POST") return JSONObject().put("ok", false).put("why", "طريقة غير مسموحة").toString()
        if (!path.startsWith("/v1/")) return JSONObject().put("ok", false).put("why", "مسار غير مسموح").toString()
        return try {
            val r = c.signed(id, m, path, body)
            JSONObject().put("ok", r.ok).put("code", r.code).put("body", r.body).toString()
        } catch (t: Throwable) {
            JSONObject().put("ok", false).put("why", (t.message ?: t.javaClass.simpleName)).toString()
        }
    }
}
