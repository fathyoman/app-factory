package android.webkit;
public class WebView {
    public void post(Runnable r) { r.run(); }
    public void evaluateJavascript(String js, ValueCallback<String> cb) { }
}
