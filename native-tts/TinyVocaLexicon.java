package com.builder.htmlapp.tts;

import java.util.*;

/** Levantine dialect lexicon (234 entries), generated from tiny_voca/arabic_frontend.py LEVANT_LEXICON (Apache-2.0). */
public final class TinyVocaLexicon {
    static final Map<String,String> M = new HashMap<>();
    static final Map<Character,String> PREFIX = new HashMap<>();
    static {
        PREFIX.put('و',"w"); PREFIX.put('ف',"f"); PREFIX.put('ب',"b"); PREFIX.put('ل',"l"); PREFIX.put('ك',"k");
        PREFIX.put('ع',"ʕ");
        M.put("شو","ʃ uː");
        M.put("شوي","ʃ w a j j");
        M.put("شوية","ʃ w a j j e");
        M.put("شي","ʃ i");
        M.put("اشي","ʔ i ʃ i");
        M.put("إشي","ʔ i ʃ i");
        M.put("هيك","h eː k");
        M.put("هيكي","h eː k i");
        M.put("هلق","h a l l a ʔ");
        M.put("هلّق","h a l l a ʔ");
        M.put("هلأ","h a l l a ʔ");
        M.put("هسا","h a s s a");
        M.put("هسع","h a s s a ʕ");
        M.put("هلا","h a l a");
        M.put("بدي","b e d d i");
        M.put("بدّي","b e d d i");
        M.put("بدك","b e d d a k");
        M.put("بدّك","b e d d a k");
        M.put("بده","b e d d o");
        M.put("بدو","b e d d o");
        M.put("بدها","b e d d a");
        M.put("بدنا","b e d d n a");
        M.put("بدكن","b e d d k o n");
        M.put("بدكم","b e d d k o n");
        M.put("بدهم","b e d d h o n");
        M.put("بدهن","b e d d h o n");
        M.put("منيح","m n iː ħ");
        M.put("منيحة","m n iː ħ a");
        M.put("منحين","m n iː ħ iː n");
        M.put("منيحين","m n iː ħ iː n");
        M.put("كتير","k t iː r");
        M.put("كتيرة","k t iː r e");
        M.put("كتار","k t aː r");
        M.put("هون","h oː n");
        M.put("هونيك","h oː n iː k");
        M.put("لهون","l a h oː n");
        M.put("ليش","l eː ʃ");
        M.put("وين","w eː n");
        M.put("لوين","l a w eː n");
        M.put("منين","m n eː n");
        M.put("إمتى","ʔ e m t a");
        M.put("امتى","ʔ e m t a");
        M.put("أيمتى","ʔ eː m t a");
        M.put("ايمتى","ʔ eː m t a");
        M.put("إيمتى","ʔ eː m t a");
        M.put("متى","ʔ e m t a");
        M.put("كيف","k eː f");
        M.put("كيفك","k eː f a k");
        M.put("كيفكن","k eː f k o n");
        M.put("كيفكم","k eː f k o n");
        M.put("قديش","ʔ a d d eː ʃ");
        M.put("أديش","ʔ a d d eː ʃ");
        M.put("اديش","ʔ a d d eː ʃ");
        M.put("رح","r a ħ");
        M.put("راح","r aː ħ");
        M.put("عم","ʕ a m");
        M.put("تبع","t a b a ʕ");
        M.put("تبعي","t a b a ʕ i");
        M.put("تبعك","t a b a ʕ a k");
        M.put("تبعو","t a b a ʕ o");
        M.put("تبعه","t a b a ʕ o");
        M.put("تبعها","t a b a ʕ a");
        M.put("تبعنا","t a b a ʕ n a");
        M.put("تبعكن","t a b a ʕ k o n");
        M.put("تبعكم","t a b a ʕ k o n");
        M.put("تبعهم","t a b a ʕ h o n");
        M.put("تبعهن","t a b a ʕ h o n");
        M.put("تبعون","t a b a ʕ o n");
        M.put("تاعت","t aː ʕ e t");
        M.put("تاع","t aː ʕ");
        M.put("زلمة","z a l a m e");
        M.put("مرا","m a r a");
        M.put("مرتي","m a r t i");
        M.put("هاد","h aː d");
        M.put("هادا","h aː d a");
        M.put("هادي","h aː d i");
        M.put("هاي","h a j");
        M.put("هدول","h a d oː l");
        M.put("هدا","h a d a");
        M.put("هيدا","h eː d a");
        M.put("هيدي","h eː d i");
        M.put("هيدول","h a j d oː l");
        M.put("هودي","h oː d i");
        M.put("هداك","h a d aː k");
        M.put("هديك","h a d iː k");
        M.put("هالشي","h a l ʃ i");
        M.put("هالقد","h a l ʔ a d d");
        M.put("هذا","h aː d a");
        M.put("هذه","h aː d i");
        M.put("ذلك","z aː l i k");
        M.put("بكرا","b u k r a");
        M.put("بكرة","b u k r a");
        M.put("مبارح","m b aː r e ħ");
        M.put("امبارح","ʔ i m b aː r e ħ");
        M.put("إمبارح","ʔ i m b aː r e ħ");
        M.put("لسا","l e s s a");
        M.put("لسّا","l e s s a");
        M.put("لسه","l e s s a");
        M.put("مشان","m ʃ aː n");
        M.put("منشان","m e n ʃ aː n");
        M.put("لأنو","l a ʔ a n n o");
        M.put("لانو","l a ʔ a n n o");
        M.put("لإنو","l a ʔ e n n o");
        M.put("انو","ʔ e n n o");
        M.put("إنو","ʔ e n n o");
        M.put("أنو","ʔ e n n o");
        M.put("بلش","b a l l a ʃ");
        M.put("بلّش","b a l l a ʃ");
        M.put("بلشنا","b a l l a ʃ n a");
        M.put("خلص","x a l a sˤ");
        M.put("خلصنا","x a l a sˤ n a");
        M.put("خلاص","x a l aː sˤ");
        M.put("يلا","j a l l a");
        M.put("يلّا","j a l l a");
        M.put("طيب","tˤ a j j e b");
        M.put("بس","b a s s");
        M.put("عنجد","ʕ a n ʒ a d d");
        M.put("كمان","k a m aː n");
        M.put("اللي","e l l i");
        M.put("يعني","j a ʕ n i");
        M.put("مش","m e ʃ");
        M.put("مو","m uː");
        M.put("ما","m aː");
        M.put("حدا","ħ a d a");
        M.put("حدن","ħ a d a n");
        M.put("تلاتة","t l aː t e");
        M.put("تلات","t l aː t");
        M.put("تلاتين","t l aː t iː n");
        M.put("تنين","t n eː n");
        M.put("اتنين","ʔ e t n eː n");
        M.put("تمانية","t m aː n j e");
        M.put("تمان","t m aː n");
        M.put("ثلاثة","t l aː t e");
        M.put("ثلاث","t l aː t");
        M.put("اثنين","ʔ e t n eː n");
        M.put("ثمانية","t m aː n j e");
        M.put("ثاني","t aː n i");
        M.put("تاني","t aː n i");
        M.put("تانية","t aː n j e");
        M.put("فيني","f iː n i");
        M.put("فيك","f iː k");
        M.put("فيه","f iː");
        M.put("في","f i");
        M.put("فينا","f iː n a");
        M.put("فيكن","f iː k o n");
        M.put("فيهن","f iː h o n");
        M.put("عندي","ʕ e n d i");
        M.put("عندك","ʕ e n d a k");
        M.put("عنده","ʕ a n d o");
        M.put("عندو","ʕ a n d o");
        M.put("عندها","ʕ a n d a");
        M.put("عنا","ʕ e n n a");
        M.put("عندنا","ʕ e n n a");
        M.put("عندكن","ʕ a n d k o n");
        M.put("معي","m a ʕ i");
        M.put("معك","m a ʕ a k");
        M.put("معو","m a ʕ o");
        M.put("معه","m a ʕ o");
        M.put("معها","m a ʕ a");
        M.put("معنا","m a ʕ n a");
        M.put("معكن","m a ʕ k o n");
        M.put("إلي","ʔ e l i");
        M.put("الي","ʔ e l i");
        M.put("إلك","ʔ e l a k");
        M.put("الك","ʔ e l a k");
        M.put("إلو","ʔ e l o");
        M.put("إلها","ʔ e l a");
        M.put("إلنا","ʔ e l n a");
        M.put("قلي","ʔ e l l i");
        M.put("قلّي","ʔ e l l i");
        M.put("قلتلك","ʔ e l t e l l a k");
        M.put("قلت","ʔ e l t");
        M.put("قال","ʔ aː l");
        M.put("قالت","ʔ aː l e t");
        M.put("قالوا","ʔ aː l u");
        M.put("بقول","b ʔ uː l");
        M.put("بتقول","b t ʔ uː l");
        M.put("منقول","m n ʔ uː l");
        M.put("يقول","j ʔ uː l");
        M.put("تقول","t ʔ uː l");
        M.put("قول","ʔ uː l");
        M.put("شفت","ʃ e f t");
        M.put("شفنا","ʃ e f n a");
        M.put("شوف","ʃ uː f");
        M.put("بشوف","b ʃ uː f");
        M.put("بتشوف","b t ʃ uː f");
        M.put("منشوف","m n ʃ uː f");
        M.put("بعرف","b a ʕ r e f");
        M.put("بتعرف","b t a ʕ r e f");
        M.put("منعرف","m n a ʕ r e f");
        M.put("بحكي","b e ħ k i");
        M.put("بتحكي","b t e ħ k i");
        M.put("منحكي","m n e ħ k i");
        M.put("حكي","ħ a k i");
        M.put("حكينا","ħ a k eː n a");
        M.put("حكيت","ħ a k eː t");
        M.put("ليك","l iː k");
        M.put("أكيد","ʔ a k iː d");
        M.put("اكيد","ʔ a k iː d");
        M.put("يوم","j oː m");
        M.put("اليوم","ə l j oː m");
        M.put("بيت","b eː t");
        M.put("البيت","ə l b eː t");
        M.put("عالبيت","ʕ a l b eː t");
        M.put("ليل","l eː l");
        M.put("الليل","ə l l eː l");
        M.put("بالليل","b e l l e j l");
        M.put("عين","ʕ eː n");
        M.put("فوق","f oː ʔ");
        M.put("تحت","t a ħ t");
        M.put("الصبح","ə s sˤ e b o ħ");
        M.put("منبلش","m n b a l l e ʃ");
        M.put("خيي","x a j j i");
        M.put("يا","j a");
        M.put("نحنا","n e ħ n a");
        M.put("إحنا","ʔ e ħ n a");
        M.put("احنا","ʔ e ħ n a");
        M.put("إنتو","ʔ e n t u");
        M.put("انتو","ʔ e n t u");
        M.put("هني","h e n n e");
        M.put("هنن","h e n n e n");
        M.put("هم","h o m m e");
        M.put("وقت","w a ʔ t");
        M.put("الوقت","ə l w a ʔ t");
        M.put("تطبيق","t a tˤ b iː ʔ");
        M.put("التطبيق","ə tˤ tˤ a tˤ b iː ʔ");
        M.put("طريقة","tˤ a r iː ʔ a");
        M.put("الطريقة","ə tˤ tˤ a r iː ʔ a");
        M.put("دقيقة","d a ʔ iː ʔ a");
        M.put("دقايق","d a ʔ aː j e ʔ");
        M.put("حقيقي","ħ a ʔ iː ʔ i");
        M.put("حقيقة","ħ a ʔ iː ʔ a");
        M.put("صديق","sˤ a d iː ʔ");
        M.put("صاحبي","sˤ aː ħ b i");
    }

