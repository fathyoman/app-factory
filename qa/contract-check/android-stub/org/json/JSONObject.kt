package org.json

class JSONObject(json: String) {
    fun optJSONObject(name: String): JSONObject? = null
    fun optString(name: String, fallback: String): String = fallback
    fun optLong(name: String, fallback: Long): Long = fallback
    fun optBoolean(name: String, fallback: Boolean): Boolean = fallback
    fun has(name: String): Boolean = false
    fun keys(): MutableIterator<String> = ArrayList<String>().iterator()
}
