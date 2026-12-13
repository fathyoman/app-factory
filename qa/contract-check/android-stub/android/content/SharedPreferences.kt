package android.content

interface SharedPreferences {
    fun getBoolean(key: String, defValue: Boolean): Boolean
    fun getString(key: String, defValue: String?): String?
    fun getInt(key: String, defValue: Int): Int
}
