package com.k2fsa.sherpa.onnx;
public class OfflineTtsModelConfig {
    public OfflineTtsVitsModelConfig vits;
    public OfflineTtsSupertonicModelConfig supertonic;
    public int numThreads;
    public boolean debug;
    public String provider;
    public static Builder builder() { return new Builder(); }
    public static class Builder {
        private final OfflineTtsModelConfig c = new OfflineTtsModelConfig();
        public Builder setVits(OfflineTtsVitsModelConfig v) { c.vits = v; return this; }
        public Builder setSupertonic(OfflineTtsSupertonicModelConfig v) { c.supertonic = v; return this; }
        public Builder setNumThreads(int n) { c.numThreads = n; return this; }
        public Builder setDebug(boolean d) { c.debug = d; return this; }
        public Builder setProvider(String p) { c.provider = p; return this; }
        public OfflineTtsModelConfig build() { return c; }
    }
}
