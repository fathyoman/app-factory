package com.builder.htmlapp.tts;

import java.util.*;

/** tiny_voca Arabic front end: text (+ diacritized phrases) -> tokens with stress/optional.
 *  Ported from tiny_voca/arabic_frontend.py phonemize() (Apache-2.0). */
public final class TinyVocaFrontend {
    private static String shortenLongVowel(String value) {
        if ("aː".equals(value)) return "a";
        if ("iː".equals(value)) return "i";
        if ("uː".equals(value)) return "u";
        if ("ɑː".equals(value)) return "ɑ";
        return value;
    }

    public static final class Tok { public final String p; public final int word, stress; public final boolean opt;
        Tok(String p,int w,int s,boolean o){this.p=p;this.word=w;this.stress=s;this.opt=o;} }

    static final Set<String> PLURAL_HELPER = new HashSet<>(Arrays.asList("هم","أنتم","لكم","عليهم","بكم","منهم"));

    public static List<Tok> phonemize(String text, List<String> diacritized) {
        List<String[]> parts = TinyVocaText.splitPhrases(text);
        List<Tok> out = new ArrayList<>();
        out.add(new Tok("^", -1, 0, false));
        int wi = 0;
        for (int pi = 0; pi < parts.size(); pi++) {
            String[] ph = parts.get(pi);
            String punct = ph[1];
            String dphrase = diacritized.get(pi);
            String[] words = dphrase.trim().split("\\s+");
            List<TinyVocaRules.Seq> pw = new ArrayList<>();
            for (int j = 0; j < words.length; j++)
                pw.add(TinyVocaRules.wordPhones(words[j], j == 0, j == words.length - 1));
            for (int j = 1; j < pw.size(); j++) {
                if (pw.get(j).wasl && !pw.get(j-1).phones.isEmpty()) {
                    List<String> prev = pw.get(j-1).phones;
                    String last = prev.get(prev.size()-1);
                    if (TinyVocaRules.LONG.contains(last)) {
                        prev.set(prev.size()-1, shortenLongVowel(last));
                        pw.get(j-1).optional.set(pw.get(j-1).optional.size()-1, false);
                    } else if (!TinyVocaRules.VOWELS.contains(last)) {
                        String bare = TinyVocaText.stripMarks(words[j-1]);
                        String helper = PLURAL_HELPER.contains(bare) ? "u" : (bare.equals("من") ? "a" : "i");
                        prev.add(helper); pw.get(j-1).optional.add(false);
                    } else if (pw.get(j-1).optional.get(pw.get(j-1).optional.size()-1)) {
                        pw.get(j-1).optional.set(pw.get(j-1).optional.size()-1, false);
                    }
                }
            }
            for (int j = 1; j < pw.size(); j++) {
                if (TinyVocaText.stripMarks(words[j]).equals("الله") && !pw.get(j-1).phones.isEmpty()) {
                    List<String> p = pw.get(j-1).phones;
                    if (p.get(p.size()-1).equals("i")) {
                        List<String> q = pw.get(j).phones;
                        for (int k = 0; k < q.size(); k++) if (q.get(k).equals("lˤ")) q.set(k, "l");
                    }
                }
            }
            for (int j = 0; j < pw.size(); j++) {
                TinyVocaRules.Seq seq = pw.get(j);
                if (seq.phones.isEmpty()) continue;
                List<String> ps = TinyVocaRules.emphasis(seq.phones);
                int st = TinyVocaRules.syllableStress(ps);
                if (j > 0) out.add(new Tok(" ", -1, 0, false));
                for (int k = 0; k < ps.size(); k++)
                    out.add(new Tok(ps.get(k), wi, k == st ? 1 : 0, seq.optional.get(k)));
                wi++;
            }
            out.add(new Tok(punct.isEmpty() ? " " : punct, -1, 0, false));
        }
        if (!out.isEmpty() && out.get(out.size()-1).p.equals(" ")) out.remove(out.size()-1);
        out.add(new Tok("$", -1, 0, false));
        return out;
    }

    /** show() equivalent: ˈ stress, ? optional, spaces around punctuation. */
    public static String show(List<Tok> t) {
        StringBuilder b = new StringBuilder();
        for (Tok x : t) {
            if (x.word < 0) {
                if (x.p.equals("^") || x.p.equals("$")) continue;
                if (x.p.equals(" ")) b.append(' ');
                else b.append(' ').append(x.p).append(' ');
            } else {
                if (x.stress == 1) b.append('ˈ');
                b.append(x.p);
                if (x.opt) b.append('?');
            }
        }
        return b.toString().trim().replaceAll("\\s+", " ");
    }

    public static void main(String[] a) throws Exception {
        // input: one line per case = "TEXT<TAB>phrase1<TAB>phrase2..."
        List<String> lines = java.nio.file.Files.readAllLines(java.nio.file.Paths.get(a[0]));
        StringBuilder res = new StringBuilder();
        for (String line : lines) {
            if (line.trim().isEmpty()) continue;
            String[] c = line.split("\t");
            List<String> dia = new ArrayList<>(Arrays.asList(c).subList(1, c.length));
            List<Tok> t = phonemize(c[0], dia);
            res.append(show(t)).append('\n');
            System.out.println(show(t));
        }
        java.nio.file.Files.write(java.nio.file.Paths.get(a[1]), res.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}
