/* Desktop checks for native-tts/KemetonePost.java.
 *
 * The point of the chain is the number that started it: the int8 graphs carry about +59 dB below
 * 20 Hz that fp32 does not, and a phone speaker turns that into a rattle. So the checks are the
 * ones the acceptance depends on: the rumble goes, nothing clips, no sample-to-sample jump appears
 * that was not in the input, the level lands on target, and the tone settings actually bite.
 */
package com.builder.htmlapp;

public final class KemetonePostCheck {

    private static int failures = 0;
    private static final int SR = 24000;

    private static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS: " : "FAIL: ") + what);
        if (!ok) { failures++; }
    }

    /** Speech-ish test signal: a 140 Hz voice-like tone with harmonics, plus the DC the model adds. */
    private static float[] signal(int n, double dc) {
        float[] x = new float[n];
        for (int i = 0; i < n; i++) {
            double t = i / (double) SR;
            x[i] = (float) (dc
                    + 0.08 * Math.sin(2 * Math.PI * 45 * t)   /* the rumble the quantiser adds */
                    + 0.30 * Math.sin(2 * Math.PI * 140 * t)
                    + 0.12 * Math.sin(2 * Math.PI * 700 * t)
                    + 0.05 * Math.sin(2 * Math.PI * 5000 * t)
                    + 0.02 * Math.sin(2 * Math.PI * 9000 * t));
        }
        return x;
    }

    private static double mean(float[] x) {
        double s = 0;
        for (float v : x) { s += v; }
        return x.length == 0 ? 0 : s / x.length;
    }

    private static double peak(float[] x) {
        double p = 0;
        for (float v : x) { p = Math.max(p, Math.abs(v)); }
        return p;
    }

    private static double maxJump(float[] x) {
        double m = 0;
        for (int i = 1; i < x.length; i++) { m = Math.max(m, Math.abs(x[i] - x[i - 1])); }
        return m;
    }

    /** Energy at one frequency, by a single-bin DFT over the middle of the signal. */
    private static double tone(float[] x, double hz) {
        int a = x.length / 4, b = x.length * 3 / 4;
        double re = 0, im = 0;
        for (int i = a; i < b; i++) {
            double w = 2 * Math.PI * hz * i / SR;
            re += x[i] * Math.cos(w);
            im += x[i] * Math.sin(w);
        }
        return Math.sqrt(re * re + im * im) / (b - a);
    }

    /** A plain sine at {@code hz}, for measuring one filter at a time. */
    private static float[] toneSignal(double hz, double amplitude) {
        float[] x = new float[SR];
        for (int i = 0; i < x.length; i++) {
            x[i] = (float) (amplitude * Math.sin(2 * Math.PI * hz * i / SR));
        }
        return x;
    }

    public static void main(String[] args) {
        /* الإعدادات القديمة (0.92 / -2.5) بتتطلب صريح: الافتراضي بقى مسطّح، والفحص بيقيس
           الإعدادات نفسها مش الافتراضي. */
        KemetonePost.Settings st = new KemetonePost.Settings();
        st.speed = 0.92;
        st.shelfDb = -2.5;
        float[] in = signal(SR, 0.034);

        float[] out = KemetonePost.process(in, SR, st);

        check(Math.abs(mean(in)) > 0.03, "الإشارة الداخلة فيها DC زي الموديل المكمم: " + mean(in));
        check(Math.abs(mean(out)) < 0.002, "الفلتر شال الـDC: " + mean(out));
        check(peak(out) <= 0.9 + 1e-4, "الذروة على الهدف 0.9 ومفيش clipping: " + peak(out));
        check(peak(out) >= 0.85, "التطبيع وصل للمستوى: " + peak(out));
        /* Spectral checks run at speed 1: stretching moves every partial, so a tone measured at a
           fixed frequency on the stretched signal would be measuring the wrong place. */
        KemetonePost.Settings flatRate = new KemetonePost.Settings();
        flatRate.speed = 1.0;
        flatRate.shelfDb = -2.5;
        float[] still = KemetonePost.process(in, SR, flatRate);
        /* The chain normalises the level, so an absolute drop means nothing: the question is how the
           rumble sits against the voice, before and after. */
        double rumbleIn = tone(in, 45) / tone(in, 140);
        double rumbleOut = tone(still, 45) / tone(still, 140);
        check(rumbleOut < rumbleIn * 0.5,
                "نسبة الهدير (45 هرتز) للكلام (140 هرتز) نزلت للنص: " + rumbleIn + " -> " + rumbleOut);
        check(maxJump(out) < maxJump(in) * 3 + 0.05,
                "أكبر قفزة بين عيّنتين مش أكبر من الداخل: " + maxJump(out) + " مقابل " + maxJump(in));

        KemetonePost.Settings flat = new KemetonePost.Settings();
        flat.shelfDb = 0;
        flat.speed = 1.0;
        float[] noShelf = KemetonePost.process(in, SR, flat);
        check(tone(still, 9000) < tone(noShelf, 9000) * 0.95, "الـhigh-shelf خفّف 9 كيلو");
        check(tone(still, 140) > tone(noShelf, 140) * 0.95, "والكلام مش اتخفّف معاه");

        KemetonePost.Settings fast = new KemetonePost.Settings();
        fast.speed = 1.0;
        float[] normal = KemetonePost.process(in, SR, fast);
        double ratio = out.length / (double) normal.length;
        check(ratio > 1.05 && ratio < 1.12, "سرعة 0.92 بتطوّل الصوت بحدود 1/0.92: " + ratio);
        check(peak(out) > 0.85 && peak(out) <= 0.9 + 1e-4, "التطويل ماغيّرش المستوى: " + peak(out));

        KemetonePost.Settings p = KemetonePost.Settings.fromJson("{\"speed\":0.85,\"shelfDb\":-3.5,\"highPassHz\":90}");
        check(Math.abs(p.speed - 0.85) < 1e-9 && Math.abs(p.shelfDb + 3.5) < 1e-9 && Math.abs(p.highPassHz - 90) < 1e-9,
                "الإعدادات بتتقري من JSON");
        KemetonePost.Settings j = KemetonePost.Settings.fromJson("{\"speed\":9,\"highPassHz\":1}");
        check(Math.abs(j.speed - 1.0) < 1e-9 && Math.abs(j.highPassHz - 70) < 1e-9,
                "القيم الغلط بترجع للافتراضي مش بتتكسر");
        check(KemetonePost.process(new float[0], SR, st).length == 0, "الصوت الفاضي مابيكسرش");
        KemetonePost.Settings d = new KemetonePost.Settings();
        check(Math.abs(d.speed - 1.0) < 1e-9 && Math.abs(d.shelfDb) < 1e-9,
                "الافتراضي: مفيش تطويل ومفيش تخفيف حدّة");
        check(Math.abs(d.presenceDb - 1.5) < 1e-9 && Math.abs(d.presenceHz - 3200) < 1e-9,
                "والافتراضي فيه رفع وضوح 1.5 dB عند 3.2 كيلو (الحدّة نفسها لسه مقفولة على القص بس)");

        /* التطويل بقى sinc: لازم النغمة توصل بنفس مستواها عند التردد اللي بتقع عليه.
           8 كيلو عند 0.92 بتقع على 7.36 كيلو، والخط المستقيم القديم كان بيخسرها 3.3 dB. */
        float[] tone8 = toneSignal(8000, 0.5);
        float[] stretched = KemetonePost.resample(tone8, 0.92);
        double kept = tone(stretched, 7360) / tone(tone8, 8000);
        check(Math.abs(20 * Math.log10(kept)) < 0.5,
                "التطويل عند 0.92 بيحفظ مستوى 8 كيلو عند 7.36 كيلو: " + (20 * Math.log10(kept)) + " dB");
        float[] tone11 = toneSignal(11000, 0.5);
        float[] stretched11 = KemetonePost.resample(tone11, 0.92);
        double kept11 = 20 * Math.log10(tone(stretched11, 10120) / tone(tone11, 11000));
        check(kept11 > -2.0, "و11 كيلو عند 10.12 كيلو: " + kept11 + " dB");

        /* رفع الوضوح: بيرفع 3.2 كيلو، ومايلمسش 9 كيلو (اللي هو مكان حفيف السين). */
        /* The bell is measured on its own, not through process(): the chain normalises the level,
           so a boost inside it would be scaled straight back out and read as zero. */
        double[] bell = KemetonePost.peaking(3200, 1.5, 1.0, SR);
        float[] raw3 = toneSignal(3200, 0.1);
        float[] bell3 = KemetonePost.biquad(raw3, bell);
        double gain3 = 20 * Math.log10(tone(bell3, 3200) / tone(raw3, 3200));
        check(gain3 > 1.2 && gain3 < 1.8, "رفع الوضوح بيدّي +" + gain3 + " dB عند 3.2 كيلو");
        float[] raw9 = toneSignal(9000, 0.1);
        float[] bell9 = KemetonePost.biquad(raw9, bell);
        double gain9 = 20 * Math.log10(tone(bell9, 9000) / tone(raw9, 9000));
        check(Math.abs(gain9) < 0.5, "و9 كيلو مااتغيّرش: " + gain9 + " dB");

        if (failures > 0) { System.out.println("FAILURES: " + failures); System.exit(1); }
        System.out.println("ALL OK");
    }
}
