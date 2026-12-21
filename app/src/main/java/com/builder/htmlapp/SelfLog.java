package com.builder.htmlapp;

import android.util.Log;
import android.webkit.JavascriptInterface;

/**
 * Debug-only bridge: the page writes a line to logcat so an emulator run can read the local model's
 * answers without a screenshot of a scroll. Registered only when the package is debuggable.
 */
public class SelfLog {
    @JavascriptInterface
    public void line(String tag, String msg) {
        Log.i("NOVA_SELF", String.valueOf(tag) + ": " + String.valueOf(msg));
    }
}
