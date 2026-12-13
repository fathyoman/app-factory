package com.builder.htmlapp.engine.contract

import android.content.Context
import android.webkit.JavascriptInterface
import com.builder.htmlapp.access.TrustedCaller

/**
 * The page's door to the contract. Four calls, nothing else:
 *   enabled()  is the contract on for this build
 *   accept(j)  record what a tool returned, and let the verifier say what it means
 *   evaluate() run one verification pass over the open handles
 *   pending()  what is still waiting to be checked
 *
 * Every method starts at the same gate every other bridge uses. A bridge that is not attached stays
 * closed, not open.
 */
class NovaContractBridge(private val ctx: Context, private val trusted: TrustedCaller) {

    @JavascriptInterface
    fun enabled(): Boolean = trusted.ok() && NovaContractGlue.enabled(ctx)

    @JavascriptInterface
    fun accept(json: String?): String =
        if (!trusted.ok()) "" else NovaContractGlue.accept(ctx, json ?: "")

    @JavascriptInterface
    fun evaluate(): String = if (!trusted.ok()) "" else NovaContractGlue.evaluate(ctx)

    @JavascriptInterface
    fun pending(): String = if (!trusted.ok()) "" else NovaContractGlue.pending(ctx)
}
