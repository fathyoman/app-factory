package org.json;

import java.util.Iterator;

/** The slice of Android's JSONObject the KemeTone text side touches, with the checked throws. */
public class JSONObject {
    public JSONObject() { }
    public JSONObject(String source) throws JSONException { }
    public JSONObject optJSONObject(String name) { return null; }
    public int optInt(String name, int fallback) { return fallback; }
    public Iterator<String> keys() { return null; }
    public JSONObject put(String name, Object value) throws JSONException { return this; }
    @Override public String toString() { return "{}"; }
}
