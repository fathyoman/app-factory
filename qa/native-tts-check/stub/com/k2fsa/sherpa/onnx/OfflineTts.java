package com.k2fsa.sherpa.onnx;
import java.util.concurrent.atomic.AtomicInteger;
/** Desktop stand-in for the sherpa engine. It counts how many generate() calls are inside the engine
    at the same time, which is exactly the collision the app must never allow, and it records the sid
    it was asked for, which is how the voice picker is proven to reach the engine. */
public class OfflineTts {
    public static final AtomicInteger inside = new AtomicInteger(0);
    public static final AtomicInteger maxInside = new AtomicInteger(0);
    public static final AtomicInteger calls = new AtomicInteger(0);
    public static final AtomicInteger releases = new AtomicInteger(0);
    public static volatile long synthMs = 0;
    public static volatile int lastSid = -1;
    public static volatile int sampleRate = 22050;
    private final OfflineTtsConfig cfg;
    public OfflineTts(OfflineTtsConfig c) { cfg = c; }
    public OfflineTtsConfig config() { return cfg; }
    public int getSampleRate() { return sampleRate; }
    public int getNumSpeakers() { return 10; }
    public GeneratedAudio generate(String text, int sid, float speed) {
        int now = inside.incrementAndGet();
        maxInside.accumulateAndGet(now, Math::max);
        calls.incrementAndGet();
        lastSid = sid;
        try {
            if (synthMs > 0) { try { Thread.sleep(synthMs); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }
            float[] s = new float[22050];
            for (int i = 0; i < s.length; i++) { s[i] = (float) (Math.sin(i / 12.0) * 0.2); }
            return new GeneratedAudio(s, 22050);
        } finally { inside.decrementAndGet(); }
    }
    public void release() { releases.incrementAndGet(); }
}
