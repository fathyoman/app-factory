package com.builder.htmlapp;

/**
 * الانتظار لحد ما الصوت اللي في الطابور يطلع فعلًا، قبل ما نقفل المشغّل.
 *
 * <p>السبب: AudioTrack في وضع STREAM بيرجّع من write() أول ما البيانات تتحط في الطابور، مش لما
 * تتسمع. الكود كان بيعمل stop() في finally فورًا بعد آخر write، فاللي كان لسه في الطابور بيتشال:
 * عند 24 kHz mono 16-bit وطابور 64 كيلو، ده ياخد حوالي 1.3 ثانية — يعني آخر كلمة أو أكتر بتتقص،
 * والجملة الطويلة بتبان كأنها وقفت في النص.
 *
 * <p>الملف ده مش فيه أنواع أندرويد عن قصد: بيتّست على JVM بموضع رأس مشغّل مزيّف.
 */
public final class PlaybackDrain {

    /** مكان التشغيل الحالي بعدد الفريمات اللي اتشغلت. */
    public interface Head {
        long playedFrames();
    }

    /** نوم قصير بين القراءات. */
    public interface Waiter {
        void sleepMs(long ms);
    }

    /** هل الطلب لسه شغال (مفيش وقف ولا طلب جديد أخد مكانه). */
    public interface Alive {
        boolean alive();
    }

    private PlaybackDrain() { }

    /**
     * بترجع عدد الفريمات اللي اتسمعت فعلًا.
     *
     * <p>بتقف على: الطابور فضى (الرأس وصل لعدد الفريمات المكتوبة)، أو الطلب اتلغى، أو الميزانية
     * خلصت. الميزانية = مدة الصوت + [slackMs]، فلو المشغّل اتعلق مابنستناش للأبد.
     */
    public static long wait(long writtenFrames, long rateHz, Head head, Waiter waiter, Alive alive, long slackMs) {
        if (writtenFrames <= 0) { return 0; }
        long rate = rateHz > 0 ? rateHz : 24000;
        long budgetMs = writtenFrames * 1000L / rate + Math.max(0, slackMs);
        long spent = 0;
        long played = head.playedFrames();
        while (played < writtenFrames && spent < budgetMs) {
            if (alive != null && !alive.alive()) { return played; }
            waiter.sleepMs(10);
            spent += 10;
            played = head.playedFrames();
        }
        return Math.min(played, writtenFrames);
    }
}
