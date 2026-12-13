package android.content

class ContentValues {
    private val map = LinkedHashMap<String, Any?>()
    fun put(key: String, value: String?) { map[key] = value }
    fun put(key: String, value: Long?) { map[key] = value }
    fun put(key: String, value: Int?) { map[key] = value }
    fun size(): Int = map.size
    fun keySet(): Set<String> = map.keys
}
