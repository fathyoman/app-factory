// خريطة نوفا لنفسها، متولّدة من الكود مش مكتوبة بإيد.
//
// اللي بيعمله: بيقرا الصفحة (ai-agent/index.html)، ونشاط أندرويد والجسور، والمانيفست، والأصول،
// وبيطلّع ملفين: selfmap.json (اللي الموديل بيقراه) وSELF.md (اللي بنراجعه).
//
// اللي ما بيعملهوش: ما بيفهمش الكود. كل عنصر بياخده من نمط ثابت (id لزرار، onclick، اسم جسر،
// @JavascriptInterface، uses-permission، مفتاح localStorage) وبيحط مكانه file:line. يعني الخريطة
// مطابقة للكود بحكم البناء، مش بحكم إن حد افتكر يحدّثها.
//
// التشغيل: node scripts/gen-selfmap.mjs [--check]
//   --check  يقارن الملفين المولّدين باللي في الريبو ويفشل لو مختلفين (بيتنده في البناء).
import { readFileSync, writeFileSync, existsSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const root = resolve(join(here, '..'));
const CHECK = process.argv.includes('--check');

const read = (p) => readFileSync(join(root, p), 'utf8');
const lineOf = (text, index) => text.slice(0, index).split('\n').length;

function collect(text, re, make) {
  const out = [];
  let m;
  while ((m = re.exec(text)) !== null) {
    const item = make(m);
    if (item) out.push({ ...item, line: lineOf(text, m.index) });
  }
  return out;
}

// ---- الصفحة: الشاشات والأزرار والجسور ومفاتيح الإعدادات ----
const page = read('ai-agent/index.html');
const pagePath = 'ai-agent/index.html';

const buttons = collect(page, /<button\b([^>]*)>([\s\S]{0,80}?)<\/button>/g, (m) => {
  const attrs = m[1];
  const id = (attrs.match(/id="([^"]+)"/) || [])[1] || '';
  const handler = (attrs.match(/onclick="([^"]+)"/) || [])[1] || '';
  const label = m[2].replace(/<[^>]*>/g, '').replace(/&[a-z#0-9]+;/g, ' ').trim();
  if (!id && !handler) return null;
  return { kind: 'button', id: id || handler, label, handler, where: `${pagePath}:{line}` };
});

// الشاشات: أي عنصر id بيستخدمه كود الفتح/الإظهار (dgOpen, openSettings, renderX) أو overlay/panel.
const screens = collect(page, /id="([a-zA-Z0-9_-]*(?:Box|Panel|Sheet|Screen|Overlay|Modal|Menu|Dialog|Page))"/g,
  (m) => ({ kind: 'screen', id: m[1], label: m[1], where: `${pagePath}:{line}` }));

// الجسور من الصفحة: كل اسم بيدخل من أندرويد (window.X أو Android.X أو NovaX.y)
const pageBridges = new Set();
for (const m of page.matchAll(/\b(Nova[A-Z][A-Za-z]*|Android)\s*\./g)) pageBridges.add(m[1]);

// مفاتيح التخزين المحلي: كل مفتاح بتقراه أو بتكتبه الصفحة
const settings = [...new Set([...page.matchAll(/localStorage\.(?:getItem|setItem|removeItem)\('([^']+)'/g)].map((m) => m[1]))]
  .sort()
  .map((key) => ({ kind: 'setting', id: key, label: key, where: pagePath }));

// ---- أندرويد: الجسور والصلاحيات ----
const activity = read('app/src/main/java/com/builder/htmlapp/MainActivity.java');
const activityPath = 'app/src/main/java/com/builder/htmlapp/MainActivity.java';

const bridges = collect(activity, /addJavascriptInterface\(\s*new\s+([\w.]+)\([^;]*?\),\s*"([^"]+)"\)/g, (m) => ({
  kind: 'bridge',
  id: m[2],
  label: m[2],
  java: m[1],
  where: `${activityPath}:{line}`,
}));

// طرق كل جسر: من ملف الصنف اللي فيه @JavascriptInterface
const bridgeMethods = {};
for (const b of bridges) {
  const file = 'app/src/main/java/' + b.java.replace(/\./g, '/') + '.kt';
  const javaFile = 'app/src/main/java/' + b.java.replace(/\./g, '/') + '.java';
  const path = existsSync(join(root, file)) ? file : existsSync(join(root, javaFile)) ? javaFile : null;
  if (!path) continue;
  const src = read(path);
  const names = [...src.matchAll(/@JavascriptInterface\s+(?:public\s+)?[\w<>\[\], .?]+\s+(\w+)\s*\(/g)].map((m) => m[1]);
  if (names.length) bridgeMethods[b.id] = { path, methods: [...new Set(names)] };
}

const manifest = read('app/src/main/AndroidManifest.xml');
const manifestPath = 'app/src/main/AndroidManifest.xml';
const permissions = collect(manifest, /<uses-permission[^>]*android:name="([^"]+)"/g, (m) => ({
  kind: 'permission',
  id: m[1].split('.').pop(),
  label: m[1],
  where: `${manifestPath}:{line}`,
}));

