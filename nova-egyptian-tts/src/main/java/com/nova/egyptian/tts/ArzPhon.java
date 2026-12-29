package com.nova.egyptian.tts;

/**
 * The Egyptian voice's phonemiser: the espeak-ng fork with the arz voice, linked into the APK.
 *
 * <p>Not the sherpa path. {@link NativeG2P} resolves espeak out of sherpa-onnx, which carries upstream
 * espeak-ng; upstream has no arz voice, so it can only answer with {@code ar} and that is Modern
 * Standard Arabic (dʒ for ج, q for ق, ð for ذ). It sounds like it worked, and it is the wrong
 * dialect. This class is the same four espeak calls against a fork linked in at build time, and it
 * refuses rather than answering with another voice.
 *
 * <p>Every failure is a {@code null} return plus a reason in {@link #why()}, never an exception:
 * the caller records why it could not speak instead of falling back silently.
 */
public final class ArzPhon {

    private static final String LIB = "libarzphon.so";
    private static volatile boolean loaded = false;
    private static volatile String loadError = "";

    static {
        try {
            System.loadLibrary("arzphon");
            loaded = true;
        } catch (Throwable t) {
            loadError = String.valueOf(t);
        }
    }

    private ArzPhon() { }

    /** True when the shim is in the APK and loaded. Says nothing about the data files. */
    public static boolean available() {
        return loaded;
    }

    /**
     * @param text    Arabic text, UTF-8, already normalised by the caller
     * @param dataDir absolute path to an extracted espeak-ng-data that contains the arz voice
     * @return IPA for the whole text, or null when it could not phonemise
     */
    public static String phonemize(String text, String dataDir) {
        if (!loaded || text == null || text.isEmpty() || dataDir == null || dataDir.isEmpty()) {
            return null;
        }
        try {
            return phonemizeNative(text, dataDir);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Why the last call failed, or "" when it did not. For the voice report, not for the audio path. */
    public static String why() {
        if (!loaded) { return LIB + " not loaded: " + loadError; }
        try {
            return errorNative();
        } catch (Throwable t) {
            return String.valueOf(t);
        }
    }

    private static native String phonemizeNative(String text, String dataDir);

    private static native String errorNative();
}
