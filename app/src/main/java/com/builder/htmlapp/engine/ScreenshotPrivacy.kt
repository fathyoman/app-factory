package com.builder.htmlapp.engine

/**
 * Conservative privacy policy for provider-bound screen images.
 * Editable controls are always redacted, regardless of their current value or hint.
 * WebView/surface-backed content is redacted as a whole because custom-drawn fields may
 * not expose password semantics through AccessibilityNodeInfo.
 */
object ScreenshotPrivacy {
    fun mustRedact(isPassword: Boolean, isEditable: Boolean, visibleLabel: String?, className: String? = null): Boolean {
        if (isPassword || isEditable) return true
        val type = className.orEmpty()
        if (type.contains("WebView", ignoreCase = true) ||
            type.contains("SurfaceView", ignoreCase = true) ||
            type.contains("TextureView", ignoreCase = true)) return true
        return !visibleLabel.isNullOrBlank() && ScreenDsl.looksSensitive(visibleLabel)
    }
}
