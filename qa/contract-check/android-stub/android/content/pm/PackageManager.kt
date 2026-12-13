package android.content.pm

abstract class PackageManager {
    abstract fun getPackageInfo(packageName: String, flags: Int): PackageInfo
    companion object { const val GET_META_DATA = 128 }
}
