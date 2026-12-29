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
