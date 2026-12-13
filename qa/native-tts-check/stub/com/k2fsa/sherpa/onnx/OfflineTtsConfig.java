package com.k2fsa.sherpa.onnx;
public class OfflineTtsConfig {
    public OfflineTtsModelConfig model;
    public static Builder builder() { return new Builder(); }
    public static class Builder {
        private final OfflineTtsConfig c = new OfflineTtsConfig();
        public Builder setModel(OfflineTtsModelConfig m) { c.model = m; return this; }
        public OfflineTtsConfig build() { return c; }
    }
}
