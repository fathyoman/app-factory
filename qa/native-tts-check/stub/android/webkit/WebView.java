package android.webkit;
public class WebView {
    /* كل نداء JS بيتسجّل، عشان الفحص يشوف هل الصفحة اتبلّغت ولا لأ. */
    public static final java.util.List<String> CALLS = new java.util.ArrayList<String>();
    public void post(Runnable r) { r.run(); }
    public void evaluateJavascript(String js, ValueCallback<String> cb) { CALLS.add(js); }
}
