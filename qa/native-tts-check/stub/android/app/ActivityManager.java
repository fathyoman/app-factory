package android.app;
/** Desktop stand-in: a fixed memory budget, so the thread planner has something to read. */
public class ActivityManager {
    public static class MemoryInfo {
        public long availMem = 2400L * 1024 * 1024;
        public long totalMem = 8000L * 1024 * 1024;
    }
    public void getMemoryInfo(MemoryInfo out) { }
    public boolean isLowRamDevice() { return false; }
}
