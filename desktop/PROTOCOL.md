# بروتوكول Nova Desktop Agent (v1)

ده اللي الموبايل بيتكلم بيه مع البرنامج. كله JSON على HTTP، على الشبكة المحلية بس.

## 1) الاكتشاف

`GET /v1/pairing/info` — من غير توكن.

```json
{ "deviceId": "9f3a…", "deviceName": "FATHY-PC", "port": 47820, "pairingActive": true }
```

`deviceId` مش سر، وبيستخدم كـ salt لاشتقاق مفتاح الإقران.

## 2) الإقران

المستخدم بيشوف كود على شاشة الكمبيوتر (`nova-desktop pair`). الكود ٨ حروف من
`ABCDEFGHJKLMNPQRSTUVWXYZ23456789`، صلاحيته ٥ دقايق، وبيتحرق بعد ٥ محاولات غلط.

```
pairKey = HKDF-SHA256(ikm = CODE, salt = deviceId, info = "nova-desktop-pair-v1", len = 32)
clientNonce = 16 بايت عشوائي (hex)
proof = HMAC-SHA256(pairKey, "pair:" + clientNonce)
```

`POST /v1/pair`

```json
{ "code": "ABCD2345", "clientName": "فون فتحي", "clientNonce": "…", "proof": "…" }
```

الرد:

```json
{ "sealed": { "iv": "b64", "ct": "b64", "tag": "b64" } }
```

`ct` = تشفير لـ JSON فيه `{ clientId, clientSecret, deviceId, deviceName, roots }` بمفتاح `pairKey`:
keystream من SHA-256 (المفتاح + nonce + عدّاد) مع HMAC-SHA256 على (nonce + AAD + ciphertext)
ومفتاح MAC مشتق من `pairKey`. الـ AAD = `clientNonce`. الحقول: `nonce`, `ct`, `tag` (كلها base64).
مفيش AES في مكتبة Python القياسية، والتركيب ده مشفّر ومُوقّع (encrypt-then-MAC) بنفس القوة
المطلوبة لحماية رد الإقران لثواني على الشبكة المحلية.

`clientSecret` = ٣٢ بايت hex = المفتاح المشترك. البرنامج بيخزنه في `~/.nova-desktop/config.json`
(صلاحيات 0600) ومش بيرجّعه تاني أبدًا. الكود بيتحرق بعد أول إقران ناجح.

أخطاء: `wrong_code` (ومعاها `attemptsLeft`)، `code_burned`، `no_active_code`.

## 3) توقيع كل طلب

هيدرز:

| هيدر | المعنى |
|---|---|
| `x-nova-client` | `clientId` |
| `x-nova-ts` | مللي ثانية (لازم يكون فرقها عن ساعة الكمبيوتر أقل من ١٢٠ ثانية) |
| `x-nova-nonce` | ١٦+ بايت hex، ميتكررش |
| `x-nova-sig` | hex HMAC-SHA256 |

النص الموقّع (بالترتيب، بفاصل `\n`):

```
METHOD
PATH            (من غير query)
QUERY           (خام، من غير ?، أو فاضي)
TS
NONCE
SHA256(BODY)    (hex؛ الجسم الفاضي = sha256(""))
```

أي طلب من غير توقيع صحيح = `401 {"error":"unauthorized","reason":"…"}` وبيتسجل.
الأسباب: `missing_auth_headers`، `unknown_client`، `stale_timestamp`، `bad_nonce`،
`replayed_nonce`، `bad_signature`. بعد ٢٠ فشل من نفس العنوان في ٥ دقايق: `429`.

## 4) القراءة (من غير موافقة)

