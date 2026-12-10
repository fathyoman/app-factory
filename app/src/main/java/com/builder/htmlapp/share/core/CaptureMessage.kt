package com.builder.htmlapp.share.core

/**
 * Builds the message that lands in the Telegram chat. Plain text only: no parse_mode,
 * so a post full of *, _ and ` cannot break the send.
 */
object CaptureMessage {
    const val MAX_TEXT = 4096
    const val MAX_CAPTION = 1024

    fun appLabel(pkg: String): String = when {
        pkg.startsWith("com.facebook.katana") || pkg.startsWith("com.facebook.lite") -> "\u0641\u064a\u0633\u0628\u0648\u0643"
        pkg.startsWith("com.instagram.android") -> "\u0625\u0646\u0633\u062a\u062c\u0631\u0627\u0645"
        pkg.startsWith("com.twitter.android") || pkg.startsWith("com.x.") -> "X"
        pkg.startsWith("com.google.android.youtube") -> "\u064a\u0648\u062a\u064a\u0648\u0628"
        pkg.isBlank() -> "\u0627\u0644\u0634\u0627\u0634\u0629"
        else -> pkg
    }

    fun forLink(url: String, excerpt: String, sourcePackage: String): String {
        val head = "\uD83D\uDCCC \u0645\u0646 " + appLabel(sourcePackage)
        val body = if (excerpt.isBlank()) head else head + "\n" + excerpt
        return clip(body + "\n\n" + url, MAX_TEXT)
    }

    fun forImage(excerpt: String, sourcePackage: String): String {
        val head = "\uD83D\uDCF7 \u0645\u0646 " + appLabel(sourcePackage)
        val body = if (excerpt.isBlank()) head else head + "\n" + excerpt
        return clip(body, MAX_CAPTION)
    }

    /** Cuts to [max] without splitting a surrogate pair. */
    fun clip(text: String, max: Int): String {
        if (text.length <= max) return text
        var end = max
        if (end > 0 && Character.isHighSurrogate(text[end - 1])) end -= 1
        return text.substring(0, end)
    }
}
