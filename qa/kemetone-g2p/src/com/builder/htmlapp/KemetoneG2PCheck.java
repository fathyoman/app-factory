/* Desktop checks for native-tts/KemetoneG2P.java — no phone, no Android SDK, no espeak:
 * the phonemiser is injected, and the strings it returns are the ones espeak-ng actually emitted
 * on the espeak-ng-data Nova ships (captured with espeak_TextToPhonemes on that data), keyed by
 * the word's letter skeleton so a missing final haraka cannot hide an entry.
 *
 * The rule this file exists for: a sentence with ج and ق must come out with ɡ and ʔ. If the
 * affricate is not unified (dʒ -> ʤ) the ج rule silently does nothing and the voice is MSA
 * while still sounding "working".
 *
 *   qa/kemetone-g2p/run.sh
 */
package com.builder.htmlapp;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class KemetoneG2PCheck {

    private static int failures = 0;

    private static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS: " : "FAIL: ") + what);
        if (!ok) { failures++; }
    }

    /** Fake espeak: the real IPA per word, looked up by skeleton. */
    private static KemetoneG2P g2p(final Map<String, String> bySkeleton) {
        return new KemetoneG2P(new KemetoneG2P.Phonemizer() {
            public String phonemize(String text) throws Exception {
                StringBuilder out = new StringBuilder();
                for (String w : text.trim().split("\\s+")) {
                    if (w.isEmpty()) { continue; }
                    String ipa = bySkeleton.get(KemetoneG2P.skeleton(w));
                    if (ipa == null) { ipa = "?"; }
                    if (out.length() > 0) { out.append(' '); }
                    out.append(ipa);
                }
                return out.toString();
            }
        });
    }

    private static Map<String, String> map(String... kv) {
        Map<String, String> m = new HashMap<String, String>();
        for (int i = 0; i + 1 < kv.length; i += 2) { m.put(kv[i], kv[i + 1]); }
        return m;
    }

    public static void main(String[] args) throws Exception {
        Map<String, String> real = map(
                "جميل", "dʒˈamiːl",
                "قال", "qˈaːla",
                "ثلاثه", "θˈalaːθt",
                "ذهب", "ðˈahab",
                "ظلم", "ðˈalam",
                "اقتصاد", "ʔiqtiˈsˤaːd",
                "رجل", "radʒˈul",
                "باب", "ʔalbˈaːb",
                "دار", "d̪ˈaːr");

        /* ---- the sentence the rule exists for: ج -> ɡ and ق -> ʔ ---- */
        KemetoneG2P g = g2p(real);
        String out = g.phonemize("جَمِيل قَالَ");
        check(out.contains("ɡ"), "ج طلعت ɡ: " + out);
        check(out.contains("ʔ"), "ق طلعت ʔ: " + out);
        check(!out.contains("dʒ") && !out.contains("ʤ"), "مفيش dʒ ولا ʤ في المخرج: " + out);
        check(!out.contains("q"), "مفيش q في الجملة دي: " + out);

        /* ---- affricate unification is the step that makes the ج rule fire ---- */
        check(KemetoneG2P.unifyAffricate("dʒˈamiːl").equals("ʤˈamiːl"), "dʒ بتتوحد لـʤ");
        check(KemetoneG2P.unifyAffricate("d͡ʒˈamiːl").equals("ʤˈamiːl"), "d͡ʒ (بالتای) بتتوحد لـʤ كمان");

        /* ---- the rest of the Cairene rules ---- */
        out = g.phonemize("ثَلاثة");
        check(out.equals("tˈalaːtt"), "ث -> t (الاتنين): " + out);
        out = g.phonemize("ذَهَبَ");
        check(out.equals("zˈahab"), "ذ -> z: " + out);
        out = g.phonemize("ظَلَمَ");
        check(out.equals("zˈalam"), "ظ -> z (بعد شيل علامة التفخيم): " + out);

        /* ---- exception lexicon: اقتصاد keeps its q ---- */
        check(g.phonemize("اقْتِصَاد").contains("ʔ"), "من غير الليكسيكون: ق -> ʔ");
        KemetoneG2P withLex = g2p(real);
        withLex.addLexicon("ق", "# words taking the exception reading\nاقتصاد\tq\n");
        check(withLex.phonemize("اقْتِصَاد").contains("q"), "بالليكسيكون: اقتصاد بتحافظ على q");

        /* ---- proclitic-tolerant lookup: والاقتصاد hits اقتصاد ---- */
        KemetoneG2P pro = g2p(map("والاقتصاد", "walʔiqtiˈsˤaːd"));
        pro.addLexicon("ق", "اقتصاد\n");
        check(pro.phonemize("والاقْتِصَاد").contains("q"), "البحث بيتخطى «وال» ويلاقي اقتصاد");

        /* ---- i'rab, tatweel, Latin, dental bridge ---- */
        check(g.phonemize("رَجُلٌ").equals("raɡˈul"), "رَجُلٌ اتشال منها الإعراب وطلع ɡ: " + g.phonemize("رَجُلٌ"));
        check(KemetoneG2P.stripIrab("رَجُلٌ").equals("رَجُل"), "stripIrab: رَجُلٌ -> رَجُل");
        check(KemetoneG2P.stripIrab("مِنْ").equals("مِنْ"), "السكون في الآخر بيفضل");
        check(KemetoneG2P.normalizeText("الـبَاب").equals("البَاب"), "التطويل بيتشال");
        check(KemetoneG2P.normalizeText("hello جَمِيل").equals("جَمِيل"), "اللاتيني بيتشال");
        check(KemetoneG2P.normalizeText("قال [1] كلام").equals("قال كلام"), "الإحالات [1] بتتشال");
        check(g.phonemize("د̪ار").equals("dˈaːr"), "علامة الجسر السني بتتشال: " + g.phonemize("د̪ار"));

        /* ---- mark order: haraka before shadda would silently drop the vowel ---- */
        String wrongOrder = "\u0627\u0644\u0634\u064E\u0651\u0645\u0652\u0633"; // fatha BEFORE shadda
        String canonical = "\u0627\u0644\u0634\u0651\u064E\u0645\u0652\u0633";   // shadda BEFORE fatha
        check(KemetoneG2P.normalizeMarks(wrongOrder).equals(canonical),
                "shadda/haraka order is canonicalised: " + KemetoneG2P.normalizeMarks(wrongOrder));

        final String[] seen = new String[1];
        KemetoneG2P markedG2p = new KemetoneG2P(new KemetoneG2P.Phonemizer() {
            public String phonemize(String text) { seen[0] = text; return "dah"; }
        });
        markedG2p.phonemizeMarked("دَهَ");
        check("دَهَ".equals(seen[0]), "التشكيل المصري الصريح ما بيتشالش قبل eSpeak");
        markedG2p.phonemize("دَهَ");
        check("دَه".equals(seen[0]), "المسار القديم لسه بيشيل إعراب آخر الكلمة");

        /* ---- counters say what fired, not that it did ---- */
        KemetoneG2P counting = g2p(real);
        counting.phonemize("جَمِيل قَالَ");
        check(counting.rules.containsKey("ج>ɡ") && counting.rules.containsKey("ق>ʔ"),
                "العدادات سجلت القاعدتين: " + counting.stats());

        /* ---- Cairene vowel marks are applied from a reviewed offline lexicon ---- */
        String egyptian = KemetoneArabicTashkeel.applyEgyptian(
                "إزيك يا نوفا، عاملة إيه النهارده؟ افتحيلي التطبيق ده، واستني لحد ما يشتغل.");
        check(egyptian.contains("إِزَّيَّكْ") && egyptian.contains("النَّهارْدَه"),
                "الكلمات المصرية المعروفة بتاخد تشكيلها: " + egyptian);
        check(egyptian.contains("اِفْتَحِيلي") && egyptian.contains("يِشْتَغِل"),
                "الأفعال المصرية بتاخد الحركات المناسبة: " + egyptian);
        check(egyptian.contains("،") && egyptian.contains("؟"),
                "التشكيل بيحافظ على علامات الوقف");
        check(KemetoneArabicTashkeel.applyEgyptian("والسوق") .equals("والسُّوق"),
                "قاعدة الواو بتضيف تشكيل للكلمة المركبة لما أصلها معروف");
        check(KemetoneArabicTashkeel.applyEgyptian("قشطبيط مستوخ").equals("قشطبيط مستوخ"),
                "الكلمة غير الموجودة في القاموس بتفضل زي ما هي بدل تخمين تشكيل غلط");

        /* ---- the lexicon is big enough that espeak stops guessing ----
         * الحجم لوحده مش دليل، بس المعجم الصغير كان السبب الحقيقي ورا النطق «المقبول»:
         * الكلمة اللي مش في المعجم بتعدي زي ما هي، فالمحرك يخمّن حركاتها. */
        check(KemetoneArabicTashkeel.size() >= 5000,
                "المعجم فيه " + KemetoneArabicTashkeel.size() + " مدخل (المطلوب ٥٠٠٠ على الأقل)");

        String[] sample = {"دلوقتي", "خد", "هات", "مفيش", "برضه", "كمان", "لسه", "إمبارح",
                "بكرة", "الشاحن", "المطبخ", "الفلوس", "الجيران", "الشغل", "المستشفى",
                "العربية", "الأتوبيس", "المدرسة", "عايز", "إزاي"};
        int markedSample = 0;
        StringBuilder unmarked = new StringBuilder();
        for (String word : sample) {
            String shown = KemetoneArabicTashkeel.applyEgyptian(word);
            if (!shown.equals(word) && shown.length() > word.length()) { markedSample++; }
            else { unmarked.append(' ').append(word); }
        }
        check(markedSample == sample.length,
                "عينة ٢٠ كلمة شائعة رجعت مشكّلة: " + markedSample + "/" + sample.length + unmarked);
        check("إِزَّيَّكْ".equals(KemetoneArabicTashkeel.applyEgyptian("إزيك")),
                "إزيك اتشكلت بالحركات المصرية الصح");
        check("دِلْوَقْتي".equals(KemetoneArabicTashkeel.applyEgyptian("دلوقتي")),
                "دلوقتي اتشكلت بالحركات المصرية الصح");
        check("الْفُلُوس".equals(KemetoneArabicTashkeel.applyEgyptian("الفلوس")),
                "الفلوس جابت ال التعريف بالحركة الصح");

        /* ---- every reviewed entry really loaded, and its letters match its marks ---- */
        if (args.length > 0) {
            File source = new File(args[0], "native-tts/KemetoneArabicTashkeel.java");
            int puts = 0;
            int wrongLetters = 0;
            String firstWrong = "";
            Pattern put = Pattern.compile("put\\(\"([^\"]+)\", \"([^\"]+)\"\\);");
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(new FileInputStream(source), "UTF-8"))) {
                String line;
                while ((line = r.readLine()) != null) {
                    Matcher m = put.matcher(line.trim());
                    if (!m.matches()) { continue; }
                    puts++;
                    if (!KemetoneArabicTashkeel.skeleton(m.group(1))
                            .equals(KemetoneArabicTashkeel.skeleton(m.group(2)))) {
                        if (wrongLetters == 0) { firstWrong = m.group(1) + " / " + m.group(2); }
                        wrongLetters++;
                    }
                }
            } catch (Exception e) {
                check(false, "مش قادر يقرا ملف المعجم: " + e);
            }
            check(puts > 0 && puts == KemetoneArabicTashkeel.size(),
                    "كل المداخل في الملف اتحملت في الخريطة: " + puts + " في الملف، "
                            + KemetoneArabicTashkeel.size() + " في الخريطة");
            check(wrongLetters == 0,
                    "حروف كل مدخل مطابقة لمشكّله (" + wrongLetters + " غلط"
                            + (firstWrong.isEmpty() ? "" : ": " + firstWrong) + ")");
        } else {
            System.out.println("SKIP: عدد المداخل في الملف اتخطى — مفيش مسار ريبو");
        }

        /* ---- sentence boundaries and punctuation pauses ---- */
        java.util.List<KemetoneSpeechText.Segment> segments =
                KemetoneSpeechText.split("إزيك يا نوفا، عاملة إيه؟ افتحيلي التطبيق.");
        check(segments.size() == 3, "التقسيم حافظ على الجمل الثلاث: " + segments.size());
        check(segments.size() == 3 && segments.get(0).pauseMs == 140
                        && segments.get(1).pauseMs == 280,
                "الفاصلة 140ms وعلامة السؤال 280ms");
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < 25; i++) { if (i > 0) { longText.append(' '); } longText.append("كلمة"); }
        java.util.List<KemetoneSpeechText.Segment> bounded = KemetoneSpeechText.split(longText.toString());
        check(bounded.size() == 2 && bounded.get(0).pauseMs == 120,
                "النص الطويل بيتقسم عند حد 24 كلمة من غير قطع كلمة");

        if (failures > 0) {
            System.out.println("FAILURES: " + failures);
            System.exit(1);
        }
        System.out.println("ALL OK");
    }
}
