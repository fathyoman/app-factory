package com.builder.htmlapp.engine

import org.json.JSONArray
import org.json.JSONObject

/** عميل نموذج بيقدر يشوف صورة كمان، مش نص بس. */
interface ImageModelClient : ModelClient {
    /** Whether the caller may capture a screen image for this provider on this turn. */
    fun canUseImage(): Boolean = true
    /** Whether the last image request reached the remote vision model successfully. */
    fun lastImageRequestSucceeded(): Boolean = false
    fun decideWithImage(system: String, user: String, imageBase64: String): String
    fun providerLabel(): String = "OpenAI-compatible"
}

/**
 * بناء جسم الطلب بصيغة OpenAI — دالة نقية عشان تتختبر من غير شبكة.
 * الصورة بتتبعت كـ data URL (base64) جوه content.
 */
object ChatPayload {

    fun build(model: String, system: String, user: String, imageBase64: String? = null): String {
        val userContent: Any = if (imageBase64.isNullOrBlank()) {
            user
        } else {
            JSONArray()
                .put(JSONObject().put("type", "text").put("text", user))
                .put(
                    JSONObject().put("type", "image_url").put(
                        "image_url",
                        JSONObject().put("url", "data:image/jpeg;base64,$imageBase64")
                    )
                )
        }

        return JSONObject()
            .put("model", model)
            .put("temperature", 0.2)
            .put("max_tokens", 400)
            .put(
                "messages", JSONArray()
                    .put(JSONObject().put("role", "system").put("content", system))
                    .put(JSONObject().put("role", "user").put("content", userContent))
            )
            .toString()
    }
}

/** عناوين جاهزة للنماذج المحلية المجانية (llama.cpp / Ollama على الجهاز أو الشبكة). */
object LocalModelPresets {
    const val LLAMA_CPP_LOCALHOST = "http://127.0.0.1:8080/v1"
    const val OLLAMA_LOCALHOST = "http://127.0.0.1:11434/v1"

    fun forDevice(port: Int = 8080): String = "http://127.0.0.1:$port/v1"

    fun forLanHost(host: String, port: Int = 11434): String = "http://$host:$port/v1"
}
