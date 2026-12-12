package com.builder.htmlapp;

import android.webkit.JavascriptInterface;
import com.builder.htmlapp.access.BridgeSession;

/** Web-only adapter; native setup, polling and the outbox do not depend on a WebView. */
public final class NovaTelegramBridge {
    private static final String DENIED = "{\"ok\":false,\"error\":\"untrusted caller\"}";
    private final NovaTelegram telegram;
    private final BridgeSession trusted;

    public NovaTelegramBridge(NovaTelegram telegram, BridgeSession trusted) {
        this.telegram = telegram;
        this.trusted = trusted;
    }

    @JavascriptInterface public String status(String session) {
        return trusted.isTrustedSession(session) ? telegram.status() : DENIED;
    }
    @JavascriptInterface public String start(String session, String token, String chat) {
        return trusted.isTrustedSession(session) ? telegram.start(token, chat) : DENIED;
    }
    @JavascriptInterface public String stop(String session) {
        return trusted.isTrustedSession(session) ? telegram.stop() : DENIED;
    }
    @JavascriptInterface public String send(String session, String text) {
        return trusted.isTrustedSession(session) ? telegram.send(text) : DENIED;
    }
    @JavascriptInterface public String reply(String session, String message, String text) {
        return trusted.isTrustedSession(session) ? telegram.reply(message, text) : DENIED;
    }
}
