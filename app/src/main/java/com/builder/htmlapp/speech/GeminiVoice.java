package com.builder.htmlapp.speech;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.Charset;

/**
 * Gemini TTS, and nothing else: text in, 24 kHz mono PCM out.
 *
 * <p>Pure Java on purpose — no Android types — so the exact code the phone runs can be measured on a
 * desktop JVM ({@code qa/gemini-voice/run.sh}): the offline refusal, the failure of a bad key, and,
 * when a key is supplied in the environment, the real time to first audio.
 *
 * <p>The key never goes in a URL. It travels in the {@code x-goog-api-key} header, which is what the
 * Gemini API documents and what keeps it out of server logs, out of the page's history, and out of
 * anything that echoes a request line.
 *
 * <p>Every failure is answered with {@link Result#error} filled in and no audio. Nothing here throws
 * at a caller: the app's rule is that the voice must never stop because a network call did.
 */
public final class GeminiVoice {

    /** The voice the owner picked: warm, male, the one he heard and liked. */
    public static final String DEFAULT_VOICE = "Achird";

    /** The model the app asks for, and the one it asks for when that name is not served. */
    public static final String DEFAULT_MODEL = "gemini-3.8-flash-tts";
    public static final String FALLBACK_MODEL = "gemini-2.5-flash-preview-tts";

    /** The dialect instruction. Gemini TTS is steered by the prompt, so the prompt carries it. */
    public static final String EGYPTIAN_STYLE =
            "اتكلم باللهجة المصرية، بنبرة ودودة وطبيعية زي حد بيتكلم مع صاحبه، من غير فصحى: ";

    public static final int SAMPLE_RATE = 24000;

    private static final Charset UTF8 = Charset.forName("UTF-8");

    private GeminiVoice() { }

    /** What came back, and what it cost in wall time. Never null: a failure is a Result with an error. */
    public static final class Result {
        /** 16-bit little-endian mono at {@link #SAMPLE_RATE}; null when there is no audio. */
        public byte[] pcm;
        public int httpCode = -1;
        /** Milliseconds from call to the first byte of the response body, or -1 when none arrived. */
        public long firstByteMs = -1;
        /** Milliseconds from call to the last byte. */
        public long totalMs = -1;
        /** Empty when audio came back; the reason otherwise. */
        public String error = "";

        public boolean ok() { return pcm != null && pcm.length > 1 && error.isEmpty(); }

        public float[] floats() {
            if (pcm == null) { return new float[0]; }
            float[] out = new float[pcm.length / 2];
            for (int i = 0; i < out.length; i++) {
                int lo = pcm[i * 2] & 0xFF;
                int hi = pcm[i * 2 + 1];
                out[i] = (short) ((hi << 8) | lo) / 32768f;
            }
            return out;
        }

        public double seconds() { return pcm == null ? 0 : pcm.length / 2.0 / SAMPLE_RATE; }
    }

    /**
     * One utterance. {@code key} may be empty (answered at once, no socket opened), and any network
     * or protocol failure is reported in the result rather than thrown.
     */
    public static Result speak(String text, String key, String voice, String model, int connectMs, int readMs) {
        Result r = new Result();
        if (text == null || text.trim().isEmpty()) { r.error = "empty_text"; return r; }
        if (key == null || key.trim().isEmpty()) { r.error = "no_key"; return r; }
        String v = (voice == null || voice.trim().isEmpty()) ? DEFAULT_VOICE : voice.trim();
        String m = (model == null || model.trim().isEmpty()) ? DEFAULT_MODEL : model.trim();

        /* The first attempt carries a language hint; a server that does not take it answers 400 and
           the second attempt is the same request without it. Both are reported, so a silent downgrade
           cannot hide behind a working voice. */
        r = attempt(text, key, v, m, connectMs, readMs, true);
        if (r.ok()) { return r; }
        Result again = attempt(text, key, v, m, connectMs, readMs, false);
        if (again.ok()) { again.error = ""; return again; }
        if (r.httpCode == 400 && again.httpCode != 400) { return again; }
        return r;
    }

