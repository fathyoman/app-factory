package android.media;
import java.util.concurrent.atomic.AtomicInteger;
/** Desktop stand-in. It plays nothing and counts how many tracks exist at once, which is what the
    serialization test needs to see. */
public class AudioTrack {
    public static final int MODE_STREAM = 1;
    public static final int WRITE_BLOCKING = 0;
    public static final AtomicInteger live = new AtomicInteger(0);
    public static final AtomicInteger maxLive = new AtomicInteger(0);
    public static final AtomicInteger released = new AtomicInteger(0);
    /** Frames the track had been given when release() ran: the harness reads this to prove the
        player was let go only after its last sample, not before. */
    public static final AtomicInteger headAtRelease = new AtomicInteger(-1);
    private long written = 0;
    private boolean isReleased = false;
    public AudioTrack(int stream, int rate, int ch, int enc, int size, int mode) {
        maxLive.accumulateAndGet(live.incrementAndGet(), Math::max);
    }
    public static int getMinBufferSize(int rate, int ch, int enc) { return 4096; }
    public void play() { }
    public int write(short[] pcm, int off, int len, int mode) { int n = len - off; written += n; return n; }
    public int getPlaybackHeadPosition() { return (int) written; }
    public void stop() { }
    public void pause() { }
    public void flush() { }
    public void release() { if (!isReleased) { isReleased = true; headAtRelease.set((int) written); live.decrementAndGet(); released.incrementAndGet(); } }
}
