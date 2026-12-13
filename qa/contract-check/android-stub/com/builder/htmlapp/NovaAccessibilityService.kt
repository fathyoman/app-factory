package com.builder.htmlapp

class NovaAccessibilityService {
    companion object {
        @JvmField @Volatile var lastPackage: String = ""
        @JvmField @Volatile var lastPackageAt: Long = 0L
    }
}
