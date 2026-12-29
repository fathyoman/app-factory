package com.nova.egyptian.tts;

/**
 * Digits and dates to spoken Egyptian Arabic, before the text reaches the TTS front-end.
 *
 * <p>The KemeTone model card says it plainly: Latin script, digits and code-switched English are
 * not handled — numbers must be words before synthesis. espeak would otherwise read "2026" as
 * digits (or skip them), and the G2P drops Latin runs entirely, so a sentence full of numbers
 * comes out with holes.
 *
 * <p>Colloquial Cairene forms on purpose (مية، اتنين، خمستاشر، ألفين) — the voice is Cairene, and
 * reading "مية" as "مئة" would sound like the news.
 *
 * <p>Pure Java, no Android types: checked on a plain JVM in {@code qa/kemetone-numbers/run.sh}.
 */
public final class KemetoneNumbers {

    private KemetoneNumbers() { }

    private static final String[] ONES = {
            "صفر", "واحد", "اتنين", "تلاتة", "أربعة", "خمسة", "ستة", "سبعة", "تمانية", "تسعة",
            "عشرة", "حداشر", "اتناشر", "تلطاشر", "أربعتاشر", "خمستاشر", "ستاشر", "سبعتاشر",
            "تمنتاشر", "تسعتاشر"
    };
    private static final String[] TENS = {
            "", "", "عشرين", "تلاتين", "أربعين", "خمسين", "ستين", "سبعين", "تمانين", "تسعين"
    };
    /* The form a counted noun takes in Cairene: تلات آلاف، مش تلاتة آلاف. */
    private static final String[] SHORT_ONES = {
            "", "", "", "تلات", "أربع", "خمس", "ست", "سبع", "تمان", "تسع", "عشر"
    };
    private static final String[] HUNDREDS = {
            "", "مية", "ميتين", "تلتمية", "أربعمية", "خمسمية", "ستمية", "سبعمية", "تمنمية", "تسعمية"
    };

    /** Convert every number in the text to words. Leaves everything else alone. */
    public static String normalize(String text) {
        if (text == null || text.isEmpty()) { return ""; }
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (isDigit(c)) {
                int start = i;
                while (i < text.length() && (isDigit(text.charAt(i)) || text.charAt(i) == ','
                        || text.charAt(i) == '.' || text.charAt(i) == '\u066B'
                        || text.charAt(i) == '\u066C')) {
                    /* a '.' or ',' only belongs to the number when a digit follows it */
                    if ((text.charAt(i) == '.' || text.charAt(i) == ',')
                            && (i + 1 >= text.length() || !isDigit(text.charAt(i + 1)))) {
                        break;
                    }
                    i++;
                }
                String raw = text.substring(start, i);
                boolean percent = i < text.length() && (text.charAt(i) == '%' || text.charAt(i) == '\u066A');
                out.append(spoken(raw));
                if (percent) {
                    out.append(" في المية");
                    i++;
                }
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    /** One number, already isolated, to words. */
    public static String spoken(String raw) {
        if (raw == null) { return ""; }
        String s = raw.trim().replace(",", "").replace("\u066C", "").replace("\u066B", ".");
        if (s.isEmpty()) { return ""; }
        boolean negative = s.startsWith("-");
        if (negative) { s = s.substring(1); }

        String intPart = s;
        String fracPart = "";
        int dot = s.indexOf('.');
        if (dot >= 0) {
            intPart = s.substring(0, dot);
            fracPart = s.substring(dot + 1);
        }
        StringBuilder out = new StringBuilder();
        if (negative) { out.append("سالب "); }
        if (intPart.isEmpty()) { intPart = "0"; }
        /* Leading zeros are read digit by digit: 052 is "صفر خمسة اتنين", not "اتنين وخمسين". */
        if (intPart.length() > 1 && intPart.charAt(0) == '0') {
            for (int i = 0; i < intPart.length(); i++) {
                if (i > 0) { out.append(' '); }
                out.append(ONES[digit(intPart.charAt(i))]);
            }
        } else {
            long v;
            try {
                v = Long.parseLong(intPart);
            } catch (NumberFormatException e) {
                return raw;
            }
            out.append(underBillion(v));
        }
        if (!fracPart.isEmpty()) {
            out.append(" فاصلة");
            for (int i = 0; i < fracPart.length(); i++) {
                out.append(' ').append(ONES[digit(fracPart.charAt(i))]);
            }
        }
        return out.toString();
    }

    private static String underBillion(long v) {
        if (v == 0) { return ONES[0]; }
        StringBuilder out = new StringBuilder();
        long millions = v / 1000000L;
        long thousands = (v / 1000L) % 1000L;
        long rest = v % 1000L;
        if (millions > 0) {
            out.append(millions == 1 ? "مليون" : millions == 2 ? "مليونين" : under1000(millions) + " مليون");
        }
        if (thousands > 0) {
            if (out.length() > 0) { out.append(" و"); }
            /* 3–10 take the short form with the plural (تلات آلاف), 11 and up take the singular
               (اتناشر ألف، خمسمية ألف) — that is how the numbers are actually said in Cairo. */
            out.append(thousands == 1 ? "ألف"
                    : thousands == 2 ? "ألفين"
                    : thousands <= 10 ? SHORT_ONES[(int) thousands] + " آلاف"
                    : under1000(thousands) + " ألف");
        }
        if (rest > 0) {
            if (out.length() > 0) { out.append(" و"); }
            out.append(under1000(rest));
        }
        return out.toString();
    }

    private static String under1000(long v) {
        StringBuilder out = new StringBuilder();
        int h = (int) (v / 100);
        int r = (int) (v % 100);
        if (h > 0) { out.append(HUNDREDS[h]); }
        if (r > 0) {
            if (out.length() > 0) { out.append(" و"); }
            out.append(under100(r));
        }
        return out.toString();
    }

    private static String under100(int v) {
        if (v < 20) { return ONES[v]; }
        int t = v / 10;
        int u = v % 10;
        if (u == 0) { return TENS[t]; }
        return ONES[u] + " و" + TENS[t];
    }

    private static boolean isDigit(char c) {
        return (c >= '0' && c <= '9') || (c >= '\u0660' && c <= '\u0669') || (c >= '\u06F0' && c <= '\u06F9');
    }

    private static int digit(char c) {
        if (c >= '0' && c <= '9') { return c - '0'; }
        if (c >= '\u0660' && c <= '\u0669') { return c - '\u0660'; }
        return c - '\u06F0';
    }
}
