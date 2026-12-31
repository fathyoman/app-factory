package com.builder.htmlapp.tts;

import java.util.*;

/** Arabic letter/diacritic -> phoneme rules, ported from tiny_voca/arabic_frontend.py (Apache-2.0).
 *  Levantine layer (DIALECT=lv): ق->ʔ (except LEVANT_Q_WORDS), ج->ʒ, ث/ذ/ظ->s/z/zˤ, final ة->e,
 *  3sg -o, aj/aw->eː/oː, no case endings, -an kept, pausal everywhere. */
public final class TinyVocaRules {
    static final char FATHA='َ', DAMMA='ُ', KASRA='ِ', SUKUN='ْ', SHADDA='ّ',
                      FATHATAN='ً', DAMMATAN='ٌ', KASRATAN='ٍ', DAGGER='ٰ';
    static final Set<Character> SHORT = Set.of(FATHA, DAMMA, KASRA);
    static final Set<Character> TANWEEN = Set.of(FATHATAN, DAMMATAN, KASRATAN);
    static final Map<Character,String> SHORTV = Map.of(FATHA,"a", DAMMA,"u", KASRA,"i");
    static final Map<Character,String> TANV = Map.of(FATHATAN,"a", DAMMATAN,"u", KASRATAN,"i");
    static final String SUN = "تثدذرزسشصضطظلن";
    static final Set<String> EMPHATIC = Set.of("sˤ","dˤ","tˤ","ðˤ","zˤ","q","lˤ");
    static final Set<String> BACKING = Set.of("x","ɣ","r");
    static final Set<String> VOWELS = Set.of("a","i","u","aː","iː","uː","ɑ","ɑː","eː","oː","e","o");
    static final Set<String> LONG = Set.of("aː","iː","uː","ɑː","eː","oː");
    static final Set<String> GUTTURAL_A = Set.of("ħ","ʕ","x","ɣ","ʔ","h","q","r","sˤ","dˤ","tˤ","zˤ","ðˤ");
    static final Map<Character,String> CONS = new HashMap<>();
    static { String[][] m = {{"ء","ʔ"},{"أ","ʔ"},{"إ","ʔ"},{"ؤ","ʔ"},{"ئ","ʔ"},{"ب","b"},{"ت","t"},{"ث","θ"},
        {"ج","dʒ"},{"ح","ħ"},{"خ","x"},{"د","d"},{"ذ","ð"},{"ر","r"},{"ز","z"},{"س","s"},{"ش","ʃ"},{"ص","sˤ"},
        {"ض","dˤ"},{"ط","tˤ"},{"ظ","ðˤ"},{"ع","ʕ"},{"غ","ɣ"},{"ف","f"},{"ق","q"},{"ك","k"},{"ل","l"},{"م","m"},
        {"ن","n"},{"ه","h"},{"و","w"},{"ي","j"},{"ة","t"}};
        for (String[] p : m) CONS.put(p[0].charAt(0), p[1]); }
    static final boolean DIALECT = true, QAF_G = true, QAF_HAMZA = true;
    static final Set<String> Q_WORDS = new HashSet<>(Arrays.asList(
        "القرآن قرآن اقتصاد الاقتصاد قطاع القطاع قضية القضية قانون القانون قمة القمة مقال المقال تحقيق التحقيق حقوق الحقوق القدس مستقبل المستقبل".split(" ")));
    /** MSA irregular spellings (spelling hides a long vowel). */
    static final Map<String,String> LEXICON = new HashMap<>();
    static { String[][] m = {{"هذا","haːðaː"},{"هذه","haːðihi"},{"لكن","laːkin"},{"الله","ʔallˤaːh"},
        {"والله","wallˤaːhi"},{"بالله","billaːhi"},{"لله","lillaːhi"},{"إله","ʔilaːh"},{"عمرو","ʕamr"},{"مئة","miʔa"}};
        for (String[] p : m) LEXICON.put(p[0], p[1]); }

    public static final class Seq { public final List<String> phones = new ArrayList<>();
        public final List<Boolean> optional = new ArrayList<>(); public boolean wasl;
        void add(String p, boolean o) { phones.add(p); optional.add(o); } }

    static String last(List<String> o) { return o.isEmpty() ? "" : o.get(o.size()-1); }

