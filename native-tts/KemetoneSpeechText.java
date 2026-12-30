package com.builder.htmlapp;

import java.util.ArrayList;
import java.util.List;

/** Sentence and phrase boundaries for offline speech. No punctuation is sent to the phonemiser. */
public final class KemetoneSpeechText {
    public static final class Segment {
        public final String text;
        public final int pauseMs;
        Segment(String text, int pauseMs) { this.text = text; this.pauseMs = pauseMs; }
    }

    private KemetoneSpeechText() { }

    /**
     * Comma pause: 140 ms; sentence/question/semicolon pause: 280 ms.
     * A punctuation-free run is capped at 24 words and receives a short 120 ms continuation gap.
     */
    public static List<Segment> split(String text) {
        ArrayList<Segment> out = new ArrayList<Segment>();
        if (text == null || text.trim().isEmpty()) { return out; }
        StringBuilder sentence = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if ("،,؛;.!؟?".indexOf(c) >= 0) {
                addBounded(out, sentence.toString(), c == ',' || c == '،' ? 140 : 280);
                sentence.setLength(0);
            } else {
                sentence.append(c);
            }
        }
        addBounded(out, sentence.toString(), 0);
        return out;
    }

    /**
     * The same split, for the ONNX model: a comma does not end a segment.
     *
     * <p>Each segment is its own inference, and every inference pays the model's own lead-in and
     * tail. On the 31-word sentence measured on 30 Dec the comma split gave 18.97 s and one pass
     * gave 10.95 s — 1.63 against 2.83 words a second, with 5.95 s of inserted silence against
     * 1.05 s. The model never sees the punctuation anyway (it is stripped before the phonemiser),
     * so the comma pause only adds a restart it can say itself. Sentence ends still split, and the
     * 24-word bound still applies.
     */
    public static List<Segment> splitForModel(String text) {
        ArrayList<Segment> out = new ArrayList<Segment>();
        if (text == null || text.trim().isEmpty()) { return out; }
        StringBuilder sentence = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if ("\u061B;.!\u061F?".indexOf(c) >= 0) {
                addBounded(out, sentence.toString(), 280);
                sentence.setLength(0);
            } else {
                sentence.append(c);
            }
        }
        addBounded(out, sentence.toString(), 0);
        return out;
    }

    private static void addBounded(List<Segment> out, String text, int finalPauseMs) {
        String trimmed = text.trim();
        if (trimmed.isEmpty()) { return; }
        String[] words = trimmed.split("\\s+");
        StringBuilder part = new StringBuilder();
        int count = 0;
        for (String word : words) {
            if (count == 24) {
                out.add(new Segment(part.toString(), 120));
                part.setLength(0);
                count = 0;
            }
            if (count++ > 0) { part.append(' '); }
            part.append(word);
        }
        if (part.length() > 0) { out.add(new Segment(part.toString(), finalPauseMs)); }
    }
}