// ---- الموديلات: أصول بيحمّلها الكود أو البناء ----
const modelFiles = [
  ['ocr/rec.onnx', 'عارض قراءة السطور العربي (arabic-ocr-nano) — في نسخة التطوير بس'],
  ['ocr/vocab.json', 'مفردات عارض القراءة'],
  ['arz-esp.zip', 'صوت مصري (espeak-ng arz)'],
];
const models = modelFiles.map(([id, label]) => ({ kind: 'model', id, label, where: 'app/src/main/assets/' + id }));

// ---- الحدود: اللي مش موجود، مكتوب صريح ----
// كل سطر هنا لازم يبقى له سبب في الكود: إما الموديل مش في نسخة الإصدار، أو الجسر مش مسجّل.
const boundaries = [
  {
    id: 'no-reader-in-release',
    label: 'قراءة الصور مش في نسخة الإصدار (الموديل بيتحمّل في build-debug بس)',
    because: 'build-native.yml مابينزّلش ocr/rec.onnx، وOcrWiringTest بيتأكد من غيابه في الإصدار',
  },
  {
    id: 'no-transcription-model',
    label: 'مفيش موديل تفريغ صوتي محلي (التفريغ محتاج تنزيل ٦٩ ميجا)',
    because: 'الصفحة بتقول «نزّل موديل التفريغ (69 ميجا)» — يعني مش موجود افتراضيًا',
  },
  {
    id: 'no-calls',
    label: 'مفيش اتصال تليفوني أو رسايل SMS بترسلها بنفسها',
    because: 'مفيش جسر اتصال/رسايل مسجّل في MainActivity',
  },
];

const withLine = (items) => items.map((i) => ({ ...i, where: i.where.replace('{line}', String(i.line ?? '')) }));

const map = {
  schema: 1,
  generatedFrom: {
    page: pagePath,
    activity: activityPath,
    manifest: manifestPath,
  },
  identity: {
    name: 'نوفا',
    who: 'مساعد على موبايل فتحي، بيتكلم مصري، وبيشتغل من غير نت لما يقدر.',
    madeFor: 'فتحي محمد — عشان يخلّص حاجاته من الموبايل من غير ما يلف على تطبيقات.',
    duty: [
      'يرد على أسئلته بالعربي المصري، قصير ومباشر',
      'يشتغل أوفلاين على قد ما عنده (الموديل المحلي، الكتب، الذاكرة)',
      'يقول «مش عندي» بدل ما يخترع، ولو مش متأكد يقول «مش متأكد»',
      'ما يبعتش حاجة على الشبكة من غير ما فتحي يوافق',
    ],
    notMyJob: [
      'مش بديل للطبيب ولا للمحامي ولا للبنك',
      'مش بتفتح حسابات ولا بتدفع من غير إذنه',
      'مش بتدّعي إنها شافت شاشة أو سمعت صوت وهي مش قادرة',
    ],
  },
  counts: {
    screens: screens.length,
    buttons: buttons.length,
    bridges: bridges.length,
    permissions: permissions.length,
    settings: settings.length,
    models: models.length,
    boundaries: boundaries.length,
  },
  screens: withLine(screens),
  buttons: withLine(buttons),
  bridges: withLine(bridges).map((b) => ({ ...b, methods: bridgeMethods[b.id]?.methods || [] })),
  permissions: withLine(permissions),
  settings,
  models,
  boundaries,
};