| المسار | العملية |
|---|---|
| `GET /v1/hello` | بيانات الجهاز والمجلدات المسموحة |
| `GET /v1/sys` | حالة النظام (منصة، ذاكرة، مساحة، عدد أنوية) |
| `GET /v1/fs/list?path=` | قايمة ملفات |
| `GET /v1/fs/read?path=&max=&encoding=` | قراية ملف (حد أقصى ٤ ميجا) |
| `GET /v1/fs/stat?path=` | بيانات ملف |
| `GET /v1/log?limit=` | آخر سطور السجل |

أي مسار برّه المجلدات المسموحة = `403 {"error":"outside_roots"}`.

## 5) العمليات اللي ليها أثر (بموافقة)

`POST /v1/op`

```json
{ "op": "fs.write", "args": { "path": "C:\\Users\\fathy\\note.txt", "content": "…" }, "timeoutMs": 120000 }
```

العمليات: `fs.write` (مع `append`، `encoding: base64`)، `fs.mkdir`، `fs.delete` (`recursive` مطلوب
للمجلدات)، `proc.run`، `pkg.install`.

الرد `202`:

```json
{
  "status": "pending",
  "approval_id": "ap-…",
  "summary": "run: node -e \"process.stdout.write('ok')\"",
  "expires_at": "2026-12-23T09:30:00.000Z",
  "poll": "/v1/approvals/ap-…"
}
```

- `GET /v1/approvals` — الطلبات المعلّقة (اللي الموبايل بيعرضها للموافقة).
- `GET /v1/approvals/:id` — الحالة والنتيجة. `?wait=1` بيستنى لحد ما تتحسم أو تنتهي المدة.
- `POST /v1/approvals/:id` — `{"decision":"approve"}` أو `{"decision":"deny"}`.

الحالات: `pending` → `running` → `executed` / `failed`، أو `denied`، أو `expired` (مفيش رد في الوقت).
`approve` بعد `expired` بيرجع `409 not_pending` ومش بينفّذ.

### `proc.run`

```json
{ "argv": ["node", "-e", "console.log(1)"], "cwd": "C:\\Users\\fathy", "timeoutMs": 60000 }
```

`argv` لازم يكون مصفوفة نصوص. التنفيذ بـ `shell: false`، فمفيش تفسير لـ `&&` أو `|` أو `>`.
النتيجة: `{ command, cwd, exitCode, signal, stdout, stderr, durationMs, timedOut }`
(كل مخرج محدود بـ ٢٥٦ كيلو). البيئة اللي الأمر بيشوفها محدودة (PATH وHOME وأساسيات النظام)،
مش بيورث أي سر.

### `pkg.install`

```json
{ "manager": "npm|pip|apt|winget|choco", "packages": ["left-pad"] }
```

بيتحوّل لأمر واضح معروض في الموافقة، ونفس قواعد `proc.run`.

## 6) السجل

`~/.nova-desktop/audit.jsonl`، سطر JSON لكل حدث:

```
pair.code_issued · pair.ok · pair.rejected · request.rejected · op.read · op.rejected
approval.requested · approval.approved · approval.denied · approval.expired
op.executed · op.failed · request
```

كل سطر فيه `id`, `ts`, `event`، ومعاه `client`, `clientName`, `ip`, `op`, `summary`،
و`ok` و`error` أو `result` حسب الحالة. محتوى الملفات المكتوبة مش بيتخزن في السجل (حجمه بس).

## 7) اللي مش موجود

- مفيش TLS. الاتصال محلي، والحماية من التوقيع + المفتاح المشترك. لو احتاجنا HTTPS بعدين،
  ده إضافة على نفس التوقيع.
- التنفيذ بـ Python 3 (مكتبة قياسية بس، من غير أي حزمة خارجية)، والحزمة بتاعة ويندوز
  فيها Python جواها.
- مفيش ربط بحساب أو سحابة. مفيش أي حاجة بتطلع من الجهاز.
- المفتاح المشترك متخزن على الكمبيوتر كملف 0600 (لازم للتوقيع). لو الجهاز نفسه اتسرق،
  الحل هو `clients unpair <id>` من CLI وإقران جديد.
