package com.builder.htmlapp;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * KemeTone's Egyptian (Cairene) Arabic front-end, ported from the model author's
 * {@code kemetone/g2p.py} so it can run on the phone without Python.
 *
 * <p>Pipeline, in this order (the order matters):
 * <ol>
 *   <li>normalise the text: drop {@code [citations]}, tatweel and Latin runs;</li>
 *   <li>canonicalise harakat/shadda order, then drop word-final i'rab;</li>
 *   <li>phonemise with espeak-ng (injected: {@link Phonemizer});</li>
 *   <li>unify the affricate: espeak emits {@code dʒ} or {@code d͡ʒ} on the data Nova ships,
 *       while the model's inventory has the single codepoint {@code ʤ} (U+02A4). Without this
 *       step the ج→ɡ rule never fires and the voice comes out MSA while still "working";</li>
 *   <li>apply the Cairene consonant rules word by word, with the author's exception lexicons;</li>
 *   <li>strip symbols the model's inventory does not contain.</li>
 * </ol>
 *
 * <p>No Android types here on purpose: the rules are checked on a plain JVM
 * ({@code qa/kemetone-g2p/run.sh}).
 */
public final class KemetoneG2P {

    /** espeak-ng wrapper: text in, IPA out. Injectable so the rules test without espeak. */
    public interface Phonemizer {
        String phonemize(String text) throws Exception;
    }

    /* ---- Arabic orthography (ported from kemetone/arabic.py) ---- */
    private static final char SHADDA = '\u0651';
    private static final String FINAL_MARKS = "\u064B\u064C\u064D\u064E\u064F\u0650\u0652\u0670";
    private static final String ALL_HARAKAT = FINAL_MARKS + SHADDA;
    private static final String KEPT_FINAL = "\u0651\u0652";
    private static final String ALEF_VARIANTS_FROM = "\u0623\u0625\u0622\u0671\u0629\u0649";
    private static final String ALEF_VARIANTS_TO = "\u0627\u0627\u0627\u0627\u0647\u064A";
    private static final String ARABIC_LETTERS =
            "\u0627\u0628\u062A\u062B\u062C\u062D\u062E\u062F\u0630\u0631\u0632\u0633\u0634\u0635\u0636"
            + "\u0637\u0638\u0639\u063A\u0641\u0642\u0643\u0644\u0645\u0646\u0647\u0648\u064A\u0621\u0623"
            + "\u0625\u0622\u0626\u0624\u0629\u0649";

    /* ---- phoneme symbols ---- */
    private static final String PH_JEEM = "\u02A4";                   // ʤ
    private static final String PH_QAF = "q";
    private static final String PH_THEH = "\u03B8";                  // θ
    private static final String PH_DHAL = "\u00F0";                  // ð
    private static final String PH_AFFRICATE = "d\u0292";            // dʒ
    private static final String PH_AFFRICATE_TIED = "d\u0361\u0292"; // d͡ʒ

    private static final String[] Q_NEXT_TRIGGERS = {"\u0633\u0648\u0631\u0647", "\u0633\u0648\u0631"};
    private static final String[] PROCLITICS = {
            "\u0648\u0627\u0644", "\u0641\u0627\u0644", "\u0628\u0627\u0644", "\u0643\u0627\u0644",
            "\u0644\u0644", "\u0627\u0644", "\u0648", "\u0641", "\u0628", "\u0643", "\u0644"};

    private final Phonemizer phonemizer;
    private final Map<String, Set<String>> lexicon = new HashMap<String, Set<String>>();
    private final boolean dialect;
    private final boolean pausal;

    /* Counters, so a report can say what fired instead of asserting it did. */
    public int words = 0;
    public final Map<String, Integer> rules = new HashMap<String, Integer>();
    public final Map<String, Integer> exceptions = new HashMap<String, Integer>();
    public int ambiguous = 0;

    public KemetoneG2P(Phonemizer phonemizer) {
        this(phonemizer, true, true);
    }

    public KemetoneG2P(Phonemizer phonemizer, boolean dialect, boolean pausal) {
        this.phonemizer = phonemizer;
        this.dialect = dialect;
        this.pausal = pausal;
    }

