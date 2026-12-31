# Nova self-management: memory, appearance and diagnostics

## Memory

The native `NovaBrain.memorySnapshotJson()` bridge reports Android's real system
available/total RAM and Nova's own process PSS, Java heap and native heap. It
does not invent a per-app RAM ranking: ordinary Android apps cannot reliably
inspect the live RAM footprint of every other app.

`NovaBrain.releaseIdleMemory()` refuses to unload while Nova has native work
in flight. When idle, it unloads Nova's local GGUF and LiteRT-LM engines and
requests garbage collection. This only releases memory owned by Nova; it does
not force-stop other apps. The system snapshot should be read again after the
background release finishes to measure the actual change.

## Appearance

`NovaTheme.setBackgroundPreset()` accepts only the local allow-list:
`none`, `aurora`, `ocean`, `sunset`, `forest`, and `nebula`.
The selected preset is persisted locally and returned through the existing
`NovaTheme.tokens()` bridge as the `bg` and `glow` tokens. Arbitrary CSS,
remote URLs, and downloaded images are not accepted.

## Diagnostics

Use the existing Nova diagnostics/self-test flow for component-level checks.
A memory snapshot is supporting evidence, not a substitute for testing each
engine, voice, microphone, Live session, permission and model. A check is
"passed" only when the underlying subsystem returns a real success result.

## Integration boundary

The new native bridge methods are exposed through the already registered
`NovaBrain` and `NovaTheme` objects. Chat-level natural-language tool
routing and an immediate in-session repaint need to use the existing tool
runner/page integration; the protected `ai-agent/index.html` and
`MainActivity.java` are intentionally not modified by this change.
