package demo

import android.webkit.JavascriptInterface

class Trap {
    @JavascriptInterface
    /**
     * Whether the model can answer. The engine loads on the first question
     * (LocalBrainManager.generate calls load()), so this must not require a loaded engine.
     */
    fun ready(): Boolean = true

    @JavascriptInterface fun ask(q: String): String {
        if (!isTrustedCaller()) { return "" }
        return q
    }

    private fun isTrustedCaller(): Boolean = true
}
