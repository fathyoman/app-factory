package android.os;
/** Desktop stand-in: always reports a roomy disk, so a test that is not about disk space is not
    stopped by it. A test that is about disk space sets `freeBytes` itself. */
public class StatFs {
    public static volatile long freeBytes = 4L * 1024 * 1024 * 1024;
    private final String path;
    public StatFs(String path) { this.path = path; }
    public long getAvailableBytes() { return freeBytes; }
}
