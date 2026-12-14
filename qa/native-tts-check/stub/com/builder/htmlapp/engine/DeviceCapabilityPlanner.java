package com.builder.htmlapp.engine;
/** Java mirror of the Kotlin planner, for the desktop harness: same inputs, same decisions. */
public final class DeviceCapabilityPlanner {
    public static final class Snapshot {
        private final int cores, availableRamMb, totalRamMb, thermalStatus;
        private final boolean lowRamDevice;
        public Snapshot(int cores, int availableRamMb, int totalRamMb) { this(cores, availableRamMb, totalRamMb, 0, false); }
        public Snapshot(int cores, int availableRamMb, int totalRamMb, int thermalStatus, boolean lowRamDevice) {
            this.cores = cores; this.availableRamMb = availableRamMb; this.totalRamMb = totalRamMb;
            this.thermalStatus = thermalStatus; this.lowRamDevice = lowRamDevice;
        }
        public int getCores() { return cores; }
        public int getAvailableRamMb() { return availableRamMb; }
        public int getTotalRamMb() { return totalRamMb; }
        public int getThermalStatus() { return thermalStatus; }
        public boolean getLowRamDevice() { return lowRamDevice; }
    }
    public enum Tier { BASIC, BALANCED, HIGH }
    public static Tier tier(Snapshot d) {
        if (d.lowRamDevice || d.availableRamMb < 700 || d.cores < 4) { return Tier.BASIC; }
        if (d.availableRamMb >= 2200 && d.totalRamMb >= 6000 && d.cores >= 8 && d.thermalStatus < 3) { return Tier.HIGH; }
        return Tier.BALANCED;
    }
    public static int ttsThreads(Snapshot d) {
        if (d.lowRamDevice || d.availableRamMb < 700 || d.thermalStatus >= 3) { return 1; }
        if (d.cores >= 8 && d.availableRamMb >= 1800 && d.thermalStatus < 2) { return 4; }
        if (d.cores >= 4 && d.availableRamMb >= 900) { return 2; }
        return 1;
    }
}
