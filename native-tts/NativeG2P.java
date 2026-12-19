package com.builder.htmlapp;

/**
 * JNI bridge to the espeak-ng phonemiser that already ships inside sherpa-onnx.
 *
 * <p>Nova does not build or bundle espeak again: {@code libsherpa-onnx-c-api.so} links it
 * statically and exports its symbols, so the shim opens that library and calls
 * {@code espeak_TextToPhonemes}. The espeak-ng-data directory is the one NativeTts already
 * extracts ({@code filesDir/tts/espeak-ng-data}).
 *
 * <p>Every failure is a {@code null} return, never an exception: the caller falls back to the
 * Jordanian voice and records why.
 */
public final class NativeG2P {

    private static final String LIB = "libnova_g2p.so";
    private static volatile boolean loaded = false;
    private static volatile String loadError = "";

    static {
        try {
            System.loadLibrary("nova_g2p");
            loaded = true;
        } catch (Throwable t) {
            loadError = String.valueOf(t);
        }
    }

    private NativeG2P() { }

    /** True when the shim itself is in the APK and loaded. */
    public static boolean available() {
        return loaded;
    }

    public static String why() {
        return loaded ? "" : loadError;
    }

    /**
     * @param text    Arabic text (already normalised by the caller)
     * @param dataDir absolute path to the extracted espeak-ng-data
     * @param lib     absolute path (or bare name) of the library that exports espeak
     * @return IPA, or null when espeak could not be initialised
     */
    public static String phonemize(String text, String dataDir, String lib) {
        if (!loaded || text == null || text.isEmpty() || dataDir == null || lib == null) {
            return null;
        }
        try {
            return phonemizeNative(text, dataDir, lib);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Path of the sherpa library that carries espeak, for the diagnostics log. */
    public static String lastError() {
        if (!loaded) { return loadError; }
        try {
            return lastErrorNative();
        } catch (Throwable t) {
            return String.valueOf(t);
        }
    }

    private static native String phonemizeNative(String text, String dataDir, String lib);

    private static native String lastErrorNative();

    /** Library name the app passes on Android. Kept here so Java and the build agree. */
    public static String sherpaLibName() {
        return "libsherpa-onnx-c-api.so";
    }
}
