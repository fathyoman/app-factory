package com.builder.htmlapp.harness

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import java.io.File

/**
 * A real, writable Context for the JVM harness: only the members the install paths actually touch.
 *
 * Everything else on ContextWrapper would delegate to a null base and throw, which is the point: if
 * a path starts needing another Android API, the harness says so loudly instead of passing quietly.
 * Files land under [root] so the download, the rename and the verification all run on a real disk.
 */
class TestContext(private val root: File) : ContextWrapper(null) {

    private val prefs = HashMap<String, SharedPreferences>()

    override fun getApplicationContext(): Context = this

    override fun getFilesDir(): File = File(root, "files").apply { mkdirs() }

    override fun getCacheDir(): File = File(root, "cache").apply { mkdirs() }

    override fun getExternalFilesDir(type: String?): File =
        (if (type == null) File(root, "external") else File(File(root, "external"), type)).apply { mkdirs() }

    override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences =
        synchronized(prefs) { prefs.getOrPut(name ?: "default") { TestPrefs() } }
}

/** In-memory SharedPreferences, so the install state machine runs its real branches. */
class TestPrefs : SharedPreferences {

    private val map = LinkedHashMap<String, Any?>()

    override fun getAll(): MutableMap<String, *> = synchronized(map) { LinkedHashMap(map) }

    override fun getString(key: String?, defValue: String?): String? =
        synchronized(map) { map[key] as? String } ?: defValue

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
        synchronized(map) { map[key] as? MutableSet<String> } ?: defValues

    override fun getInt(key: String?, defValue: Int): Int = synchronized(map) { map[key] as? Int } ?: defValue

    override fun getLong(key: String?, defValue: Long): Long = synchronized(map) { map[key] as? Long } ?: defValue

    override fun getFloat(key: String?, defValue: Float): Float = synchronized(map) { map[key] as? Float } ?: defValue

    override fun getBoolean(key: String?, defValue: Boolean): Boolean =
        synchronized(map) { map[key] as? Boolean } ?: defValue

    override fun contains(key: String?): Boolean = synchronized(map) { map.containsKey(key) }

    override fun edit(): SharedPreferences.Editor = Editor()

    override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}

    override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}

    private inner class Editor : SharedPreferences.Editor {
        private val staged = HashMap<String, Any?>()
        private val removed = HashSet<String>()
        private var cleared = false

        override fun putString(key: String?, value: String?): SharedPreferences.Editor = stage(key, value)
        override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor = stage(key, values)
        override fun putInt(key: String?, value: Int): SharedPreferences.Editor = stage(key, value)
        override fun putLong(key: String?, value: Long): SharedPreferences.Editor = stage(key, value)
        override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = stage(key, value)
        override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = stage(key, value)

        override fun remove(key: String?): SharedPreferences.Editor {
            removed.add(key ?: "")
            return this
        }

        override fun clear(): SharedPreferences.Editor {
            cleared = true
            return this
        }

        override fun commit(): Boolean {
            synchronized(map) {
                if (cleared) map.clear()
                for (k in removed) map.remove(k)
                for ((k, v) in staged) if (v == null) map.remove(k) else map[k] = v
            }
            cleared = false
            removed.clear()
            staged.clear()
            return true
        }

        override fun apply() {
            commit()
        }

        private fun stage(key: String?, value: Any?): SharedPreferences.Editor {
            staged[key ?: ""] = value
            return this
        }
    }
}