    public static Seq wordPhones(String word, boolean firstInPhrase, boolean lastInPhrase) {
        Seq s = new Seq();
        String bare = TinyVocaText.stripMarks(word);
        String[] dia = TinyVocaLexicon.of(bare, firstInPhrase);
        if (dia != null) { for (String p : dia) s.add(p, false); return s; }
        if (LEXICON.containsKey(bare)) {
            List<String> seq = new ArrayList<>(Arrays.asList(LEXICON.get(bare).split("(?<=\\D)(?=\\D)|(?<=ː)")));
            s.phones.addAll(seq); for (int i=0;i<seq.size();i++) s.optional.add(false);
            s.wasl = bare.startsWith("ال"); return s;
        }
        List<TinyVocaText.L> L = TinyVocaText.letters(word);
        if (L.isEmpty()) return s;
        int n0 = L.size();
        // pronoun -ka / -ki after a consonant: the case vowel goes, the suffix vowel moves before k
        if (n0 > 2 && L.get(n0-1).c=='ك' && (L.get(n0-1).marks.contains(FATHA) || L.get(n0-1).marks.contains(KASRA))
                && "اويى".indexOf(L.get(n0-2).c) < 0) {
            char v = L.get(n0-1).marks.contains(FATHA) ? FATHA : KASRA;
            Set<Character> m2 = new HashSet<>(L.get(n0-2).marks);
            m2.removeAll(SHORT); m2.removeAll(TANWEEN); m2.remove(SUKUN); m2.add(v);
            L.get(n0-2).marks = m2;
            Set<Character> m1 = new HashSet<>(L.get(n0-1).marks);
            m1.remove(FATHA); m1.remove(KASRA); m1.add(SUKUN);
            L.get(n0-1).marks = m1;
        }
        if (n0 > 2 && L.get(n0-1).c=='ك' && !hasAny(L.get(n0-1).marks, SHORT, TANWEEN, Set.of(SUKUN,SHADDA))
                && L.get(n0-2).marks.contains(DAMMA) && "اويى".indexOf(L.get(n0-2).c) < 0) {
            Set<Character> m2 = new HashSet<>(L.get(n0-2).marks); m2.remove(DAMMA); m2.add(FATHA);
            L.get(n0-2).marks = m2; L.get(n0-1).marks = new HashSet<>(Set.of(SUKUN));
        }
        if (n0 > 4 && "اموهن".indexOf(L.get(n0-1).c) >= 0) {
            String pair = "" + L.get(n0-2).c + L.get(n0-1).c;
            if (Set.of("ها","هم","كم","نا","هن").contains(pair) && "اويى".indexOf(L.get(n0-3).c) < 0
                    && !Collections.disjoint(L.get(n0-3).marks, SHORT) && !L.get(n0-3).marks.contains(SUKUN)) {
                Set<Character> m3 = new HashSet<>(L.get(n0-3).marks); m3.removeAll(SHORT); m3.add(SUKUN);
                L.get(n0-3).marks = m3;
            }
        }
        boolean fathatanN = false;
        int k = (L.get(L.size()-1).c=='ا' || L.get(L.size()-1).c=='ى') && L.size() > 1 ? L.size()-2 : L.size()-1;
        if (L.get(k).marks.contains(FATHATAN) && L.get(k).c != 'ة') {
            Set<Character> mk = new HashSet<>(L.get(k).marks); mk.remove(FATHATAN); mk.add(SUKUN);
            L.get(k).marks = mk; fathatanN = true;
            if (k == L.size()-2) L.remove(L.size()-1);
        }
        lastInPhrase = true;
        boolean saudi = TinyVocaLexicon.SAUDI;
        boolean qAsG = DIALECT && saudi && QAF_G && !Q_WORDS.contains(bare);
        boolean qAsHamza = DIALECT && !saudi && QAF_HAMZA && !Q_WORDS.contains(bare);
        if (!TinyVocaLexicon.SAUDI && L.size() > 2 && L.get(L.size()-1).c=='ه' && "اويى".indexOf(L.get(L.size()-2).c) < 0
                && (L.get(L.size()-1).marks.contains(DAMMA) || hasAny(L.get(L.size()-2).marks, Set.of(DAMMA,FATHA,KASRA), Set.of(), Set.of()))
                && !L.get(L.size()-2).marks.contains(SUKUN) && !L.get(L.size()-1).marks.contains(SHADDA)) {
            Set<Character> m2 = new HashSet<>(L.get(L.size()-2).marks);
            m2.removeAll(SHORT); m2.removeAll(TANWEEN); m2.add(SUKUN);
            L.get(L.size()-2).marks = m2;
            TinyVocaText.L o = new TinyVocaText.L('\u0000'); o.marks = new HashSet<>(Set.of('o'));
            L.set(L.size()-1, o);
        }
        List<String> out = s.phones;
        int i = 0;
        List<TinyVocaText.L> pro = new ArrayList<>();
        while (i < L.size()-2 && "وفبك".indexOf(L.get(i).c) >= 0 && L.get(i+1).c=='ا' && L.get(i+2).c=='ل' && i == 0) {
            pro.add(L.get(i)); i++; break;
        }
        boolean artL = false;
        if (i == 0 && L.size() > 2 && L.get(0).c=='ل' && L.get(1).c=='ل' && !L.get(0).marks.contains(SUKUN)) {
            s.add("l", false); s.add("i", false); i = 1; artL = true;
        }
        for (TinyVocaText.L c : pro) {
            s.add(CONS.get(c.c), false);
            char sv = c.marks.contains(FATHA) ? FATHA : c.marks.contains(KASRA) ? KASRA : c.marks.contains(DAMMA) ? DAMMA : (c.c=='ب' ? KASRA : FATHA);
            s.add(SHORTV.get(sv), false);
        }
        if (!artL && i < L.size()-1 && (L.get(i).c=='ا' || L.get(i).c=='ٱ') && L.get(i+1).c=='ل') {
            String nxt = i+2 < L.size() ? String.valueOf(L.get(i+2).c) : "";
            if (pro.isEmpty()) {
                s.wasl = true;
                if (firstInPhrase) { s.add("ʔ", false); s.add("a", false); }
            }
            i++;
            if (!nxt.isEmpty() && SUN.indexOf(nxt.charAt(0)) >= 0) {
                i++;
                if (L.get(i).c != 'ل' && !L.get(i).marks.contains(SHADDA)) L.get(i).marks.add(SHADDA);
            } else { s.add("l", false); i++; }
        } else if (artL) {
            i = 1;
            String nxt = L.size() > 2 ? String.valueOf(L.get(2).c) : "";
            if (!nxt.isEmpty() && SUN.indexOf(nxt.charAt(0)) >= 0 && !nxt.equals("ل")) {
                i = 2; if (!L.get(2).marks.contains(SHADDA)) L.get(2).marks.add(SHADDA);
            } else { s.add("l", false); i = 2; }
        } else if (i == 0 && (L.get(0).c=='ا' || L.get(0).c=='ٱ')) {
            s.wasl = true;
            char sv = FATHA;
            for (char c : SHORT) if (L.get(0).marks.contains(c)) { sv = c; break; }
            if (!hasAny(L.get(0).marks, SHORT, Set.of(), Set.of())) sv = KASRA;
            if (firstInPhrase) { s.add("ʔ", false); s.add(SHORTV.get(sv), false); }
            i = 1;
        }
        int n = L.size();
        while (i < n) {
            char c = L.get(i).c;
            Set<Character> m = L.get(i).marks;
            boolean last = i == n-1;
            TinyVocaText.L nxtL = i+1 < n ? L.get(i+1) : null;
            String prevV = out.isEmpty() ? "" : out.get(out.size()-1);
            if (c == 'ا') {
                if (prevV.equals("a") || prevV.equals("ɑ")) out.set(out.size()-1, "aː");
                else if (last && n > 1 && L.get(i-1).c == 'و') { /* silent after plural waw */ }
                else if (i > 0 && L.get(i-1).marks.contains(FATHATAN)) { /* handled */ }
                else s.add("aː", false);
                i++; continue;
            }
            if (c == 'آ') { s.add("ʔ", false); s.add("aː", false); i++; continue; }
            if (c == 'ى') {
                if (prevV.equals("a") || prevV.equals("ɑ") || prevV.isEmpty()) {
                    if (!out.isEmpty()) out.set(out.size()-1, "aː"); else s.add("aː", false);
                } else if (prevV.equals("i")) out.set(out.size()-1, "iː");
                else s.add("aː", false);
                i++; continue;
            }
            if ((c == 'و' || c == 'ي') && !hasAny(m, SHORT, TANWEEN, Set.of(SHADDA))) {
                String lv = c == 'و' ? "u" : "i", lvLong = c == 'و' ? "uː" : "iː";
                if (prevV.equals(lv)) { out.set(out.size()-1, lvLong); i++; continue; }
                if ((prevV.equals("a") || prevV.equals("ɑ")) && m.contains(SUKUN)) {
                    if (DIALECT) { out.set(out.size()-1, c == 'ي' ? "eː" : "oː"); i++; continue; }
                    s.add(CONS.get(c), false); i++; continue;
                }
                if (prevV.isEmpty() || VOWELS.contains(prevV)) {
                    if (!m.contains(SUKUN) && m.isEmpty() && !VOWELS.contains(prevV)) { s.add(lvLong, false); i++; continue; }
                }
            }
            if (c == '\u0000') { s.add("o", false); i++; continue; }
            if (c == 'ة') {
                if (lastInPhrase) {
                    if (DIALECT && !saudi && !out.isEmpty() && (last(out).equals("a") || last(out).equals("ɑ"))
                            && out.size() > 1 && !GUTTURAL_A.contains(out.get(out.size()-2)))
                        out.set(out.size()-1, "e");
                    i++; continue;
                }
            }
            String cons;
            if (c == 'ة') cons = "t";
            else if (c == 'ق' && qAsG) cons = "ɡ";
            else if (c == 'ق' && qAsHamza) cons = "ʔ";
            else if (DIALECT && !saudi && c == 'ج') cons = "ʒ";
            else if (DIALECT && !saudi && "ثذظ".indexOf(c) >= 0) cons = Map.of('ث',"s",'ذ',"z",'ظ',"zˤ").get(c);
            else cons = CONS.get(c);
            if (cons == null) { i++; continue; }
            s.add(cons, false);
            if ("أإ".indexOf(c) >= 0 && !hasAny(m, SHORT, TANWEEN, Set.of(SUKUN)) && nxtL != null && "اوي".indexOf(nxtL.c) < 0) {
                m = new HashSet<>(m); m.add(c == 'إ' ? KASRA : FATHA); L.get(i).marks = m;
            }
            if (m.contains(SHADDA)) s.add(cons, false);
            if (m.contains(DAGGER)) s.add("aː", false);
            Character tv = null; for (char x : TANWEEN) if (m.contains(x)) { tv = x; break; }
            Character sv = null; for (char x : SHORT) if (m.contains(x)) { sv = x; break; }
            if (tv != null) {
                String v = TANV.get(tv);
                if (lastInPhrase) { if (v.equals("a") && c != 'ة') s.add("aː", false); }
                else { s.add(v, true); s.add("n", true); }
            } else if (sv != null) {
                String v = SHORTV.get(sv);
                if (last && lastInPhrase) { /* pausal: dropped */ } else s.add(v, last);
            }
            i++;
        }
        if (fathatanN) { s.add("a", false); s.add("n", false); }
        return s;
    }

