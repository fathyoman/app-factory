#!/usr/bin/env bash
# Nova llama emulator infer test: install the debug APK, push the pinned GGUF into app-private
# storage, then time load + generation through the debug-only LlamaInferTestReceiver.
set -u
mkdir -p shots
PKG=com.fathyoman.aiagent   # build-debug.yml installs this package, not the factory one
APK=app/build/outputs/apk/debug/app-debug.apk
MODEL=model/test-model.gguf
adb start-server || true
adb wait-for-device || true
for i in $(seq 1 60); do
  b=$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')
  [ "$b" = "1" ] && break
  sleep 3
done
# Download the small test model only after the emulator is up. Qwen2.5-0.5B-Instruct Q4_K_M, Apache-2.0, sha256 pinned.
mkdir -p model
curl -fsSL --retry 6 --retry-delay 5 --retry-all-errors -o "$MODEL" https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf
echo "74a4da8c9fdbcd15bd1f6d01d621410d31c6fc00986f5eb687824e7b93d7a9db  $MODEL" | sha256sum -c - || { echo "LLAMA_TEST_ERROR: model sha256 mismatch" > shots/llama.txt; exit 1; }
ls -l "$MODEL"
adb install -r "$APK"
echo "install-exit=$?"
adb shell "run-as $PKG mkdir -p files/llama" || true
# adb push is much faster than stdin cat for a 1.1 GB file; /data/local/tmp is traversable by the app user.
adb push "$MODEL" /data/local/tmp/nova-llama.gguf
adb shell "run-as $PKG cp /data/local/tmp/nova-llama.gguf files/llama/test-model.gguf" \
  || adb shell "run-as $PKG sh -c 'cat > files/llama/test-model.gguf'" < "$MODEL"
adb shell rm /data/local/tmp/nova-llama.gguf || true
adb shell "run-as $PKG ls -l files/llama" > shots/llama-model-listing.txt 2>&1
cat shots/llama-model-listing.txt
adb logcat -c || true
# Keep the app in the foreground so the emulator freezer does not pause it mid-inference.
adb shell am start -W -n "$PKG/com.builder.htmlapp.MainActivity" || true
sleep 5
adb shell am broadcast -n "$PKG/com.builder.htmlapp.LlamaInferTestReceiver" -a com.builder.htmlapp.LLAMA_TEST
# Model verify + load + inference on an emulator can take several minutes: poll up to 12 minutes.
for i in $(seq 1 240); do
  adb logcat -d -s NOVA_LLAMA_TEST:V > shots/llama.txt 2>&1
  grep -q 'LLAMA_TEST_DONE' shots/llama.txt && break
  sleep 3
done
cat shots/llama.txt
if ! grep -q 'LLAMA_TEST_DONE' shots/llama.txt; then
  echo "LLAMA_TEST_ERROR: no LLAMA_TEST_DONE within 12 minutes, dumping diagnostics" | tee -a shots/llama.txt
  adb shell pidof "$PKG" | tee -a shots/llama.txt
  adb logcat -d -b all | grep -iE "NOVA|llama|AndroidRuntime|FATAL|SIGSEGV|signal 11|Abort|tombstone|lowmemory|lmkd|Killed|oom|$PKG" | grep -vE "libprocessgroup|Zygote" | tail -150 | tee -a shots/llama.txt
fi
grep -q LLAMA_TEST_PASS shots/llama.txt || { echo "LLAMA_TEST did not pass"; exit 1; }
exit 0
