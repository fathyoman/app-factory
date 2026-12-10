package com.builder.htmlapp.share.core

import com.builder.htmlapp.engine.CapturePolicy
import com.builder.htmlapp.engine.PrivacyGuard

/**
 * Says whether the screen in front may be captured at all.
 *
 * The rule is Nova's own: [PrivacyGuard.isSensitivePackage] (bank / wallet / password
 * manager / authenticator). This object only decides, it never reads the screen.
 */
object CaptureGuard {

    sealed class Decision {
        object Allow : Decision()
        data class Block(val reason: String) : Decision()
    }

    /**
     * [foregroundPackage] null or blank means the tree gave no package: we cannot tell what is
     * on screen, so nothing is captured.
     */
    fun decide(foregroundPackage: String?, ownPackage: String): Decision {
        if (CapturePolicy.allows(foregroundPackage, ownPackage)) return Decision.Allow
        val p = foregroundPackage?.trim().orEmpty()
        if (p.isEmpty()) return Decision.Block("foreground unknown")
        if (p == ownPackage) return Decision.Block("own app")
        return Decision.Block("sensitive app: " + p)
    }

    /** Exposed so a test can prove the guard is Nova's rule and not a second copy of it. */
    fun isSensitive(pkg: String): Boolean = PrivacyGuard.isSensitivePackage(pkg)
}
