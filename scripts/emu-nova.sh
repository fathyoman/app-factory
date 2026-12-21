
#!/usr/bin/env bash
# Nova emulator smoke test (v6): install, launch, then actually use the app and screenshot each step.
mkdir -p shots
PKG=com.fathyoman.aiagent   # build-debug.yml installs this package, not the factory one
ACT="$PKG/com.builder.htmlapp.MainActivity"
APK=app/build/outputs/apk/debug/app-debug.apk
shot() {
  adb exec-out screencap -p > "shots/$1.png" 2>>shots/adb.log
  if [ ! -s "shots/$1.png" ]; then
    adb shell screencap -p /sdcard/s.png >>shots/adb.log 2>&1
    adb pull /sdcard/s.png "shots/$1.png" >>shots/adb.log 2>&1 || true
  fi
}
dump() {
  adb shell uiautomator dump /sdcard/ui.xml >>shots/adb.log 2>&1
  adb pull /sdcard/ui.xml "shots/$1.xml" >>shots/adb.log 2>&1 || true
}
tap() { adb shell input tap "$1" "$2" >>shots/adb.log 2>&1; sleep "${3:-1}"; }
echo "stage=start $(date -u +%H:%M:%S)" > shots/run-info.txt
adb start-server >>shots/adb.log 2>&1 || true
adb wait-for-device >>shots/adb.log 2>&1 || true
for i in $(seq 1 60); do
  b=$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')
  [ "$b" = "1" ] && break
  sleep 3
done
echo "stage=booted" >> shots/run-info.txt
adb install -r "$APK" >> shots/adb.log 2>&1
echo "install-exit=$?" >> shots/run-info.txt
adb shell wm size 720x1600 >> shots/adb.log 2>&1
adb shell wm density 280 >> shots/adb.log 2>&1
adb shell settings put global hide_error_dialogs 1 >> shots/adb.log 2>&1
adb logcat -c >> shots/adb.log 2>&1 || true
adb shell am start -W -n "$ACT" >> shots/run-info.txt 2>&1
sleep 14
echo "pid=$(adb shell pidof $PKG | tr -d '\r')" >> shots/run-info.txt
shot 01-launch
dump ui-01

# 1) type into the message box and send
tap 536 1500 2
adb shell input text "hello%snova" >> shots/adb.log 2>&1
sleep 2
shot 02-typed
dump ui-02
tap 68 1500 3
shot 03-after-send
dump ui-03
echo "stage=sent" >> shots/run-info.txt

# 2) microphone
tap 146 1500 4
shot 04-mic
adb shell input keyevent KEYCODE_BACK >> shots/adb.log 2>&1
sleep 2

# 3) the menu button in the header
tap 671 144 3
shot 05-menu
dump ui-05
adb shell input keyevent KEYCODE_BACK >> shots/adb.log 2>&1
sleep 2
shot 06-back

# 4) scroll the conversation
adb shell input swipe 360 1200 360 500 300 >> shots/adb.log 2>&1
sleep 2
shot 07-scrolled

# 5) Nova Control screen (permissions + app picker)
adb shell am start -W -n "$PKG/com.builder.htmlapp.NovaControlActivity" >> shots/run-info.txt 2>&1
sleep 4
shot 08-control
dump ui-08
adb shell input swipe 360 1300 360 400 300 >> shots/adb.log 2>&1
sleep 2
shot 09-control-apps
dump ui-09

# 6) OCR self-test: push pinned models, render Arabic+English text, run Tesseract through the debug receiver
if [ -f ocr-models/ara.traineddata ] && [ -f ocr-models/eng.traineddata ]; then
  adb shell "run-as $PKG mkdir -p files/tessdata" >> shots/adb.log 2>&1
  for m in ara eng; do
    adb shell "run-as $PKG sh -c 'cat > files/tessdata/$m.traineddata'" < "ocr-models/$m.traineddata" >> shots/adb.log 2>&1
  done
  adb shell "run-as $PKG ls -l files/tessdata" > shots/ocr-models-listing.txt 2>&1
  adb logcat -c >> shots/adb.log 2>&1 || true
  adb shell am broadcast -n "$PKG/com.builder.htmlapp.OcrSelfTestReceiver" -a com.builder.htmlapp.OCR_SELFTEST >> shots/adb.log 2>&1
  for i in $(seq 1 40); do
    adb logcat -d -s NOVA_OCR:I > shots/ocr.txt 2>&1
    grep -q 'OCR_DONE' shots/ocr.txt && break
    sleep 3
  done
  cat shots/ocr-models-listing.txt >> shots/ocr.txt
