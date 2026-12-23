# Nova Desktop Agent

برنامج صغير بيتنزّل على كمبيوتر فتحي، ونوفا على الموبايل تقدر تشتغل عليه من خلاله.
بيشتغل على ويندوز (الأساسي) ولينكس، وبيشتغل في الخلفية ويقوم مع تشغيل الجهاز.

**مفيش أي تثبيت مطلوب على ويندوز**: الحزمة فيها Python جاهز جواها (`runtime/`)،
تفك الضغط وتدوس دوبل كليك. على لينكس بيستخدم `python3` اللي على الجهاز.

**حالة التسليم:** الجزء بتاع الكمبيوتر بس. مش متوصل بتطبيق نوفا لسه، والبروتوكول
مكتوب في [`PROTOCOL.md`](PROTOCOL.md) عشان التوصيل يبقى مباشر.

## ويندوز

1. فك ضغط `NovaDesktop-Windows.zip` في أي مكان.
2. دوبل كليك على `start.cmd` — أول مرة ويندوز هيسأل عن الشبكة: اختار **Private networks**.
3. كود الإقران بيظهر في الشاشة (زي `ABCD-2345`)، أو في أي وقت: `pair.cmd`.
4. ادخل الكود في تطبيق نوفا على الموبايل، مرة واحدة.
5. الإيقاف: `stop.cmd`. الحالة: `status.cmd`. التأكد إنه سليم: `selftest.cmd`.

**يقوم مع تشغيل الجهاز:**

```
runtime\python.exe nova_desktop.py autostart enable
runtime\python.exe nova_desktop.py autostart disable
```

بيحط `nova-desktop.vbs` في مجلد Startup بتاع المستخدم، وبيشغّل البرنامج من غير نافذة.
مفيش صلاحيات أدمن.

## لينكس

```
./start.sh              # أو: python3 nova_desktop.py start
./start.sh pair         # كود الإقران
./start.sh stop
./start.sh selftest
python3 nova_desktop.py autostart enable
```

`autostart enable` بيعمل unit لـ systemd على المستخدم (`~/.config/systemd/user/nova-desktop.service`)
ويعمله `enable --now`. لو مفيش systemd بيكتب ملف XDG في `~/.config/autostart/`.

## أول مرة: الإقران

الكود ٨ حروف، بينتهي بعد ٥ دقايق، وبيتحرق بعد ٥ محاولات غلط، وبيتستخدم مرة واحدة.
المفتاح المشترك بيتسلّم مقفول، وبعد كده كل طلب لازم يكون موقّع HMAC-SHA256 بالمفتاح ده.

## المجلدات المسموح بيها

القراءة بس مسموحة، وجوه مجلدات محددة (افتراضيًا مجلد المستخدم):

```
python3 nova_desktop.py roots                       # اعرض
python3 nova_desktop.py roots /home/fathy/work      # حدّد
```

أي مسار برّه المجلدات (بما فيه `..` و symlink بيشاور لبرّه) بيترفض، وكذلك مجلد بيانات
البرنامج (`~/.nova-desktop`) نفسه.

## اللي بيعمله

- **قراءة من غير موافقة**: قايمة ملفات، قراية ملف، حالة النظام، آخر السجل.
- **بموافقة صريحة من الموبايل**: كتابة ملف، إنشاء مجلد، حذف، تشغيل أمر، تثبيت حزمة.
  الموافقة ليها وقت (١٢٠ ثانية افتراضيًا)؛ لو مفيش رد العملية بتنتهي `expired` ومبتنفذش.
- **سجل كامل**: `~/.nova-desktop/audit.jsonl` — كل طلب، كل رفض، كل موافقة، كل تنفيذ ونتيجته.
  للعرض: `python3 nova_desktop.py logs --n 30`.

## الأمان باختصار

- بيستمع على عنوان الشبكة المحلية + `127.0.0.1` للـ CLI المحلي. أي طلب من عنوان مش محلي بيترفض ويتسجل.
- كل طلب موقّع HMAC-SHA256 على (method, path, query, time, nonce, hash الجسم)، بنافذة ١٢٠ ثانية
  ومنع تكرار nonce. أي فشل = 401 + سطر في السجل.
- أي عملية ليها أثر بتستنى موافقة صريحة؛ مفيش تنفيذ من غيرها.
- الأوامر بتتنفذ كـ argv من غير shell، فـ `a && b` بيفضل باراميتر واحد ومش بيتفسّر.

## الاختبارات

```
python3 nova_desktop.py selftest        # أو selftest.cmd على ويندوز
```

٤٠ اختبار end-to-end على السيرفر الحقيقي: الإقران، رفض الطلبات من غير توكن، انتظار الموافقة،
تنفيذ أمر حقيقي، السجل، الـ jail، التشغيل في الخلفية، والـ autostart.

## الملفات

| الملف | الدور |
|---|---|
| `nova_desktop.py` | الـ CLI: serve / start / stop / status / pair / roots / clients / logs / autostart / selftest |
| `nova/server.py` | الـ HTTP: المصادقة، المسارات، بوابة الموافقة |
| `nova/crypto.py` | الكود، اشتقاق المفتاح، التشفير، التوقيع |
| `nova/policy.py` | الـ jail والمجلدات وتصنيف العمليات |
| `nova/ops.py` | تنفيذ العمليات (قراءة / أثر) |
| `nova/approvals.py` | طلبات الموافقة والمهلة |
| `nova/audit.py` | السجل |
| `nova/autostart.py` | التشغيل مع الجهاز |
| `nova/net.py` | عناوين الشبكة المحلية والرفض |
| `nova/selftest.py` | الاختبارات (٤٠) |
| `nova/config.py` | ملف الإعدادات |
| `build/build_packages.py` | بناء حزم ويندوز ولينكس في `dist/` |
| `start.cmd` `pair.cmd` `stop.cmd` `status.cmd` `selftest.cmd` `start.sh` | نقرة واحدة |

## بناء الحزم

```
python3 build/build_packages.py
```

بينزّل Python embeddable (١١ ميجا) ويبني:
`dist/NovaDesktop-Windows.zip` (فيه `runtime/` جواه) و`dist/NovaDesktop-Linux.tar.gz`.