    private static Result attempt(String text, String key, String voice, String model,
                                  int connectMs, int readMs, boolean withLanguage) {
        Result r = new Result();
        String body = "{\"contents\":[{\"parts\":[{\"text\":\"" + json(EGYPTIAN_STYLE + text) + "\"}]}],"
                + "\"generationConfig\":{\"responseModalities\":[\"AUDIO\"],\"speechConfig\":{"
                + (withLanguage ? "\"languageCode\":\"ar-EG\"," : "")
                + "\"voiceConfig\":{\"prebuiltVoiceConfig\":{\"voiceName\":\"" + json(voice) + "\"}}}}}";
        String url = "https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent";
        HttpURLConnection c = null;
        long t0 = System.currentTimeMillis();
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(connectMs);
            c.setReadTimeout(readMs);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            c.setRequestProperty("x-goog-api-key", key.trim());
            OutputStream o = c.getOutputStream();
            try { o.write(body.getBytes(UTF8)); } finally { o.close(); }
            r.httpCode = c.getResponseCode();
            InputStream in = r.httpCode >= 400 ? c.getErrorStream() : c.getInputStream();
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            if (in != null) {
                byte[] chunk = new byte[8192];
                int n;
                while ((n = in.read(chunk)) > 0) {
                    if (r.firstByteMs < 0) { r.firstByteMs = System.currentTimeMillis() - t0; }
                    buf.write(chunk, 0, n);
                }
                in.close();
            }
            r.totalMs = System.currentTimeMillis() - t0;
            String text2 = new String(buf.toByteArray(), UTF8);
            if (r.httpCode >= 400) {
                r.error = "http_" + r.httpCode;
                return r;
            }
            String b64 = audioB64(text2);
            if (b64 == null || b64.isEmpty()) { r.error = "no_audio"; return r; }
            byte[] pcm = base64(b64);
            if (pcm == null || pcm.length < 2) { r.error = "bad_base64"; return r; }
            r.pcm = pcm;
            return r;
        } catch (Throwable e) {
            r.totalMs = System.currentTimeMillis() - t0;
            r.error = e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage());
            return r;
        } finally {
            if (c != null) { try { c.disconnect(); } catch (Throwable ignored) { } }
        }
    }

    /** The base64 PCM in a generateContent answer: {@code inlineData.data} on the first part that has it. */
    static String audioB64(String json) {
        if (json == null) { return null; }
        int at = json.indexOf("\"inlineData\"");
        if (at < 0) { at = json.indexOf("\"inline_data\""); }
        if (at < 0) { return null; }
        int d = json.indexOf("\"data\"", at);
        if (d < 0) { return null; }
        int q1 = json.indexOf('"', d + 6);
        if (q1 < 0) { return null; }
        int q2 = json.indexOf('"', q1 + 1);
        if (q2 < 0) { return null; }
        return json.substring(q1 + 1, q2);
    }

    /** A JSON string body: the two characters that must be escaped, plus the control range. */
    static String json(String s) {
        StringBuilder b = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': b.append("\\\""); break;
                case '\\': b.append("\\\\"); break;
                case '\n': b.append("\\n"); break;
                case '\r': b.append("\\r"); break;
                case '\t': b.append("\\t"); break;
                default:
                    if (c < 0x20) { b.append(String.format("\\u%04x", (int) c)); } else { b.append(c); }
            }
        }
        return b.toString();
    }

    /** Standard base64, decoded here so this class needs nothing from the platform. */
    static byte[] base64(String s) {
        String abc = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        ByteArrayOutputStream out = new ByteArrayOutputStream(s.length() * 3 / 4 + 3);
        int acc = 0, bits = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '=' || c == '\n' || c == '\r' || c == ' ') { continue; }
            int v = abc.indexOf(c);
            if (v < 0) { continue; }
            acc = (acc << 6) | v;
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                out.write((acc >> bits) & 0xFF);
            }
        }
        return out.toByteArray();
    }
}