else
  echo "OCR models missing, self-test skipped" > shots/ocr.txt
fi

# 6a2) الموديل المحلي: التطبيق ينزّله بنفسه قبل ما نقفل النت — نفس المسار اللي فتحي بيستخدمه.
M=Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm
# الشاشة تفضل صاحية: في المحاولة اللي فاتت الشاشة نامت والتطبيق خرج من المقدمة في نص الانتظار.
adb shell svc power stayon true >> shots/adb.log 2>&1 || true
adb shell am force-stop "$PKG" >> shots/adb.log 2>&1 || true
sleep 2
adb logcat -c >> shots/adb.log 2>&1 || true
adb shell am start -W -n "$ACT" --ez downloadModel true > shots/am-start.txt 2>&1 || true
# بنتأكد إن النشاط بقى قدام فعلًا قبل ما نستنى أي تنزيل: مرة فاتت كان اللي قدام هو اللانشر.
{
  for i in $(seq 1 20); do
    F=$(adb shell dumpsys window 2>/dev/null | grep -m1 mCurrentFocus)
    echo "try $i: $F"
    echo "$F" | grep -q aiagent && break
    sleep 2
  done
  echo "--- crash log"
  adb logcat -b crash -d 2>&1 | tail -20
} > shots/app-up.txt 2>&1 || true

# المحاولة ١ استنت ١٥ دقيقة على مجلد وماعرفناش السبب. المرة دي بنسأل التطبيق نفسه:
# اللي على الشاشة، واللي في الـprefs بتاعته، وسطر الـconsole اللي بيقول إن الدالة مش موجودة.
screen_text() {
  adb shell uiautomator dump "/sdcard/$1.xml" > /dev/null 2>&1
  adb shell cat "/sdcard/$1.xml" 2>/dev/null | tr '>' '\n' | sed -n 's/.*text="\([^"]*\)".*/\1/p' | grep -v '^$' | head -40
}
app_says() {
  echo "--- screen"
  screen_text "$1"
  echo "--- brain prefs"
  adb shell "run-as $PKG cat shared_prefs/nova_gguf_brain.xml" 2>&1 | head -30
  echo "--- console and app log"
  adb logcat -d 2>&1 | grep -iE "chromium|nova-dl|NovaGguf|NovaBrain|MODEL_FILE|NovaBrainDl" | tail -30
}

sleep 14
app_says dl1 > shots/brain-screen.txt 2>&1 || true

{
  # بنستنى الملف يخلص: ملف .gguf مكتمل (مش .part) وأكبر من 100 ميجا.
  # ٩٠ محاولة عمياء ضيّعت المحاولة الأولى كلها. بقى فيه توقف مبكر بحالتين:
  #   مفيش ملف خالص بعد ٩٠ ثانية  =>  التنزيل ما بدأش، وبنقرا السبب من التطبيق نفسه.
  #   فيه .part بس حجمه واقف ٦٠ ثانية  =>  واقف، ونفس الحكاية.
  last=-1
  same=0
  for i in $(seq 1 72); do
    LIST=$(adb shell "ls -l /sdcard/Android/data/$PKG/files/models 2>/dev/null; run-as $PKG ls -l files/models 2>/dev/null" | tr -d '\r')
    DONE=$(echo "$LIST" | awk '$NF ~ /\.gguf$/ && $5+0 > 100000000 {print $5" "$NF}' | head -3)
    PART=$(echo "$LIST" | awk '$NF ~ /\.part$/ {print $5" "$NF}' | head -2)
    echo "--- try $i done=[${DONE:-none}] part=[${PART:-none}]"
    [ -n "$DONE" ] && break
    if [ -z "$PART" ]; then
      if [ "$i" -ge 9 ]; then echo "--- verdict: no file after $i tries, the download never started"; break; fi
    else
      sz=$(echo "$PART" | awk '{print $1}' | head -1)
      if [ "$sz" = "$last" ]; then same=$((same+1)); else same=0; fi
      last="$sz"
      if [ "$same" -ge 6 ]; then echo "--- verdict: part file stopped growing at $sz"; break; fi
    fi
    sleep 10
  done
  echo "--- final listing"
  adb shell "run-as $PKG ls -l files/models" 2>&1
  adb shell "ls -l /sdcard/Android/data/$PKG/files/models" 2>&1
} > shots/brain-download.txt 2>&1
adb shell "run-as $PKG ls -l files/models" >> shots/brain-download.txt 2>&1 || true
# ليه التنزيل ما بدأش: التطبيق نفسه بيقول السبب (prefs + console + الشاشة)، مش احنا بنخمّنه.
{
  echo "--- focus ---"
  adb shell dumpsys window 2>&1 | grep -i "mCurrentFocus" | head -3
  app_says dl2
} > shots/brain-log.txt 2>&1 || true

