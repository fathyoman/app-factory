package com.builder.htmlapp.tts;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.*;

/** Text layer of the tiny-voca Arabic front end: normalize, split at pause punctuation, letters+marks.
 *  Ported from tiny_voca/arabic_frontend.py (Apache-2.0). */
public final class TinyVocaText {
    static final String PAUSE = "،,.؟?!:;؛…";
    static final String FATHA="َ",DAMMA="ُ",KASRA="ِ",SUKUN="ْ",SHADDA="ّ";
    static final String FATHATAN="ً",DAMMATAN="ٌ",KASRATAN="ٍ",DAGGER="ٰ";
    static final Set<Character> MARKS = new HashSet<>(Arrays.asList(
        FATHA.charAt(0),DAMMA.charAt(0),KASRA.charAt(0),SUKUN.charAt(0),SHADDA.charAt(0),
        FATHATAN.charAt(0),DAMMATAN.charAt(0),KASRATAN.charAt(0),DAGGER.charAt(0)));

    static String normalize(String text) {
        String t = Normalizer.normalize(text, Normalizer.Form.NFC).replace("ـ", "");
        t = t.replaceAll("[\"'«»“”()\\[\\]{}<>*_~`]", " ");
        t = t.replaceAll("\\s*-\\s*", " ");
        return t.replaceAll("\\s+", " ").trim();
    }

    /** [[phrase, punct], ...] split at pause punctuation; punct is the closing mark or "" at the end. */
    static List<String[]> splitPhrases(String text) {
        String t = normalize(text);
        List<String[]> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (PAUSE.indexOf(c) >= 0) {
                int j = i;
                while (j < t.length() && PAUSE.indexOf(t.charAt(j)) >= 0) j++;
                String ph = cur.toString().trim();
                String pu = t.substring(i, i + 1);
                if (!ph.isEmpty()) out.add(new String[]{ph, pu});
                else if (!out.isEmpty()) { String[] last = out.get(out.size() - 1); if (last[1].isEmpty()) last[1] = pu; }
                cur.setLength(0);
                i = j - 1;
            } else cur.append(c);
        }
        String ph = cur.toString().trim();
        if (!ph.isEmpty()) out.add(new String[]{ph, ""});
        return out;
    }

    /** One letter with the marks that follow it. */
    static final class L { char c; Set<Character> marks = new HashSet<>(); L(char c){this.c=c;} }

    static List<L> letters(String word) {
        List<L> out = new ArrayList<>();
        for (char ch : word.toCharArray()) {
            if (MARKS.contains(ch) && !out.isEmpty()) out.get(out.size() - 1).marks.add(ch);
            else if ((ch >= 'ء' && ch <= 'ي') || ch == 'ٱ') out.add(new L(ch));
        }
        return out;
    }

    static String stripMarks(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) if (!MARKS.contains(c)) b.append(c);
        return b.toString();
    }

    public static void main(String[] a) throws Exception {
        List<String> in = java.nio.file.Files.readAllLines(java.nio.file.Paths.get(a[0]));
        StringBuilder out = new StringBuilder();
        for (String line : in) {
            if (line.isEmpty()) continue;
            List<String[]> ph = splitPhrases(line);
            List<String> enc = new ArrayList<>();
            for (String[] p : ph) enc.add(p[0] + "|" + p[1]);
            out.append(String.join("\t", enc)).append("\n");
            System.out.println(normalize(line));
        }
        java.nio.file.Files.write(java.nio.file.Paths.get(a[1]), out.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        System.out.println("phrases written: " + out.length() + " bytes");
    }
}
