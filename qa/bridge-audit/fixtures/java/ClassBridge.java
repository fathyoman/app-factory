package demo;

import android.webkit.JavascriptInterface;

public final class ClassBridge {
    private final Host host;

    public ClassBridge(Host host) { this.host = host; }

    @JavascriptInterface public String status() {
        if (!host.isTrustedCaller()) { return "{}"; }
        return "{\"ok\":true}";
    }

    @JavascriptInterface public void grantAll() {
        host.grantEverything();
    }
}