# 6b) «نوفا يشوف»: القراءة على الموديل الجديد، في وضع الطيران. الجهاز هنا مفصول عن الشبكة فعلاً،
#     فاللي بيتقرا بيتقرا على الجهاز. الزمن اللي بيتكتب هو زمن المعالج ده، مش تقدير.
adb shell "svc wifi disable; svc data disable" >> shots/adb.log 2>&1 || true
adb shell settings put global airplane_mode_on 1 >> shots/adb.log 2>&1 || true
adb shell am broadcast -a android.intent.action.AIRPLANE_MODE --ez state true >> shots/adb.log 2>&1 || true
sleep 4
echo "airplane_mode_on=$(adb shell settings get global airplane_mode_on | tr -d '\r')" > shots/airplane.txt
adb shell "ping -c 1 -W 2 8.8.8.8" > shots/ping-offline.txt 2>&1 || true
adb shell am start -W -n "$ACT" >> shots/adb.log 2>&1 || true
sleep 4
shot 11-airplane-app
adb logcat -c >> shots/adb.log 2>&1 || true
adb shell am broadcast -n "$PKG/com.builder.htmlapp.OcrSelfTestReceiver" -a com.builder.htmlapp.NANO_OCR_SELFTEST >> shots/adb.log 2>&1 || true
for i in $(seq 1 60); do
  adb logcat -d -s NOVA_OCR:I > shots/nano-ocr.txt 2>&1
  grep -q 'NANO_OCR_DONE' shots/nano-ocr.txt && break
  sleep 2
done
shot 12-airplane-after-read
{
  echo "--- offline reader, airplane mode: $(cat shots/airplane.txt) ---"
  echo "--- ping while offline ---"
  cat shots/ping-offline.txt
  echo "--- logcat NOVA_OCR ---"
  cat shots/nano-ocr.txt
} >> shots/ocr.txt
# 6c) الإيصال جوه المحادثة: الصفحة بتستقبل الصورة زي ما لو جت من تطبيق تاني (نفس مسار المشاركة)،
#     وبعد ٤ ثواني بتتبعت لوحدها. اللقطة بتوري النص اللي اتقرا وسطر التاريخ/المبلغ — ده الإثبات
#     اللي بيتشاف في التطبيق نفسه، مش سطر في اللوج.
adb shell am force-stop "$PKG" >> shots/adb.log 2>&1 || true
sleep 2
adb shell am start -W -n "$ACT" --ez demoReceipt true --el demoReceiptSendAfterMs 4000 >> shots/adb.log 2>&1 || true
sleep 7
shot 13-receipt-attached
sleep 14
shot 14-receipt-read
adb logcat -d -s NOVA_OCR:I NOVA_DEMO:V > shots/receipt-demo.txt 2>&1 || true
# 6d-0) الموديل المحلي: بيتنزّل في الـworkflow وبيتدفع هنا، عشان الأسئلة تتسأل لموديل حقيقي.
if [ -f brain-model/Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm ]; then
  M=Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm
  # المساحة الخارجية بتاعت التطبيق
  adb shell mkdir -p "/sdcard/Android/data/$PKG/files/models" >> shots/adb.log 2>&1 || true
  adb push "brain-model/$M" "/sdcard/Android/data/$PKG/files/models/" >> shots/adb.log 2>&1 || true
  # ونفس الملف في المساحة الداخلية كمان: التطبيق بيقرا من الخارجية لو موجودة، وبيرجع للداخلية لو لأ
  adb push "brain-model/$M" /data/local/tmp/ >> shots/adb.log 2>&1 || true
  adb shell "run-as $PKG mkdir -p files/models" >> shots/adb.log 2>&1 || true
  adb shell "run-as $PKG sh -c 'cat /data/local/tmp/$M > files/models/$M'" >> shots/adb.log 2>&1 || true
  {
    echo "--- external ---"
    adb shell ls -l "/sdcard/Android/data/$PKG/files/models" 2>&1
    echo "--- internal ---"
    adb shell "run-as $PKG ls -l files/models" 2>&1
  } > shots/brain-model-listing.txt 2>&1 || true
