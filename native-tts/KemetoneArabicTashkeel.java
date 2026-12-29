package com.builder.htmlapp;

import java.text.Normalizer;
import java.util.HashMap;
import java.util.Map;

/**
 * Small deterministic Egyptian-Arabic diacritizer for the on-device KemeTone path.
 *
 * It deliberately uses a pronunciation lexicon, not guessed MSA grammar. Known words receive
 * Cairene vowel marks; unknown words are left untouched. This avoids confidently changing names
 * or unfamiliar vocabulary into the wrong dialect. Add reviewed entries with the same test corpus.
 */
public final class KemetoneArabicTashkeel {
    private static final Map<String, String> WORDS = new HashMap<String, String>();
    static {
        put("إزيك", "إِزَّيَّكْ");
        put("يا", "يا");
        put("نوفا", "نُوفا");
        put("عاملة", "عَامْلَة");
        put("إيه", "إِيه");
        put("النهارده", "النَّهارْدَه");
        put("النهاردة", "النَّهارْدَه");
        put("افتحيلي", "اِفْتَحِيلي");
        put("التطبيق", "التَّطْبِيق");
        put("ده", "دَه");
        put("واستني", "واسْتَنِّي");
        put("استني", "اِسْتَنِّي");
        put("لحد", "لَحَدّ");
        put("ما", "ما");
        put("يشتغل", "يِشْتَغِل");
        put("أنا", "أَنا");
        put("رايح", "رَايِح");
        put("أجيب", "أَجِيب");
        put("شوية", "شُوَيَّة");
        put("حاجات", "حَاجَات");
        put("من", "مِن");
        put("السوق", "السُّوق");
        put("وراجع", "وَرَاجِع");
        put("بسرعة", "بِسُرْعَة");
        put("الجو", "الجَوّ");
        put("حر", "حَرّ");
        put("فخلينا", "فَخَلِّينا");
        put("خلينا", "خَلِّينا");
        put("نشغل", "نِشَغِّل");
        put("المروحة", "المِرْوَحَة");
        put("ونقفل", "ونِقْفِل");
        put("نقفل", "نِقْفِل");
        put("الشباك", "الشُّبَّاك");
        put("لو", "لَوْ");
        put("سمحتي", "سَمَحْتِي");
        put("فكريني", "فَكِّريني");
        put("فكّريني", "فَكِّريني");
        put("بكرة", "بُكْرَه");
        put("الساعة", "السَّاعَة");
        put("تسعة", "تِسْعَة");
        put("الصبح", "الصُّبْح");
        put("عندي", "عِنْدي");
        put("مشوار", "مِشْوار");
        put("مهم", "مُهِمّ");
        put("مش", "مِش");
        put("في", "في");
        put("على", "عَلى");
        put("كده", "كِدَه");
        put("دلوقتي", "دِلْوَقْتي");
        put("عايز", "عايِز");
        put("عاوز", "عاوِز");
        put("هقولك", "هَقولَّك");
        put("هساعدك", "هَساعِدَك");
        put("معلش", "مَعْلِش");
        put("تمام", "تَمام");
    }

    private KemetoneArabicTashkeel() { }

    private static void put(String key, String value) {
        WORDS.put(skeleton(key), value);
    }

    /** Apply reviewed Cairene word forms while preserving punctuation and whitespace. */
    public static String applyEgyptian(String input) {
        if (input == null || input.isEmpty()) { return input == null ? "" : input; }
        StringBuilder out = new StringBuilder(input.length() + 24);
        int at = 0;
        while (at < input.length()) {
            int end = at;
            while (end < input.length() && !Character.isWhitespace(input.charAt(end))) { end++; }
            String token = input.substring(at, end);
            out.append(diacritizeToken(token));
            if (end < input.length()) {
                out.append(input.charAt(end));
                end++;
            }
            at = end;
        }
        return out.toString();
    }

    private static String diacritizeToken(String token) {
        int left = 0, right = token.length();
        while (left < right && !isArabicLetter(token.charAt(left))) { left++; }
        while (right > left && !isArabicLetter(token.charAt(right - 1))
                && !isMark(token.charAt(right - 1))) { right--; }
        if (left == right) { return token; }
        String word = token.substring(left, right);
        String key = skeleton(word);
        String marked = WORDS.get(key);
        if (marked == null) {
            /* Conservative clitic rules: only attach a prefix when the remaining full word is known. */
            String[] prefixes = {"و", "ف", "ب", "ل"};
            String[] prefixMarks = {"و", "فَ", "بِ", "لِ"};
            for (int i = 0; i < prefixes.length; i++) {
                String prefix = prefixes[i];
                if (key.startsWith(prefix) && key.length() > prefix.length() + 1) {
                    String base = WORDS.get(key.substring(prefix.length()));
                    if (base != null) { marked = prefixMarks[i] + base; break; }
                }
            }
        }
        return marked == null ? token : token.substring(0, left) + marked + token.substring(right);
    }

    /** Arabic letters only, with common alef/ya/ta-marbuta variants normalised. */
    static String skeleton(String word) {
        String n = Normalizer.normalize(word, Normalizer.Form.NFC);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (isMark(c) || c == '\u0640') { continue; }
            if (c == '\u0623' || c == '\u0625' || c == '\u0622' || c == '\u0671') { c = '\u0627'; }
            if (c == '\u0649') { c = '\u064A'; }
            if (c == '\u0629') { c = '\u0647'; }
            if (isArabicLetter(c)) { b.append(c); }
        }
        return b.toString();
    }

    private static boolean isArabicLetter(char c) {
        return (c >= '\u0621' && c <= '\u064A') || (c >= '\u066E' && c <= '\u06D3');
    }

    private static boolean isMark(char c) {
        return (c >= '\u064B' && c <= '\u065F') || c == '\u0670';
    }
}
