package com.builder.htmlapp.tts;

import java.util.*;
import java.util.function.Function;

/** Text (+ a diacritizer) -> the two integer sequences the graph takes. No ONNX here. */
public final class TinyVocaPhones {
    /** Which dialect the rules and the lexicon read: the app sets this once per voice. */
    public static void setDialect(String id) { TinyVocaLexicon.SAUDI = "sa".equals(id); }

    public static final String LEVANTINE = "lv", SAUDI = "sa";

    public static final class Phones {
        public final long[] tokens, stress;
        public Phones(long[] t, long[] s) { tokens = t; stress = s; }
        public boolean sameLength() { return tokens.length == stress.length; }
        public int size() { return tokens.length; }
    }

    static final String BOS = "<bos>", EOS = "<eos>", SP = "<sp>";
    static final Set<String> PUNCT = Set.of(",", ".", "?", "!", ";", ":", "…");
    static final Map<String,String> PUNCT_MAP = Map.of("،", ",", "؛", ";", "؟", "?");
    static final Set<String> PHONES = new HashSet<>();

    public static void init(TinyVocaSymbols table, List<String> symbols) {
        PHONES.clear();
        for (String s : symbols) if (!s.startsWith("<") && !PUNCT.contains(s)) PHONES.add(s);
    }

    public static Phones of(String text, TinyVocaSymbols table, List<String> symbols, Function<String,String> dia) {
        init(table, symbols);
        List<String[]> parts = TinyVocaText.splitPhrases(text);
        List<String> sym = new ArrayList<>(); List<Integer> st = new ArrayList<>();
        sym.add(BOS); st.add(0);
        for (String[] part : parts) {
            String d = dia == null ? part[0] : dia.apply(part[0]);
            List<TinyVocaFrontend.Tok> toks = TinyVocaFrontend.phonemize(part[0], List.of(d == null || d.isEmpty() ? part[0] : d));
            int lastWord = Integer.MIN_VALUE;
            for (TinyVocaFrontend.Tok t : toks) {
                if (t.word < 0) continue;
                if (t.word != lastWord) {
                    String prev = sym.get(sym.size() - 1);
                    if (!prev.equals(BOS) && !PUNCT.contains(prev)) { sym.add(SP); st.add(0); }
                    lastWord = t.word;
                }
                if (PHONES.contains(t.p)) { sym.add(t.p); st.add(t.stress); }
                else { sym.add("<unk>"); st.add(t.stress); }
            }
            String punct = part[1];
            if (!punct.isEmpty() && !sym.get(sym.size() - 1).equals(BOS) && !PUNCT.contains(sym.get(sym.size() - 1))) {
                sym.add(PUNCT.contains(punct) ? punct : PUNCT_MAP.getOrDefault(punct, ",")); st.add(0);
            }
        }
        sym.add(EOS); st.add(0);
        long[] tokens = new long[sym.size()], stress = new long[sym.size()];
        for (int i = 0; i < tokens.length; i++) { tokens[i] = table.id(sym.get(i)); stress[i] = st.get(i); }
        return new Phones(tokens, stress);
    }
}