else
  echo "no brain model in this run" > shots/brain-model-listing.txt
fi

# 6d) عشر أسئلة عن نفسها، للموديل المحلي، في وضع الطيران. كل رد سطر في لوج NOVA_SELF.
adb shell am force-stop "$PKG" >> shots/adb.log 2>&1 || true
sleep 2
adb logcat -c >> shots/adb.log 2>&1 || true
adb shell am start -W -n "$ACT" --ez selfQuestions true >> shots/adb.log 2>&1 || true
for i in $(seq 1 90); do
  adb logcat -d -s NOVA_SELF:I > shots/self-questions.txt 2>&1
  grep -q 'DONE' shots/self-questions.txt && break
  sleep 5
done
shot 15-self-questions
adb shell settings put global airplane_mode_on 0 >> shots/adb.log 2>&1 || true
adb shell "svc wifi enable; svc data enable" >> shots/adb.log 2>&1 || true

# 7) /ocr command end to end: accessibility service on, Settings app allowed, screenshot + OCR through NovaCommands
if [ -f ocr-models/ara.traineddata ]; then
  adb shell settings put secure enabled_accessibility_services "$PKG/com.builder.htmlapp.NovaAccessibilityService" >> shots/adb.log 2>&1
  adb shell settings put secure accessibility_enabled 1 >> shots/adb.log 2>&1
  sleep 6
  adb shell am start -a android.settings.SETTINGS >> shots/adb.log 2>&1
  sleep 5
  shot 10-settings-for-ocr
  adb logcat -c >> shots/adb.log 2>&1 || true
  adb shell am broadcast -n "$PKG/com.builder.htmlapp.OcrSelfTestReceiver" -a com.builder.htmlapp.OCR_CMD >> shots/adb.log 2>&1
  for i in $(seq 1 40); do
    adb logcat -d -s NOVA_OCR:I > shots/ocr-cmd.txt 2>&1
    grep -q 'OCR_CMD_DONE' shots/ocr-cmd.txt && break
    sleep 3
  done
  { echo "--- /ocr command on the Settings screen ---"; cat shots/ocr-cmd.txt; } >> shots/ocr.txt

  # 8) ScreenDsl end to end: dump the Settings screen through the new ScreenDsl path
  adb logcat -c >> shots/adb.log 2>&1 || true
  adb shell am broadcast -n "$PKG/com.builder.htmlapp.OcrSelfTestReceiver" -a com.builder.htmlapp.DSL_CMD >> shots/adb.log 2>&1
  for i in $(seq 1 20); do
    adb logcat -d -s NOVA_OCR:I > shots/dsl.txt 2>&1
    grep -q 'DSL_DONE' shots/dsl.txt && break
    sleep 3
  done
  { echo "--- ScreenDsl dump of the Settings screen ---"; cat shots/dsl.txt; } >> shots/ocr.txt
fi

adb shell dumpsys activity top > shots/activity-top.txt 2>&1 || true
adb logcat -d > shots/logcat.txt 2>&1 || true
echo "stage=done" >> shots/run-info.txt
ls -l shots > shots/listing.txt 2>&1

# A run that found a red test is not a pass. Every artifact is checked for an explicit failure
# marker, and the script exits non-zero so the workflow and the reader both see it.
RED=0
for f in shots/*.txt; do
  [ -f "$f" ] || continue
  if grep -qE 'LLAMA_TEST_FAIL|OCR_CMD_FAIL|DSL_FAIL|SELFTEST_FAIL|NANO_OCR_FAIL|NANO_OCR_ERROR|"ok":false|FAIL ' "$f"; then
    echo "RED in $f:"
    grep -nE 'LLAMA_TEST_FAIL|OCR_CMD_FAIL|DSL_FAIL|SELFTEST_FAIL|NANO_OCR_FAIL|NANO_OCR_ERROR|"ok":false|FAIL ' "$f" | head -5
    RED=1
  fi
done
if [ "$RED" -ne 0 ]; then
  echo "stage=red" >> shots/run-info.txt
  exit 1
fi
echo "stage=green" >> shots/run-info.txt
exit 0
