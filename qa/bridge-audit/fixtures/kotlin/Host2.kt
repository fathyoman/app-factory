package demo

import android.webkit.WebView

fun wire(web: WebView) {
    val brain = Trap()
    web.addJavascriptInterface(brain, "DemoBrain")
}
