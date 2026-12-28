package com.builder.htmlapp.engine

/**
 * Conservative privacy policy for provider-bound screen images.
 * Editable controls are always redacted, regardless of their current value or hint.
 */
object ScreenshotPrivacy {
    fun mustRedact(isPassword: Boolean, isEditable: Boolean, visibleLabel: String?): Boolean {
        if (isPassword || isEditable) return true
        return !visibleLabel.isNullOrBlank() && ScreenDsl.looksSensitive(visibleLabel)
    }
}