    static String[] get(String w) { String v = M.get(w); return v == null ? null : v.split(" "); }

    /** Levantine pronunciation of a frequent dialect word (with one prefix), or null. */
    static boolean SAUDI = false;

    static String[] of(String bare, boolean first) {
        if (SAUDI) return TinyVocaLexiconSa.of(bare, first);
        String[] seq = get(bare);
        if (seq != null) {
            if (seq.length > 0 && seq[0].equals("ə")) {            // article vowel: helping ʔe at a phrase start, dropped inside
                if (first) { String[] o = new String[seq.length + 1]; o[0] = "ʔ"; o[1] = "e";
                    System.arraycopy(seq, 1, o, 2, seq.length - 1); return o; }
                String[] o = new String[seq.length - 1];
                System.arraycopy(seq, 1, o, 0, seq.length - 1); return o;
            }
            return seq;
        }
        String[][] PRE = {{"ال",""},{"بال","b e"},{"وال","w e"},{"فال","f e"},{"عال","ʕ a"},{"كال","k e"}};
        for (String[] p : PRE) {
            String pre = p[0];
            if (bare.startsWith(pre) && bare.length() > pre.length() + 1) {
                String tail = bare.substring(pre.length());
                if (get(tail) == null) continue;
                String[] rest = of(tail, false);
                if (rest == null) continue;
                char c = bare.charAt(pre.length());
                String[] head;
                if (!p[1].isEmpty()) head = p[1].split(" ");
                else head = first ? new String[]{"ʔ","e"} : new String[]{"e"};
                String art = af_sun(c) ? String.valueOf(c) : "l";
                String[] out = new String[head.length + 1 + rest.length];
                System.arraycopy(head, 0, out, 0, head.length);
                out[head.length] = art;
                System.arraycopy(rest, 0, out, head.length + 1, rest.length);
                return out;
            }
        }
        if (bare.length() > 2 && PREFIX.containsKey(bare.charAt(0))) {
            String[] rest = of(bare.substring(1), false);
            if (rest != null) {
                boolean drop = rest.length > 0 && rest[0].equals("ʔ") && "اأإ".indexOf(bare.charAt(1)) >= 0;
                int start = drop ? 1 : 0;
                boolean needV = !(rest.length > start && Set.of("a","i","u","e","o").contains(rest[start]));
                String[] out = new String[(rest.length - start) + 1 + (needV ? 1 : 0)];
                out[0] = PREFIX.get(bare.charAt(0));
                int k = 1;
                if (needV) out[k++] = "وف".indexOf(bare.charAt(0)) >= 0 ? "a" : "e";
                System.arraycopy(rest, start, out, k, rest.length - start);
                return out;
            }
        }
        return null;
    }

    static boolean af_sun(char c) { return "تثدذرزسشصضطظلن".indexOf(c) >= 0; }

}
