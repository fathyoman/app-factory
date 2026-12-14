package android.media;
public class AudioManager {
    public static final int STREAM_SYSTEM = 1;
    public static final int STREAM_MUSIC = 3;
    public static final int STREAM_NOTIFICATION = 5;
    public int max = 15;
    public int vol = 8;
    public boolean music = false;
    public int getStreamMaxVolume(int s) { return max; }
    public int getStreamVolume(int s) { return vol; }
    public boolean isMusicActive() { return music; }
}
