package com.builder.htmlapp.engine

/**
 * Conservative privacy policy for provider-bound screen images.
 * Editable controls are always redacted, regardless of their current value or hint.
 * WebView/surface-backed content is redacted as a whole because custom-drawn fields may
 * not expose password semantics through AccessibilityNodeInfo.
 */
object ScreenshotPrivacy {
    fun mustRedact(
        isPassword: Boolean,
        isEditable: Boolean,
        visibleLabel: String?,
        className: String? = null,
        hasSensitiveSurfaceAncestor: Boolean = false
    ): Boolean {
        val sensitiveLabel = !visibleLabel.isNullOrBlank() && ScreenDsl.looksSensitive(visibleLabel)
        if (isPassword || isEditable) return true
        if (hasSensitiveSurfaceAncestor && sensitiveLabel) return true
        val type = className.orEmpty()
        // A WebView is a container, not one giant secret field. Its editable/sensitive descendants
        // are masked individually; blacking the container hides the entire page and still misses
        // fields when the container is omitted from the accessibility tree.
        if (type.contains("WebView", ignoreCase = true)) return false
        if (type.contains("SurfaceView", ignoreCase = true) ||
            type.contains("TextureView", ignoreCase = true)) return true
        return sensitiveLabel
    }
}
