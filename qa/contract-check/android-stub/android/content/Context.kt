package android.content

import android.content.pm.PackageManager

abstract class Context {
    open val applicationContext: Context get() = this
    open fun getSharedPreferences(name: String, mode: Int): SharedPreferences = throw UnsupportedOperationException()
    open val packageManager: PackageManager get() = throw UnsupportedOperationException()
    open val packageName: String get() = ""
}
