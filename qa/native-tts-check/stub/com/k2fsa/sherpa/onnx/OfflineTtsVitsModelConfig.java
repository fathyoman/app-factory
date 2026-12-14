package com.k2fsa.sherpa.onnx;
public class OfflineTtsVitsModelConfig {
    public String model, tokens, dataDir;
    public static Builder builder() { return new Builder(); }
    public static class Builder {
        private final OfflineTtsVitsModelConfig c = new OfflineTtsVitsModelConfig();
        public Builder setModel(String v) { c.model = v; return this; }
        public Builder setTokens(String v) { c.tokens = v; return this; }
        public Builder setDataDir(String v) { c.dataDir = v; return this; }
        public OfflineTtsVitsModelConfig build() { return c; }
    }
}
