class Multiline {
    @JavascriptInterface
    fun grantAll(id: String): String =
        if (!checkCaller()) ""
        else execute(id)

    @JavascriptInterface
    fun labsRun(id: String): String =
        if (isTrustedSession()) execute(id)
        else ""

    @JavascriptInterface
    fun unguarded(): String =
        "checkCaller()" // checkCaller()

    // A guarded helper after an unguarded expression must not count for that expression.
    private fun helper(): String = if (checkCaller()) "ok" else ""
}

class MultilineHost {
    fun register(view: WebView) {
        val m = Multiline()
        view.addJavascriptInterface(m, "Multiline")
    }
}