    /** Add one of the author's exception lexicons (key: ق ث ذ ظ). One word per line. */
    public void addLexicon(String letter, String tsv) {
        Set<String> set = new HashSet<String>();
        if (tsv != null) {
            for (String line : tsv.split("\n")) {
                int hash = line.indexOf('#');
                if (hash >= 0) { line = line.substring(0, hash); }
                line = line.trim();
                if (line.isEmpty()) { continue; }
                int tab = line.indexOf('\t');
                set.add(tab >= 0 ? line.substring(0, tab) : line);
            }
        }
        lexicon.put(letter, set);
    }

    /** Text in, IPA out. Empty input gives an empty string; default mode drops final i'rab. */
    public String phonemize(String input) throws Exception {
        return phonemizeInternal(input, false);
    }

    /** Preserve reviewed/user-supplied final vowels from the Egyptian diacritizer. */
    public String phonemizeMarked(String input) throws Exception {
        return phonemizeInternal(input, true);
    }

    private String phonemizeInternal(String input, boolean preserveFinalMarks) throws Exception {
        String text = normalizeText(input == null ? "" : input);
        if (text.isEmpty()) { return ""; }
        text = normalizeMarks(text);
        if (pausal && !preserveFinalMarks) { text = stripIrab(text); }

        String raw = unifyAffricate(phonemizer.phonemize(text));
        if (!dialect) { return cleanPhonemes(raw); }

        String[] wordsIn = text.split(" ");
        String[] parts = raw.split(" ");
        words += wordsIn.length;
        StringBuilder out = new StringBuilder();
        if (parts.length == wordsIn.length) {
            for (int i = 0; i < parts.length; i++) {
                if (i > 0) { out.append(' '); }
                out.append(rewriteWord(parts[i], wordsIn[i], i > 0 ? wordsIn[i - 1] : null));
            }
        } else {
            /* espeak merged or split a word; go word by word so the rules stay word-scoped. */
            for (int i = 0; i < wordsIn.length; i++) {
                if (i > 0) { out.append(' '); }
                String w = wordsIn[i];
                out.append(rewriteWord(phonemizer.phonemize(w), w, i > 0 ? wordsIn[i - 1] : null));
            }
        }
        return cleanPhonemes(out.toString());
    }

    /* ---- steps ---- */

    static String normalizeText(String text) {
        text = text.replaceAll("\\[[^\\]]*\\]", " ");
        /* Tatweel has no phonetic value, but espeak reads it BY NAME when it stands alone. */
        text = text.replace("\u0640", "");
        text = text.replaceAll("[A-Za-z]+", " ");
        return text.replaceAll("\\s+", " ").trim();
    }

    /** harakat+shadda -> shadda+harakat, then collapse duplicated marks (ported verbatim). */
    static String normalizeMarks(String text) {
        String prev = null;
        while (!text.equals(prev)) {
            prev = text;
            text = text.replaceAll("([" + ALL_HARAKAT + "])([" + SHADDA + "])", "$2$1");
        }
        return text.replaceAll("([" + ALL_HARAKAT + "])\\1+", "$1");
    }

    /** Drop word-final case endings, keeping final shadda and sukun. */
    static String stripIrab(String text) {
        StringBuilder out = new StringBuilder();
        String[] wordsIn = text.split(" ");
        for (int w = 0; w < wordsIn.length; w++) {
            if (w > 0) { out.append(' '); }
            String word = wordsIn[w];
            int i = word.length();
            while (i > 0 && ALL_HARAKAT.indexOf(word.charAt(i - 1)) >= 0) { i--; }
            out.append(word, 0, i);
            for (int k = i; k < word.length(); k++) {
                char c = word.charAt(k);
                if (KEPT_FINAL.indexOf(c) >= 0) { out.append(c); }
            }
        }
        return out.toString();
    }

    /** dʒ / d͡ʒ -> ʤ, so the ج rule can actually fire on the espeak data Nova ships. */
    static String unifyAffricate(String phonemes) {
        if (phonemes == null) { return ""; }
        return phonemes.replace(PH_AFFRICATE_TIED, PH_JEEM).replace(PH_AFFRICATE, PH_JEEM);
    }

