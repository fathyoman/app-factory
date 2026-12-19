package org.json;

/**
 * Android's {@code org.json.JSONException} is a <b>checked</b> exception; the Maven org.json jar the
 * desktop checks use makes it unchecked. That difference is not cosmetic: KemetoneVoice compiled
 * cleanly on a JVM and then failed the release build at
 * {@code KemetoneVoice.java:34: unreported exception JSONException}.
 *
 * <p>This stub tree exists so the desktop check compiles against Android's shape, not the jar's.
 */
public class JSONException extends Exception {
    public JSONException(String message) { super(message); }
}
