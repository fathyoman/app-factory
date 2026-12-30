# عينة واحدة من نص عربي، من نفس المسار اللي التطبيق بيمشي فيه

```
qa/arz/run.sh                      # يبني الـfront end مرة (20 ثانية)
g++ -std=c++17 -O2 -o /tmp/arz_phon_file qa/arz/arz_phon_file.cpp native-tts/espeak_arz.cpp \
  -I /tmp/arzphon-build/src/src/include \
  /tmp/arzphon-build/host/src/libespeak-ng/libespeak-ng.a \
  /tmp/arzphon-build/host/src/speechPlayer/libspeechPlayer.a \
  /tmp/arzphon-build/host/src/ucd-tools/libucd.a -lpthread -lm
qa/kemetone-realpath/run.sh <model-dir> <espeak-ng-data> <text-file> <out.wav>
```

المسار: نص عربي ← `KemetoneArabicTashkeel` (تشكيل مصري) ← arz espeak (نفس الـfork المثبّت اللي
التطبيق بيربطه، بيتنادى من CLI فالنص مايدخلش في أي سطر أوامر) ← `KemetoneG2P` بلكسيكونات
ق/ث/ذ/ظ ← الموديل ← سلسلة ما بعد الموديل بسرعة **1.00**.

## نتيجة مسجّلة

نص: جملة الإثبات بتاعة التطبيق نفسها (`PROOF_SENTENCE` في `native-tts/KemetoneTts.java`).

```
ipa: ʔizzˈajjak jˈa fˈatħi ʔˈana nˈuːfa ʔinnahˈaːrda ʔilɡˈaww ħˈelw wussˈaːʕa talˈaːta
     wunˈosː hasaːʕˈedak fˈi jˈoːmak
6.025 ثانية صوت
```

رفع الوضوح على نفس الصوت: **3–5 كيلو +1.0 dB**، 1–3 كيلو +0.5، وباند الحروف (2–6 كيلو) مقابل
المتحركات **+4.7 → +6.3 dB**. المستوى زي ما هو (ذروة 0.9000، rms ‎-17.1 dBFS)، و**صفر clipping**.

## حاجتين لازم تتقالوا

- **الموديل ماعندوش رمز للتفخيم (ˤ).** ص/ض/ط/ظ بتفقد التفخيم لأن `ˤ` مش من الـ178 رمز بتوع
  `config.json`، والرموز الغريبة بتتشال بصمت في `KemetoneVoice.tokenIds`. ده نقص في الموديل مش في
  الكود، ومش بيتحل غير بإعادة تدريب أو بموديل تاني.
- **الـJVM على الديسكتوب مابيفتحش أسماء ملفات عربية**، فالهارنس بينسخ اللكسيكونات لأسماء لاتينية
  وبياخد الحرف من هيدر الملف نفسه، مش من الاسم. التطبيق على أندرويد مابيعانيش من ده.