    static String cleanPhonemes(String phonemes) {
        String out = phonemes.replaceAll("(?<=\\S)\\.(?=\\S)", "");
        out = out.replace("\u032A", "")   // combining bridge below (dental)
                 .replace("\u02E4", "")   // pharyngealisation marker
                 .replace("[", "").replace("]", "")
                 .replace("{", "").replace("}", "");
        return out.replaceAll("\\s+", " ").trim();
    }

    private String rewriteWord(String ph, String word, String prev) {
        String skel = skeleton(word);
        if (ph.indexOf(PH_JEEM) >= 0) {
            count(rules, "ج>ɡ");
            ph = ph.replace(PH_JEEM, "\u0261"); // ɡ
        }
        if (ph.indexOf(PH_QAF) >= 0) {
            boolean keepQ = lookup(skel, lexicon.get("\u0642"))
                    || (prev != null && isQNextTrigger(skeleton(prev)));
            if (keepQ) {
                count(exceptions, "ق>q");
            } else {
                count(rules, "ق>ʔ");
                ph = ph.replace(PH_QAF, "\u0294");
            }
        }
        if (ph.indexOf(PH_THEH) >= 0) {
            if (lookup(skel, lexicon.get("\u062B"))) {
                count(exceptions, "ث>s");
                ph = ph.replace(PH_THEH, "s");
            } else {
                count(rules, "ث>t");
                ph = ph.replace(PH_THEH, "t");
            }
        }
        if (ph.indexOf(PH_DHAL) >= 0) {
            boolean hasDhal = skel.indexOf('\u0630') >= 0;
            boolean hasZah = skel.indexOf('\u0638') >= 0;
            if (hasDhal && hasZah) {
                ambiguous++;
            } else if (hasZah) {
                if (lookup(skel, lexicon.get("\u0638"))) {
                    count(exceptions, "ظ>d");
                    ph = ph.replace(PH_DHAL, "d\u02E4");
                } else {
                    count(rules, "ظ>z");
                    ph = ph.replace(PH_DHAL, "z\u02E4");
                }
            } else if (hasDhal) {
                if (lookup(skel, lexicon.get("\u0630"))) {
                    count(exceptions, "ذ>d");
                    ph = ph.replace(PH_DHAL, "d");
                } else {
                    count(rules, "ذ>z");
                    ph = ph.replace(PH_DHAL, "z");
                }
            }
        }
        return ph;
    }

    private static boolean isQNextTrigger(String skel) {
        for (String t : Q_NEXT_TRIGGERS) { if (t.equals(skel)) { return true; } }
        return false;
    }

    private static void count(Map<String, Integer> m, String key) {
        Integer n = m.get(key);
        m.put(key, n == null ? 1 : n + 1);
    }

    /** Lookup that tolerates fused proclitics (up to two layers), like the author's code. */
    static boolean lookup(String skel, Set<String> lex) {
        if (lex == null || lex.isEmpty()) { return false; }
        if (lex.contains(skel)) { return true; }
        Set<String> seen = new HashSet<String>();
        seen.add(skel);
        List<String> frontier = new ArrayList<String>();
        frontier.add(skel);
        for (int depth = 0; depth < 2; depth++) {
            List<String> next = new ArrayList<String>();
            for (String w : frontier) {
                for (String p : PROCLITICS) {
                    if (w.startsWith(p) && w.length() - p.length() >= 3) {
                        String s = w.substring(p.length());
                        if (lex.contains(s)) { return true; }
                        if (seen.add(s)) { next.add(s); }
                    }
                }
            }
            frontier = next;
        }
        return false;
    }

    /** Lookup key: Arabic letters only, orthography normalised. */
    static String skeleton(String word) {
        StringBuilder letters = new StringBuilder();
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            if (Character.getType(c) == Character.NON_SPACING_MARK) { continue; }
            letters.append(c);
        }
        String s = Normalizer.normalize(letters.toString(), Normalizer.Form.NFC);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            int idx = ALEF_VARIANTS_FROM.indexOf(c);
            if (idx >= 0) { c = ALEF_VARIANTS_TO.charAt(idx); }
            if (ARABIC_LETTERS.indexOf(c) >= 0) { out.append(c); }
        }
        return out.toString();
    }

    /** One-line report of what fired. */
    public String stats() {
        return String.format(Locale.ROOT, "words=%d rules=%s exceptions=%s ambiguous=%d",
                words, rules, exceptions, ambiguous);
    }
}