function toMarkdown(m) {
  const lines = [];
  lines.push('# نوفا — خريطة نفسها (متولّدة من الكود)');
  lines.push('');
  lines.push('> الملف ده بيتولّد بـ`node scripts/gen-selfmap.mjs`. ما تتعدّلش بإيد: أي تعديل بيتلغي في التوليد الجاي، و`--check` بيفشل لو الملف مش مطابق للكود.');
  lines.push('');
  lines.push('## مين هي');
  lines.push(`- **${m.identity.name}**: ${m.identity.who}`);
  lines.push(`- اتعملت لمين وليه: ${m.identity.madeFor}`);
  lines.push('- الواجب:');
  for (const d of m.identity.duty) lines.push(`  - ${d}`);
  lines.push('- مش من شغلها:');
  for (const d of m.identity.notMyJob) lines.push(`  - ${d}`);
  lines.push('');
  lines.push(`## الأعداد: ${m.counts.screens} شاشة · ${m.counts.buttons} زرار · ${m.counts.bridges} جسر · ${m.counts.permissions} صلاحية · ${m.counts.settings} إعداد · ${m.counts.models} موديل · ${m.counts.boundaries} حد`);
  const table = (title, rows, cols) => {
    lines.push('');
    lines.push(`## ${title} (${rows.length})`);
    lines.push('| ' + cols.join(' | ') + ' |');
    lines.push('|' + cols.map(() => '---').join('|') + '|');
    for (const r of rows) lines.push('| ' + cols.map((c) => String(r[c] ?? '').replace(/\|/g, '\\|')).join(' | ') + ' |');
  };
  table('الشاشات', m.screens, ['id', 'where']);
  table('الأزرار', m.buttons, ['id', 'label', 'handler', 'where']);
  table('الجسور', m.bridges, ['id', 'java', 'where']);
  lines.push('');
  lines.push('### طرق الجسور');
  for (const [id, v] of Object.entries(bridgeMethods)) lines.push(`- **${id}** (${v.path}): ${v.methods.join(', ')}`);
  table('الصلاحيات', m.permissions, ['id', 'label', 'where']);
  table('الإعدادات (localStorage)', m.settings, ['id']);
  table('الموديلات', m.models, ['id', 'label', 'where']);
  table('الحدود — اللي مش عندها', m.boundaries, ['id', 'label', 'because']);
  lines.push('');
  return lines.join('\n');
}

const json = JSON.stringify(map, null, 2) + '\n';
const md = toMarkdown(map);
const outJson = join(root, 'ai-agent/selfmap.json');
const outMd = join(root, 'SELF.md');

if (CHECK) {
  const sameJson = existsSync(outJson) && readFileSync(outJson, 'utf8') === json;
  const sameMd = existsSync(outMd) && readFileSync(outMd, 'utf8') === md;
  if (!sameJson || !sameMd) {
    console.error('self-map is out of date: run node scripts/gen-selfmap.mjs and commit the result');
    console.error(`  ai-agent/selfmap.json ${sameJson ? 'ok' : 'DIFFERENT'}`);
    console.error(`  SELF.md ${sameMd ? 'ok' : 'DIFFERENT'}`);
    process.exit(1);
  }
  console.log(`self-map ok: ${map.counts.screens} screens, ${map.counts.buttons} buttons, ${map.counts.bridges} bridges, ${map.counts.permissions} permissions`);
} else {
  writeFileSync(outJson, json);
  writeFileSync(outMd, md);
  console.log(`wrote ai-agent/selfmap.json and SELF.md: ${json.length} bytes`);
  console.log(JSON.stringify(map.counts));
}
