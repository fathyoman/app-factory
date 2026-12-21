package com.builder.htmlapp.band

import android.webkit.JavascriptInterface

/**
 * The page's side of the live band: start it, move it, end it, and ask where it can be shown.
 *
 * Every call is refused for an untrusted frame, the same way the other bridges are. The page is told
 * which shape it gets before it starts, so a phone that will not show notifications draws the band
 * itself instead of showing nothing.
 */
class NovaBandBridge(private val band: LiveBand, private val trusted: () -> Boolean) {

    @JavascriptInterface
    fun state(): String = if (!trusted()) BandShape.IN_APP else band.state()

    @JavascriptInterface
    fun start(text: String): Boolean = if (!trusted()) false else band.show(text, 0, 0)

    @JavascriptInterface
    fun step(text: String, done: Int, total: Int): Boolean =
        if (!trusted()) false else band.show(text, done, total)

    @JavascriptInterface
    fun end() {
        if (trusted()) band.hide()
    }
}
