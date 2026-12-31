#!/usr/bin/env bash
# Real-JNI inference test using the exact Qwen3-0.6B Q4 pin used by Nova's brain screen.
set -euo pipefail
mkdir -p shots model
PKG=com.fathyoman.aiagent
APK=app/build/outputs/apk/debug/app-debug.apk
MODEL=model/Qwen3-0.6B-Q4_K_M.gguf
URL=https://huggingface.co/unsloth/Qwen3-0.6B-GGUF/resolve/50968a4468ef4233ed78cd7c3de230dd1d61a56b/Qwen3-0.6B-Q4_K_M.gguf
SHA256=ac2d97712095a558e31573f62f466a3f9d93990898b0ec79d7c974c1780d524a

adb start-server || true
adb wait-for-device
for i in $(seq 1 60); do
  [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ] && break
  sleep 3
done
curl -fL --retry 6 --retry-delay 5 --retry-all-errors -o "$MODEL" "$URL"
echo "$SHA256  $MODEL" | sha256sum -c -
test "$(stat -c %s "$MODEL")" = "396705472"
test -f "$APK"
adb install -r "$APK"
adb shell "run-as $PKG mkdir -p files/llama"
adb push "$MODEL" /data/local/tmp/nova-qwen3-06b.gguf
adb shell "run-as $PKG cp /data/local/tmp/nova-qwen3-06b.gguf files/llama/test-model.gguf"
adb shell rm /data/local/tmp/nova-qwen3-06b.gguf
adb shell "run-as $PKG ls -l files/llama" | tee shots/llama-model-listing.txt
adb logcat -c
adb shell am start -W -n "$PKG/com.builder.htmlapp.MainActivity"
sleep 5
adb shell am broadcast -n "$PKG/com.builder.htmlapp.LlamaInferTestReceiver" -a com.builder.htmlapp.LLAMA_TEST
for i in $(seq 1 240); do
  adb logcat -d -s NOVA_LLAMA_TEST:V > shots/llama.txt 2>&1
  grep -q 'LLAMA_TEST_DONE' shots/llama.txt && break
  sleep 3
done
cat shots/llama.txt
grep -q 'LLAMA_TEST_PASS' shots/llama.txt || {
  echo "LLAMA_TEST_ERROR: Qwen3-0.6B did not pass two real inference prompts"
  exit 1
}
