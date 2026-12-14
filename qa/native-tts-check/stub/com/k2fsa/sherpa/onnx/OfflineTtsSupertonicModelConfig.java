package com.k2fsa.sherpa.onnx;
/** Desktop stand-in for the sherpa-onnx 2.0.4 Supertonic config: same fields, same builder. */
public class OfflineTtsSupertonicModelConfig {
    public String durationPredictor, textEncoder, vectorEstimator, vocoder, ttsJson, unicodeIndexer, voiceStyle;
    public static Builder builder() { return new Builder(); }
    public static class Builder {
        private final OfflineTtsSupertonicModelConfig c = new OfflineTtsSupertonicModelConfig();
        public Builder setDurationPredictor(String v) { c.durationPredictor = v; return this; }
        public Builder setTextEncoder(String v) { c.textEncoder = v; return this; }
        public Builder setVectorEstimator(String v) { c.vectorEstimator = v; return this; }
        public Builder setVocoder(String v) { c.vocoder = v; return this; }
        public Builder setTtsJson(String v) { c.ttsJson = v; return this; }
        public Builder setUnicodeIndexer(String v) { c.unicodeIndexer = v; return this; }
        public Builder setVoiceStyle(String v) { c.voiceStyle = v; return this; }
        public OfflineTtsSupertonicModelConfig build() { return c; }
    }
}
