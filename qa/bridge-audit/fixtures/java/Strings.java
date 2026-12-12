package demo;

import android.webkit.WebView;

public class Strings {
    // Old code did: web.addJavascriptInterface(new Object() { ... }, "Android");
    // That comment is not a registration and must not be counted as one.
    void setup(WebView web) {
        web.addJavascriptInterface(new Object() {
            @JavascriptInterface public String payload() {
                if (!isTrustedCaller()) { return "{}"; }
                String json = "{\"a\":{\"b\":1}}";
                return json;
            }
        }, "DemoStrings");
    }

    boolean isTrustedCaller() { return true; }
}
