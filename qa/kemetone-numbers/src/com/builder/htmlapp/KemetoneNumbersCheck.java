/* Desktop checks for native-tts/KemetoneNumbers.java: digits and dates become spoken Egyptian
 * Arabic before the text reaches the TTS front-end (the model does not read digits at all).
 *
 *   qa/kemetone-numbers/run.sh
 */
package com.builder.htmlapp;

public final class KemetoneNumbersCheck {

    private static int failures = 0;

    private static void eq(String got, String want, String what) {
        boolean ok = want.equals(got);
        System.out.println((ok ? "PASS: " : "FAIL: ") + what + (ok ? "" : " — got «" + got + "» want «" + want + "»"));
        if (!ok) { failures++; }
    }

    public static void main(String[] args) {
        eq(KemetoneNumbers.spoken("0"), "صفر", "صفر");
        eq(KemetoneNumbers.spoken("7"), "سبعة", "سبعة");
        eq(KemetoneNumbers.spoken("15"), "خمستاشر", "خمستاشر مش خمسة عشر");
        eq(KemetoneNumbers.spoken("21"), "واحد وعشرين", "واحد وعشرين");
        eq(KemetoneNumbers.spoken("100"), "مية", "مية مش مئة");
        eq(KemetoneNumbers.spoken("250"), "ميتين وخمسين", "ميتين وخمسين");
        eq(KemetoneNumbers.spoken("2026"), "ألفين وستة وعشرين", "السنة ألفين وستة وعشرين");
        eq(KemetoneNumbers.spoken("1000"), "ألف", "ألف");
        eq(KemetoneNumbers.spoken("3000"), "تلات آلاف", "تلات آلاف");
        eq(KemetoneNumbers.spoken("1,500,000"), "مليون وخمسمية ألف", "مليون وخمسمية ألف");
        eq(KemetoneNumbers.spoken("2000000"), "مليونين", "مليونين");
        eq(KemetoneNumbers.spoken("12.5"), "اتناشر فاصلة خمسة", "الفاصلة العشرية");
        eq(KemetoneNumbers.spoken("052"), "صفر خمسة اتنين", "الأصفار في الأول بتتقري رقم رقم");
        eq(KemetoneNumbers.spoken("٢٠٢٦"), "ألفين وستة وعشرين", "الأرقام الهندية كمان");
        eq(KemetoneNumbers.spoken("-3"), "سالب تلاتة", "السالب");

        eq(KemetoneNumbers.normalize("عندي 3 كتب"), "عندي تلاتة كتب", "رقم جوه جملة");
        eq(KemetoneNumbers.normalize("نسبة 50% كفاية"), "نسبة خمسين في المية كفاية", "النسبة المئوية");
        eq(KemetoneNumbers.normalize("السنة 2026"), "السنة ألفين وستة وعشرين", "السنة جوه جملة");
        eq(KemetoneNumbers.normalize("من غير أرقام"), "من غير أرقام", "نص من غير أرقام زي ما هو");
        eq(KemetoneNumbers.normalize("آخر السطر 5."), "آخر السطر خمسة.", "النقطة مش جزء من الرقم");
        eq(KemetoneNumbers.normalize(""), "", "نص فاضي");

        if (failures > 0) {
            System.out.println("FAILURES: " + failures);
            System.exit(1);
        }
        System.out.println("ALL OK");
    }
}
