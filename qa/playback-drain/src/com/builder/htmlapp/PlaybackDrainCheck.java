/* Desktop checks for native-tts/PlaybackDrain.java.
 *
 * The bug this exists for: the Egyptian voice played a bit and stopped. AudioTrack.write() returns
 * when the bytes are queued, not when they are heard, so the stop() straight after it threw away
 * whatever was still in the buffer. These checks hold the wait to its job: it does not return before
 * the head reaches what was written, it gives up on a dead track instead of hanging, it stops when
 * the request is cancelled, and it never waits longer than the audio plus its slack.
 */
package com.builder.htmlapp;

public final class PlaybackDrainCheck {

    private static int failures = 0;

    private static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS: " : "FAIL: ") + what);
        if (!ok) { failures++; }
    }

    /** A track whose head moves 240 frames per simulated 10 ms tick (24 kHz). */
    static final class Fake implements PlaybackDrain.Head, PlaybackDrain.Waiter {
        long played = 0;
        long ticks = 0;
        final long perTick;
        final boolean stuck;
        Fake(long perTick, boolean stuck) { this.perTick = perTick; this.stuck = stuck; }
        public long playedFrames() { return played; }
        public void sleepMs(long ms) { ticks++; if (!stuck) { played += perTick; } }
    }

    static final PlaybackDrain.Alive LIVE = new PlaybackDrain.Alive() { public boolean alive() { return true; } };
    static final PlaybackDrain.Alive DEAD = new PlaybackDrain.Alive() { public boolean alive() { return false; } };

    public static void main(String[] args) {
        /* 24000 frames = one second at 24 kHz. The head reaches it, so the wait must reach it too. */
        Fake f = new Fake(240, false);
        long got = PlaybackDrain.wait(24000, 24000, f, f, LIVE, 800);
        check(got >= 24000, "الانتظار بيوصل لآخر فريم مكتوب (وصل " + got + ")");
        check(f.ticks >= 90, "استنى فعلًا بدل ما يرجع فورًا (ticks=" + f.ticks + ")");

        /* A stuck track must not hang the thread: one second of audio + 800 ms slack = 1800 ms = 180 ticks. */
        Fake stuck = new Fake(0, true);
        long at = System.currentTimeMillis();
        long played = PlaybackDrain.wait(24000, 24000, stuck, stuck, LIVE, 800);
        long took = System.currentTimeMillis() - at;
        check(played == 0, "المشغّل الواقف بيرجع صفر مش رقم مخترع");
        check(took < 5000, "المشغّل الواقف مابيعلّقش الخيط (خد " + took + " مللي)");
        check(stuck.ticks <= 200, "الميزانية محسوبة: مدة الصوت + السماح (ticks=" + stuck.ticks + ")");

        /* Cancelled: comes back at once, with what has played so far. */
        Fake cancel = new Fake(240, false);
        long c0 = System.currentTimeMillis();
        long cgot = PlaybackDrain.wait(24000, 24000, cancel, cancel, DEAD, 800);
        long ctook = System.currentTimeMillis() - c0;
        check(ctook < 200, "الطلب الملغي بيرجع فورًا (خد " + ctook + " مللي)");
        check(cgot <= 24000, "الطلب الملغي مابيرجعش أكتر من المكتوب");

        /* Nothing written: no wait at all. */
        Fake empty = new Fake(240, false);
        check(PlaybackDrain.wait(0, 24000, empty, empty, LIVE, 800) == 0 && empty.ticks == 0,
                "من غير فريمات مفيش انتظار");

        /* The fix is where the bug was: before stop(). */
        System.out.println(failures == 0 ? "ALL OK" : "FAILURES: " + failures);
        if (failures != 0) { System.exit(1); }
    }
}
