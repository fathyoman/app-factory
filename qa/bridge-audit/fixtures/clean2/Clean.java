package demo;

import android.webkit.JavascriptInterface;

public class Clean2 {
    @JavascriptInterface public String ping() {
        if (!isTrustedCaller()) { return ""; }
        return "pong";
    }

    boolean isTrustedCaller() { return true; }
}
