package com.builder.htmlapp.engine.keys

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

/**
 * النداء الفعلي لمزوّد: بيبعت جسم OpenAI ويرجّع الكود والهيدر والنص **زي ما هم**.
 *
 * التصنيف مش هنا: [ProviderError] هو اللي بيقول 401 ولا 429 ولا 5xx، عشان القرار يتختبر من غير
 * شبكة. اللي هنا شبكة بس.
 */
open class ProviderHttp(private val connectMs: Int = 20_000, private val readMs: Int = 60_000) {

    open fun post(key: ProviderKey, payload: String): CallResult {
        val url = URL(key.baseUrl.trimEnd('/') + "/chat/completions")
        val conn = url.openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = "POST"
            conn.connectTimeout = connectMs
            conn.readTimeout = readMs
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            if (key.hasSecret) conn.setRequestProperty("Authorization", "Bearer " + key.secret)
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.let { s -> BufferedReader(InputStreamReader(s, Charsets.UTF_8)).use { it.readText() } } ?: ""
            if (code in 200..299) {
                CallResult(true, content(body), code)
            } else {
                CallResult(false, "", code, conn.getHeaderField("Retry-After"))
            }
        } catch (t: Throwable) {
            /* شبكة مقطوعة أو عنوان غلط: كود 0 = فشل مؤقت، والانتظار المتزايد بيتولّاه اللي فوق. */
            CallResult(false, "", 0)
        } finally {
            try {
                conn.disconnect()
            } catch (_: Throwable) {
            }
        }
    }

    /** النص من جسم OpenAI. جسم مش مفهوم بيرجع فاضي — والفاضي مش رد. */
    fun content(body: String): String = try {
        JSONObject(body).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
    } catch (t: Throwable) {
        ""
    }
}
