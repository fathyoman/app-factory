# Nova Desktop Agent

برنامج صغير بيتنزّل على كمبيوتر فتحي، ونوفا على الموبايل تقدر تشتغل عليه من خلاله.
بيدعم ويندوز ولينكس من نفس الكود، وبيلف في الخلفية ويقوم مع تشغيل الجهاز.

**حالة التسليم:** الجزء بتاع الكمبيوتر بس. مش متوصل بتطبيق نوفا لسه (التوصيل خطوة جاية)،
والبروتوكول مكتوب في [`PROTOCOL.md`](PROTOCOL.md) عشان التوصيل يبقى مباشر.

## المتطلبات

Node.js 18 أو أحدث (اتجرّب على 22). مفيش أي مكتبة خارجية، مفيش `npm install`.

## ويندوز (الأساسي)

```
start.cmd        شغّل البرنامج في الخلفية
pair.cmd         اعرض كود الإقران
stop.cmd         وقّف البرنامج
```

أو من PowerShell / CMD:

```
node nova-desktop.mjs start
node nova-desktop.mjs pair
node nova-desktop.mjs stop
node nova-desktop.mjs status
```

أول مرة ويندوز هيسأل «هل تسمح للتطبيق بالوصول للشبكة؟» — اختار **Private networks** بس (مش Public).
لو رفضت، الموبايل مش هيوصله؛ تشغّله تاني وتسمح.

**يقوم مع تشغيل الجهاز:**

```
node nova-desktop.mjs autostart enable
node nova-desktop.mjs autostart disable
```

بيحط اختصار `.vbs` في مجلد Startup بتاع المستخدم (`%APPDATA%\Microsoft\Windows\Start Menu\Programs\Startup\nova-desktop.vbs`)
وبيشغّل `node` من غير نافذة سودة. مفيش صلاحيات أدمن، ومفيش حاجة على مستوى الجهاز كله.

## لينكس

```
./start.sh                 # أو: node nova-desktop.mjs start
node nova-desktop.mjs pair
node nova-desktop.mjs stop
node nova-desktop.mjs autostart enable
```

`autostart enable` بيعمل unit لـ systemd (على المستخدم، مش root): `~/.config/systemd/user/nova-desktop.service`
ويعمله `enable --now`. لو الجهاز مش فيه systemd بيكتب ملف XDG في `~/.config/autostart/nova-desktop.desktop`.

## أول مرة: الإقران

1. شغّل البرنامج: `start` (أو `start.cmd` على ويندوز).
2. لو مفيش موبايل مقرون، أول كود بيطلع في اللوج: `~/.nova-desktop/daemon.log`.
   وفي أي وقت: `node nova-desktop.mjs pair`.
3. الكود بيظهر على الشاشة (زي `ABCD-2345`)، وبينتهي بعد ٥ دقايق، وبيتحرق بعد ٥ محاولات غلط.
4. الموبايل بيبعت الكود + nonce، والبرنامج بيرد بمفتاح مشترك مقفول (AES-256-GCM) بالمفتاح
   المشتق من الكود. بعد كده كل طلب لازم يكون موقّع بـ HMAC-SHA256 بالمفتاح ده.

## المجلدات المسموح بيها

القراءة بس مسموحة، وجوه مجلدات محددة بس (افتراضيًا مجلد المستخدم):

```
node nova-desktop.mjs roots                       # اعرض
node nova-desktop.mjs roots D:\work E:\projects   # حدّد
```

أي مسار برّه المجلدات دي (بما فيه `..` و symlink بيشاور لبرّه) بيترفض، وكذلك مجلد بيانات
البرنامج نفسه (`~/.nova-desktop`).

## اللي بيعمله

- **قراءة من غير موافقة**: قايمة ملفات، قراية ملف، حالة النظام، آخر السجل.
- **بموافقة صريحة من الموبايل**: كتابة ملف، إنشاء مجلد، حذف، تشغيل أمر، تثبيت حزمة.
  الموافقة ليها وقت (١٢٠ ثانية افتراضيًا)؛ لو مفيش رد العملية بتنتهي `expired` ومبتنفذش.
- **سجل كامل**: `~/.nova-desktop/audit.jsonl` — كل طلب، كل رفض، كل موافقة، كل تنفيذ ونتيجته.
  للعرض: `node nova-desktop.mjs logs --n 30`.

## الأمان باختصار

- بيستمع على عنوان الشبكة المحلية بس + 127.0.0.1 للـ CLI المحلي. مش بياخد أي طلب من عنوان
  مش محلي (بيترفض ويتسجل).
- كل طلب لازم توكن صحيح: توقيع HMAC على (method + path + query + time + nonce + hash الجسم).
  توقيع غلط، وقت قديم، أو nonce متكرر = 401 وبيتسجل.
- أي عملية ليها أثر بتستنى موافقة صريحة؛ مفيش تنفيذ من غيرها.
- الأوامر بتتنفذ كـ argv من غير shell، فـ `a && b` بيفضل باراميتر واحد ومش بيتفسّر.

## الاختبارات

```
node test/run-tests.mjs
```

٤٠ اختبار end-to-end على السيرفر الحقيقي: الإقران، رفض الطلبات من غير توكن، انتظار الموافقة،
تنفيذ أمر حقيقي، السجل، الـ jail، التشغيل في الخلفية، والـ autostart.

## الملفات

| الملف | الدور |
|---|---|
| `nova-desktop.mjs` | الـ CLI: serve / start / stop / status / pair / roots / clients / logs / autostart |
| `lib/server.mjs` | الـ HTTP: المصادقة، المسارات، بوابة الموافقة |
| `lib/crypto.mjs` | الكود، اشتقاق المفتاح، التشفير، التوقيع |
| `lib/policy.mjs` | الـ jail والمجلدات وتصنيف العمليات |
| `lib/ops.mjs` | تنفيذ العمليات (قراءة / أثر) |
| `lib/approvals.mjs` | طلبات الموافقة والمهلة |
| `lib/audit.mjs` | السجل |
| `lib/autostart.mjs` | التشغيل مع الجهاز |
| `lib/net.mjs` | عناوين الشبكة المحلية والرفض |
| `lib/config.mjs` | ملف الإعدادات |
| `test/` | الاختبارات + عميل بيقلّد الموبايل |
