package com.nova.egyptian.tts;

import org.json.JSONObject;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The KemeTone model's two text-side artefacts: its 178-symbol vocabulary (from {@code config.json})
 * and its style rows ({@code voice.npy}, shape {@code 510 × 1 × 256}).
 *
 * <p>Pure Java on purpose — no Android types, no ONNX — so the token mapping can be checked against
 * the reference run on a plain JVM ({@code qa/kemetone-g2p/run.sh}). A wrong mapping here does not
 * crash anything; it just makes the voice say the wrong sounds, which is the failure mode this file
 * exists to make impossible to miss.
 */
public final class KemetoneVoice {

    /** Model limits, from the model card and config.json. */
    public static final int CONTEXT = 510;
    public static final int STYLE_DIM = 256;
    public static final int SAMPLE_RATE = 24000;

    private KemetoneVoice() { }

    /** Parse the {@code vocab} object of config.json into symbol -> id. */
    public static Map<String, Integer> vocabFromConfig(String configJson) {
        Map<String, Integer> out = new HashMap<String, Integer>();
        JSONObject root;
        try {
            /* Android's org.json throws a checked JSONException here (the desktop jar does not),
               so this catch is required to compile on the device toolchain. */
            root = new JSONObject(configJson);
        } catch (Exception e) {
            /* A config that will not parse is a corrupt model, not an empty vocabulary: fail loudly
               instead of synthesising with no symbols at all, which would only sound broken. */
            throw new IllegalArgumentException("config.json will not parse: " + e.getMessage(), e);
        }
        JSONObject vocab = root.optJSONObject("vocab");
        if (vocab == null) { return out; }
        for (java.util.Iterator<String> it = vocab.keys(); it.hasNext(); ) {
            String k = it.next();
            out.put(k, vocab.optInt(k, -1));
        }
        return out;
    }

    /**
     * IPA string -> model token ids, with the model's start/end padding id (0) on both ends and
     * only unknown symbols dropped. Mirrors the reference runtime exactly:
     * {@code [0] + [vocab[c] for c in ipa if c in vocab] + [0]}.
     */
    public static int[] tokenIds(String ipa, Map<String, Integer> vocab) {
        List<Integer> ids = new ArrayList<Integer>();
        ids.add(0);
        if (ipa != null) {
            for (int i = 0; i < ipa.length(); i++) {
                String c = String.valueOf(ipa.charAt(i));
                /* A space is a real token in this inventory (id 16): the reference run keeps it,
                   and dropping it changes the timing the model was trained on. */
                Integer id = vocab.get(c);
                if (id != null) { ids.add(id); }
            }
        }
        ids.add(0);
        int[] out = new int[ids.size()];
        for (int i = 0; i < out.length; i++) { out[i] = ids.get(i); }
        return out;
    }

    /** How many symbols in this IPA the model does not know (0 is the healthy answer). */
    public static int unknownSymbols(String ipa, Map<String, Integer> vocab) {
        int n = 0;
        if (ipa == null) { return 0; }
        for (int i = 0; i < ipa.length(); i++) {
            String c = String.valueOf(ipa.charAt(i));
            if (" ".equals(c)) { continue; }
            if (!vocab.containsKey(c)) { n++; }
        }
        return n;
    }

    /**
     * Split IPA at word boundaries so no chunk exceeds the model's 510-token window.
     * A single word longer than the window is returned alone rather than cut mid-sound.
     */
    public static List<String> chunk(String ipa, int maxTokens) {
        List<String> out = new ArrayList<String>();
        if (ipa == null || ipa.trim().isEmpty()) { return out; }
        int limit = maxTokens <= 2 ? CONTEXT : maxTokens;
        StringBuilder cur = new StringBuilder();
        int curLen = 0;
        for (String word : ipa.trim().split("\\s+")) {
            int w = word.length();
            if (curLen > 0 && curLen + 1 + w > limit - 2) { /* room for the two padding ids */
                out.add(cur.toString());
                cur.setLength(0);
                curLen = 0;
            }
            if (curLen > 0) { cur.append(' '); curLen++; }
            cur.append(word);
            curLen += w;
        }
        if (curLen > 0) { out.add(cur.toString()); }
        return out;
    }

    /**
     * Parse a .npy file holding {@code (rows, 1, 256)} float32 little-endian (what the ONNX build
     * ships as voice.npy). Returns one 256-float row per style index.
     */
    public static float[][] parseNpy(byte[] data) {
        if (data == null || data.length < 128) { return null; }
        if ((data[0] & 0xFF) != 0x93 || data[1] != 'N' || data[2] != 'U' || data[3] != 'M'
                || data[4] != 'P' || data[5] != 'Y') {
            return null;
        }
        int major = data[6] & 0xFF;
        int headerLen;
        int headerStart;
        if (major == 1) {
            headerLen = (data[8] & 0xFF) | ((data[9] & 0xFF) << 8);
            headerStart = 10;
        } else {
            headerLen = (data[8] & 0xFF) | ((data[9] & 0xFF) << 8)
                    | ((data[10] & 0xFF) << 16) | ((data[11] & 0xFF) << 24);
            headerStart = 12;
        }
        String header = new String(data, headerStart, headerLen, StandardCharsets.US_ASCII);
        if (!header.contains("<f4")) { return null; }
        int shapeAt = header.indexOf("'shape':");
        if (shapeAt < 0) { return null; }
        int open = header.indexOf('(', shapeAt);
        int close = header.indexOf(')', open);
        if (open < 0 || close < 0) { return null; }
        String[] dims = header.substring(open + 1, close).split(",");
        int rows = -1;
        int rowFloats = -1;
        for (String d : dims) {
            String t = d.trim();
            if (t.isEmpty()) { continue; }
            int v;
            try { v = Integer.parseInt(t); } catch (NumberFormatException e) { return null; }
            if (rows < 0) { rows = v; } else { rowFloats = (rowFloats < 0 ? v : rowFloats * v); }
        }
        if (rows <= 0) { return null; }
        if (rowFloats < 0) { rowFloats = STYLE_DIM; }
        int dataStart = headerStart + headerLen;
        int need = rows * rowFloats * 4;
        if (data.length - dataStart < need) { return null; }
        ByteBuffer buf = ByteBuffer.wrap(data, dataStart, need).order(ByteOrder.LITTLE_ENDIAN);
        float[][] out = new float[rows][rowFloats];
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < rowFloats; c++) { out[r][c] = buf.getFloat(); }
        }
        return out;
    }

    /** The style row the model uses for a phoneme string: {@code min(len(ipa)-1, rows-1)}. */
    public static float[] styleRow(float[][] voice, int ipaLength) {
        if (voice == null || voice.length == 0) { return null; }
        int row = Math.min(Math.max(ipaLength - 1, 0), voice.length - 1);
        return voice[row];
    }
}
