package demo;

import android.webkit.WebView;

public class Host {
    private WebView w;

    void setup(WebView web) {
        this.w = web;
        web.addJavascriptInterface(new ClassBridge(this), "DemoClass");
        web.addJavascriptInterface(new Object() {
            @JavascriptInterface public String avStatus() {
                if (!isTrustedCaller()) { return "{}"; }
                return "ok";
            }
            @JavascriptInterface public void avDownload() {
                if (!isTrustedCaller()) { return; }
                start();
            }
        }, "DemoAnon");
        web.addJavascriptInterface(someFieldBuiltElsewhere, "DemoUnknown");
    }

    boolean isTrustedCaller() { return true; }
    void grantEverything() {}
    void start() {}
}
