package com.builder.htmlapp.engine

/**
 * Whether the screen in front may be read at all. Nova's rule, not a feature module's.
 *
 * The accessibility service asks this before it walks the tree, and the share button asks the
 * same rule before it captures, so a blocked app is blocked for every caller. The rule itself is
 * [PrivacyGuard.isSensitivePackage] (bank, wallet, password manager, authenticator); the two
 * conditions around it are that an unknown foreground is never read, and Nova's own screen is
 * never read.
 */
object CapturePolicy {

    fun allows(foregroundPackage: String?, ownPackage: String): Boolean {
        val p = foregroundPackage?.trim().orEmpty()
        if (p.isEmpty()) return false
        if (p == ownPackage) return false
        return !PrivacyGuard.isSensitivePackage(p)
    }
}
