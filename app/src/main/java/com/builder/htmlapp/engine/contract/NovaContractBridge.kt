package com.builder.htmlapp.engine.contract

import android.content.Context
import android.webkit.JavascriptInterface
import com.builder.htmlapp.access.TrustedCaller

/**
 * The page's door to the contract. Every call returns "" when the contract is off or the caller is
 * not our page: one shape for "nothing", so a caller has one thing to check.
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

    /** The record, as a document a person can keep. */
    @JavascriptInterface
    fun export(): String = if (!trusted.ok()) "" else NovaContractGlue.export(ctx)

    /** The settings row writes the one flag. Nothing else turns the contract on. */
    @JavascriptInterface
    fun setEnabled(on: Boolean): Boolean = trusted.ok() && NovaContractGlue.setEnabled(ctx, on)
}
