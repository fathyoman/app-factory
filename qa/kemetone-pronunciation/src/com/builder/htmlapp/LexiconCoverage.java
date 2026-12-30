/* What the Egyptian voice still reads wrong, counted.
 *
 *   qa/kemetone-pronunciation/run.sh
 *
 * The front end on main is already the arz fork (`KemetoneTts.buildG2P` calls `ArzPhon.phonemize`
 * with the arz espeak data), so the remaining pronunciation lever is the reviewed Cairene lexicon in
 * `KemetoneArabicTashkeel`: a word it marks is read with Egyptian vowels, a word it does not mark
 * falls through to whatever the phonemiser decides on its own.
 *
 * This counts that, per word, on the sentences the app actually proves its voice with — read from
 * `sentences.txt`, which is generated from `qa/arz/arz_phon_test.cpp` and `native-tts/KemetoneTts.java`
 * rather than retyped. It does not judge the vowels; it reports which words are covered and which are
 * not, and names the uncovered words that carry the letters where MSA and Cairene part ways.
 */
package com.builder.htmlapp;

import java.io.File;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

public final class LexiconCoverage {

    /* Letters whose Cairene reading differs from MSA: ج (ɡ not dʒ), ق (ʔ not q), ث (t not θ),
       ذ (d not ð), ظ (dˤ not ðˤ). A word with none of them is much less likely to be heard wrong. */
    static final String TRICKY = "\u062c\u0642\u062b\u0630\u0638";

    public static void main(String[] args) throws Exception {
        String path = args.length > 0 ? args[0] : "qa/kemetone-pronunciation/sentences.txt";
        List<String> lines = Files.readAllLines(new File(path).toPath(), Charset.forName("UTF-8"));
        int words = 0, marked = 0, tricky = 0, trickyUnmarked = 0;
        List<String> misses = new ArrayList<String>();
        for (String line : lines) {
            if (line.trim().isEmpty()) { continue; }
            /* Numbers and punctuation are the front end's job, not the lexicon's: keep Arabic words. */
            for (String raw : line.split("[\\s\u060c\u061b.!?\u061f]+")) {
                String w = raw.trim();
                if (w.isEmpty() || !w.matches("[\u0600-\u06FF]+")) { continue; }
                words++;
                String out = KemetoneArabicTashkeel.applyEgyptian(w);
                boolean changed = !out.equals(w);
                boolean hasTricky = false;
                for (int i = 0; i < w.length(); i++) { if (TRICKY.indexOf(w.charAt(i)) >= 0) { hasTricky = true; } }
                if (hasTricky) { tricky++; }
                if (changed) {
                    marked++;
                } else if (hasTricky) {
                    trickyUnmarked++;
                    if (misses.size() < 40) { misses.add(w); }
                }
            }
        }
        System.out.println("sentences: " + lines.size());
        System.out.println("Arabic words: " + words);
        System.out.printf("marked by the Cairene lexicon: %d (%.1f%%)%n",
                marked, words == 0 ? 0 : 100.0 * marked / words);
        System.out.println("words with ج/ق/ث/ذ/ظ: " + tricky);
        System.out.printf("of those, NOT marked: %d (%.1f%% of the tricky ones)%n",
                trickyUnmarked, tricky == 0 ? 0 : 100.0 * trickyUnmarked / tricky);
        if (!misses.isEmpty()) {
            System.out.println("uncovered tricky words: " + String.join(" ", misses));
        }
        if (words == 0) { System.out.println("FAIL: no Arabic words were read"); System.exit(1); }
        System.out.println("ALL OK");
    }
}
