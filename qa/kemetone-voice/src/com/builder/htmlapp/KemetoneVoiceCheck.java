/* Desktop checks for native-tts/KemetoneVoice.java: the token mapping, the style rows and the
 * 510-token chunking. These are the parts that make the voice say the right sounds; a wrong map
 * does not crash, it just speaks nonsense, so it is checked against the reference run.
 *
 *   qa/kemetone-voice/run.sh <config.json> <voice.npy>
 */
package com.builder.htmlapp;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;

public final class KemetoneVoiceCheck {

    private static int failures = 0;

    private static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS: " : "FAIL: ") + what);
        if (!ok) { failures++; }
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.out.println("usage: KemetoneVoiceCheck <config.json> <voice.npy>");
            System.exit(2);
        }
        String config = new String(Files.readAllBytes(Paths.get(args[0])), "UTF-8");
        Map<String, Integer> vocab = KemetoneVoice.vocabFromConfig(config);
        check(vocab.size() == 178, "الـvocab فيه 178 رمز: " + vocab.size());
        check(vocab.containsKey("ɡ") && vocab.get("ɡ") == 92, "الـɡ عندها id 92 زي config.json: " + vocab.get("ɡ"));
        check(vocab.containsKey("ʔ") && vocab.get("ʔ") == 148, "الـʔ عندها id 148");
        check(vocab.containsKey("ʤ") && vocab.get("ʤ") == 82, "الـʤ عندها id 82 (مش dʒ)");

        /* A corrupt config must fail loudly, not yield an empty vocabulary: an empty map means every
           symbol is dropped and the model hums. */
        boolean threw = false;
        try { KemetoneVoice.vocabFromConfig("{not json"); }
        catch (IllegalArgumentException e) { threw = true; }
        check(threw, "config بايظ بيرمي IllegalArgumentException مش بيرجّع vocab فاضي");

        /* The reference run of the model's own sample produced 361 tokens for this phoneme string. */
        String ipa = "ʔimbˈaːriħ rˈuːħt wˈast albˈalad mˈaʕ sˈaːħbiː wˌiaːtfˈarraɡnˌaː ʕˈalaː almˈaħallˌaːt alʔadˈiːmat";
        int[] ids = KemetoneVoice.tokenIds(ipa, vocab);
        check(ids.length == 99, "عدد التوكنز 99 زي التشغيل المرجعي (المسافات بتتحسب توكن id 16): " + ids.length);
        check(ids[0] == 0 && ids[ids.length - 1] == 0, "البداية والنهاية id 0");
        check(KemetoneVoice.unknownSymbols(ipa, vocab) == 0, "مفيش رمز مش معروف في النص المرجعي");

        /* A symbol outside the inventory is dropped, not mapped to something else. */
        int[] withUnknown = KemetoneVoice.tokenIds("ɡa\u0301", vocab);
        check(withUnknown.length == 4, "الرمز الغريب بيتشال ومابيتحوّلش (ɡ + a + padding): " + withUnknown.length);

        /* Chunking never exceeds the window, and never cuts a word. */
        StringBuilder longIpa = new StringBuilder();
        for (int i = 0; i < 200; i++) { longIpa.append("kalˈaːm "); }
        List<String> chunks = KemetoneVoice.chunk(longIpa.toString(), KemetoneVoice.CONTEXT);
        check(chunks.size() > 1, "النص الطويل بيتقسّم: " + chunks.size());
        boolean fits = true;
        for (String c : chunks) { if (c.length() + 2 > KemetoneVoice.CONTEXT) { fits = false; } }
        check(fits, "كل جزء جوه نافذة 510");
        boolean wholeWords = true;
        for (String c : chunks) {
            for (String w : c.split(" ")) { if (!w.equals("kalˈaːm")) { wholeWords = false; } }
        }
        check(wholeWords, "التقسيم على حدود الكلمات");
        check(KemetoneVoice.chunk("", KemetoneVoice.CONTEXT).isEmpty(), "نص فاضي = مفيش أجزاء");

        /* voice.npy: 510 rows of 256 floats, and the row the reference run used. */
        byte[] npy = Files.readAllBytes(Paths.get(args[1]));
        float[][] voice = KemetoneVoice.parseNpy(npy);
        check(voice != null, "voice.npy اتفك");
        if (voice != null) {
            check(voice.length == 510, "عدد صفوف الستايل 510: " + voice.length);
            check(voice[0].length == 256, "كل صف 256 float: " + voice[0].length);
            float[] row = KemetoneVoice.styleRow(voice, ipa.length());
            check(row != null && row.length == 256, "الصف المختار للنص المرجعي موجود");
            float first = row == null ? 0f : row[0];
            check(Math.abs(first) > 1e-6, "الصف فيه قيم مش أصفار: " + first);
            check(KemetoneVoice.styleRow(voice, 0) != null, "نص بطول صفر مابيكسرش الاختيار");
            check(KemetoneVoice.styleRow(voice, 100000) != null, "طول أكبر من 510 مابيكسرش الاختيار");
        }
        check(KemetoneVoice.parseNpy(new byte[] {1, 2, 3}) == null, "ملف مش npy بيترفض");

        if (failures > 0) {
            System.out.println("FAILURES: " + failures);
            System.exit(1);
        }
        System.out.println("ALL OK");
    }
}