    static boolean hasAny(Set<Character> m, Set<Character> a, Set<Character> b, Set<Character> c) {
        for (char x : m) if (a.contains(x) || b.contains(x) || c.contains(x)) return true;
        return false;
    }

    /** Back a/aː next to emphatics or after x ɣ r. */
    public static List<String> emphasis(List<String> seq) {
        List<String> out = new ArrayList<>(seq);
        for (int k = 0; k < out.size(); k++) {
            String p = out.get(k);
            if (!p.equals("a") && !p.equals("aː")) continue;
            String prev = k > 0 ? out.get(k-1) : "";
            String nxt = k+1 < out.size() ? out.get(k+1) : "";
            if (EMPHATIC.contains(prev) || BACKING.contains(prev) || EMPHATIC.contains(nxt))
                out.set(k, p.equals("a") ? "ɑ" : "ɑː");
        }
        return out;
    }

    /** Index of the stressed vowel of one word by MSA syllable weight, or -1. */
    public static int syllableStress(List<String> ph) {
        List<Integer> vidx = new ArrayList<>();
        for (int k = 0; k < ph.size(); k++) if (VOWELS.contains(ph.get(k))) vidx.add(k);
        if (vidx.isEmpty()) return -1;
        List<int[]> syl = new ArrayList<>();
        for (int j = 0; j < vidx.size(); j++) {
            int k = vidx.get(j);
            int coda = j+1 < vidx.size() ? vidx.get(j+1) - k - 2 : ph.size() - k - 1;
            coda = Math.max(coda, 0);
            boolean lng = LONG.contains(ph.get(k));
            int w = 1;
            if (!lng && coda == 0) w = 1; else if ((lng ? 1 : 0) + coda == 1) w = 2; else w = 3;
            syl.add(new int[]{k, w});
        }
        if (syl.size() == 1) return syl.get(0)[0];
        if (syl.get(syl.size()-1)[1] == 3) return syl.get(syl.size()-1)[0];
        if (syl.get(syl.size()-2)[1] >= 2 || syl.size() == 2) return syl.get(syl.size()-2)[0];
        return syl.get(syl.size()-3)[0];
    }
}
