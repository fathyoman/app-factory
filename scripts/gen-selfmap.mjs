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
import { readFileSync, writeFileSync, existsSync, readdirSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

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

// الأزرار: العلامة كاملة، والاسم من aria-label أو title أو النص الظاهر، ولو مفيش من الدالة.
// الـid لازم يكون معرّف HTML صالح؛ أي حاجة فيها أقواس أو نقط أو مسافات هي نداء دالة، مش id.
const VALID_ID = /^[A-Za-z][A-Za-z0-9_-]*$/;
const stripTags = (t) => t.replace(/<[^>]*>/g, ' ').replace(/&[a-z#0-9]+;/g, ' ').replace(/\s+/g, ' ').trim();

// أقرب نص ظاهر حوالين العلامة: المفتاح اللي حد بيدوّر بيه، بدل رقم سطر في ملف مضغوط.
function nearKey(text, at, len) {
  const from = Math.max(0, at - 120);
  const around = stripTags(text.slice(from, at + len + 120));
  return around.slice(0, 90);
}

// نص ظاهر حقيقي قبل المكان: بين > و<، من غير أقواس أو رموز كود. ده اللي حد بيدوّر بيه.
function visibleNear(text, at) {
  const before = text.slice(Math.max(0, at - 500), at);
  const hits = [...before.matchAll(/>([^<>{}();=]{2,50})</g)].map((m) => m[1].trim()).filter(Boolean);
  return hits.length ? hits[hits.length - 1] : '';
}

const buttons = collect(page, /<button\b([^>]*)>([\s\S]*?)<\/button>/g, (m) => {
  const attrs = m[1];
  const idRaw = (attrs.match(/id="([^"]+)"/) || [])[1] || '';
  const id = VALID_ID.test(idRaw) ? idRaw : '';
  const handler = (attrs.match(/onclick="([^"]+)"/) || [])[1] || '';
  const aria = (attrs.match(/aria-label="([^"]+)"/) || [])[1] || '';
  const title = (attrs.match(/title="([^"]+)"/) || [])[1] || '';
  const inner = stripTags(m[2]);
  let label = aria || title || inner;
  if (!label && handler) {
    const fn = (handler.match(/^\s*([A-Za-z_$][\w$]*)\s*\(/) || [])[1];
    if (fn) label = 'زرار ' + fn;
  }
  if (!id && !label) return null;
  const near = visibleNear(page, m.index);
  const key = (label && !label.startsWith('زرار ') ? label : (near || handler || '')).slice(0, 60);
  return { kind: 'button', id: id || '(بلا id)', label, handler, where: key };
});

// الصفوف القابلة للضغط: مش <button> لكنها بتعمل نفس الحاجة (مكتبة الكتب، مواضيع الذاكرة، تحكم نوفا).
// كانت غايبة عن الخريطة، فسؤال «بتقري كتب؟» كان بيوصل لزرار تشخيص بدل مكتبة الكتب.
const rows = collect(page, /<div class="row"[^>]*?onclick="([^"]+)"[^>]*>/g, (m) => {
  const after = page.slice(m.index, m.index + 900);
  const t = (after.match(/<div class="t">([^<]+)<\/div>/) || [])[1] || '';
  const s = (after.match(/<div class="s">([^<]*)<\/div>/) || [])[1] || '';
  const label = stripTags(t);
  if (!label) return null;
  return { kind: 'button', id: '(بلا id)', label, handler: m[1], where: stripTags(s).slice(0, 60) || label };
});

// الشاشات: أي عنصر id بيستخدمه كود الفتح/الإظهار (dgOpen, openSettings, renderX) أو overlay/panel.

/* الأسماء العربية (تعليم الأب ٢٦ ديسمبر ٢٠٢٦): الجواب بيقول اسم عربي مفهوم، مش معرّف DOM ولا
   مسار ملف. الخريطة بتحتفظ بالـid للكود والبحث، و`ar` هو اللي بيتقال للمستخدم. اللي مش ليه
   اسم عربي مفهوم بيتشال من الجواب بدل ما يتقال. */
const AR_SCREEN = {
  main: 'الشاشة الرئيسية', settings: 'الإعدادات', drawer: 'القائمة الجانبية',
  vsPanel: 'حالة الأصوات', vlPanel: 'قايمة الأصوات', nvStBox: 'المساحة والتخزين',
  forgePage: 'صناعة الأدوات', toolPage: 'صفحة الأداة', skPage: 'المهارات',
  selfOwnerBox: 'المكتبة والممنوع', memPage: 'الذاكرة', camBox: 'الكاميرا',
  brPage: 'جسر الأجهزة', brAdvBox: 'الإقران والاتصال اليدوي', bkPage: 'الموافقات',
  dgBox: 'ملخص اليوم', camVid: 'شاشة الكاميرا', live: 'الشاشة الحية',
};
const AR_BRIDGE = {
  NovaVoice: 'الصوت والكلام', NovaAvatar: 'الأفاتار', NovaTg: 'تيليجرام',
  NovaTheme: 'المظهر', NovaBrain: 'الدماغ اللي على الموبايل', NovaDesktop: 'الكمبيوتر',
  NovaRecall: 'الاسترجاع من الكلام', NovaMemory: 'الذاكرة', NovaApk: 'تسطيب الحزم',
  NovaVision: 'الرؤية', NovaKnowledge: 'المعرفة', NovaSelfLog: 'سجل النفس',
  NovaContract: 'العقود والاتفاقات', NovaBridge: 'الجسر العام', NovaBand: 'الشريط الحيّ (التقدّم)',
  NovaLifecycleNative: 'دورة حياة التطبيق', VoiceMode: 'وضع السماع', NativeTts: 'النطق',
};

/* أسماء الصلاحيات بالعربي: الجواب مايقولش android.permission.CAMERA ولا CAMERA. */
const AR_PERMISSION = {
  INTERNET: 'الإنترنت', REQUEST_INSTALL_PACKAGES: 'تسطيب الحزم', ACCESS_NETWORK_STATE: 'حالة الشبكة',
  POST_NOTIFICATIONS: 'الإشعارات', VIBRATE: 'الاهتزاز', SET_ALARM: 'ضبط المنبه',
  USE_BIOMETRIC: 'البصمة', SCHEDULE_EXACT_ALARM: 'المنبه الدقيق', CAMERA: 'الكاميرا',
  RECORD_AUDIO: 'تسجيل الصوت', FOREGROUND_SERVICE_MEDIA_PROJECTION: 'تصوير الشاشة في الخلفية',
  FOREGROUND_SERVICE_MICROPHONE: 'الميك في الخلفية', RECEIVE_BOOT_COMPLETED: 'التشغيل مع البوت',
  READ_MEDIA_AUDIO: 'قراية الصوتيات', ACCESS_FINE_LOCATION: 'الموقع الدقيق',
  ACCESS_COARSE_LOCATION: 'الموقع التقريبي', WRITE_EXTERNAL_STORAGE: 'الكتابة على التخزين',
  QUERY_ALL_PACKAGES: 'شوف التطبيقات المتسطبة', WAKE_LOCK: 'منع النوم',
  FOREGROUND_SERVICE: 'خدمة في الخلفية', FOREGROUND_SERVICE_DATA_SYNC: 'مزامنة في الخلفية',
  FOREGROUND_SERVICE_SPECIAL_USE: 'خدمة خاصة في الخلفية', SYSTEM_ALERT_WINDOW: 'الرسم فوق التطبيقات',
  READ_CONTACTS: 'قراية جهات الاتصال', READ_CALENDAR: 'قراية التقويم', READ_MEDIA_IMAGES: 'قراية الصور',
  READ_MEDIA_VIDEO: 'قراية الفيديو', MANAGE_EXTERNAL_STORAGE: 'إدارة كل الملفات',
  REQUEST_IGNORE_BATTERY_OPTIMIZATIONS: 'استثناء من توفير البطارية',
};
const screens = collect(page, /id="([A-Za-z][A-Za-z0-9_-]*(?:Box|Panel|Sheet|Screen|Overlay|Modal|Menu|Dialog|Page))"/g,
  (m) => ({ kind: 'screen', id: m[1], label: m[1], where: nearKey(page, m.index, m[0].length) }));

/* الشاشات اللي بتتفتح بدالة openX: العنصر اللي أول حاجة الدالة بتقراه هو الشاشة.
   السبب: الإعدادات والقائمة الجانبية والشاشة الحية مش أسماؤهم على نمط *Box/*Panel، فكانوا بره
   الخريطة — يعني «فين الإعدادات؟» مكانش ليه جواب. الاسم الظاهر مكتوب بإيد، والباقي من اسم الدالة. */
const OPEN_SCREEN_LABELS = { settings: 'الإعدادات', live: 'الشاشة الحية', drawer: 'القائمة الجانبية', camVid: 'شاشة الكاميرا' };
const openScreens = (() => {
  const out = [];
  for (const m of page.matchAll(/function (open[A-Z][A-Za-z]*)\(/g)) {
    /* ٢٤ ديسمبر: كان ٤٠٠ حرف. أول ما اتضافت بوابة موافقة في openLive، أول getElementById
       طلع بره النافذة فالشاشة الحية اختفت من الخريطة. النافذة بقت ٧٠٠ عشان أي حارس صغير
       ميشيلش شاشة من الخريطة. */
    const body = page.slice(m.index, m.index + 700);
    const idMatch = body.match(/getElementById\(['"]([\w-]+)['"]\)/);
    if (!idMatch) continue;
    out.push({
      kind: 'screen',
      id: idMatch[1],
      label: OPEN_SCREEN_LABELS[idMatch[1]] || m[1],
      where: pagePath + ':' + lineOf(page, m.index),
      opensWith: m[1],
      line: lineOf(page, m.index),
    });
  }
  return out;
})();

/* شاشة واحدة لكل id: اللي جاية من النمط الأول بتحتفظ بوصفها، والباقي بيتضاف. */
const allScreens = (() => {
  const byId = new Map();
  for (const sc of screens) byId.set(sc.id, sc);
  for (const sc of openScreens) if (!byId.has(sc.id)) byId.set(sc.id, sc);
  return [...byId.values()];
})();

// كل زرار بيتحط تحت أقرب شاشة قبله في الملف؛ اللي قبل أي شاشة → الشاشة الرئيسية.
/* الاسم العربي على كل شاشة (بيتقال للمستخدم)، والـid بيفضل للكود والبحث. */
for (const sc of allScreens) {
  if (AR_SCREEN[sc.id]) sc.ar = AR_SCREEN[sc.id];
}

const screensWithButtons = (() => {
  const marks = [];
  for (const sc of allScreens) {
    const at = page.indexOf('id="' + sc.id + '"');
    if (at >= 0) marks.push({ at, id: sc.id });
  }
  marks.sort((a, b) => a.at - b.at);
  const byId = new Map(allScreens.map((sc) => [sc.id, { ...sc, buttons: [] }]));
  const main = { kind: 'screen', id: 'main', label: 'الشاشة الرئيسية', ar: 'الشاشة الرئيسية', where: 'أول الصفحة', buttons: [] };
  for (const b of buttons) {
    const at = page.indexOf(b.where.slice(0, 30));
    let owner = main;
    for (const mk of marks) if (at < 0 || mk.at <= at) owner = byId.get(mk.id) || main;
    owner.buttons.push(b.id === '(بلا id)' ? b.label : b.id);
  }
  return [...byId.values(), main];
})();

// الجسور من الصفحة: كل اسم بيدخل من أندرويد (window.X أو Android.X أو NovaX.y)
const pageBridges = new Set();
for (const m of page.matchAll(/\b(Nova[A-Z][A-Za-z]*|Android)\s*\./g)) pageBridges.add(m[1]);

// مفاتيح التخزين المحلي: كل مفتاح بتقراه أو بتكتبه الصفحة
/* أسماء عربية مكتوبة بإيد للإعدادات اللي حد بيسأل عنها فعلًا. المفتاح الخام (aiBrainTier) مش اسم
   حد بيدوّر بيه، وبيتحط بين قوسين عشان يفضل ظاهر للمراجعة. */
const SETTING_LABELS = {
  aiBrainTier: 'حجم الموديل اللي بيشتغل',
  aiModelMode: 'وضع الموديل (تلقائي/محلي/سحابي)',
  novaOffline: 'الوضع بدون نت',
  aiVoice: 'صوت نوفا',
  aiVoiceSrc: 'مصدر الصوت',
  aiTtsModel: 'موديل الكلام',
  aiDeviceVoice: 'صوت الموبايل',
  aiNatural: 'الصوت الناعم',
  aiKemetone: 'الصوت المصري',
  aiKemetoneTone: 'نبرة الصوت المصري',
  arzSpeed: 'سرعة الكلام المصري',
  aiProvider: 'مزود الذكاء',
  geminiKey: 'مفتاح Gemini',
  groqKey: 'مفتاح Groq',
  orKey: 'مفتاح OpenRouter',
  ghPat: 'مفتاح GitHub',
  geminiModel: 'موديل Gemini',
  groqModel: 'موديل Groq',
  orModel: 'موديل OpenRouter',
  customUrl: 'سيرفر Ollama',
  customModel: 'موديل السيرفر',
  customKey: 'مفتاح السيرفر',
  aiMemPause: 'وقف الذاكرة مؤقتًا',
  novaCloudMemoryConsent: 'موافقة الذاكرة السحابية',
  aiAdhkar: 'الأذكار',
  aiAdhkarM: 'أذكار المساء',
  aiAdhkarE: 'أذكار الصباح',
  aiPray: 'تنبيه الصلاة',
  aiMorning: 'ملخص الصبح',
  aiDiagLog: 'سجل التشخيص',
  novaDiag: 'التشخيص',
  nvTheme: 'شكل التطبيق',
  aiQT: 'التكلم السريع',
  aiWake: 'كلمة التنبيه',
  aiAsrOffer: 'موديل التفريغ',
  aiBargeIn: 'المقاطعة بالكلام',
  aiRumble: 'فلتر الهدير',
  aiDry: 'وضع التجربة',
  aiSkills: 'المهارات',
  aiCustomSkills: 'مهارات فتحي',
  nvLock: 'القفل',
  aiDebug: 'وضع التطوير',
};

const settings = [...new Set([...page.matchAll(/localStorage\.(?:getItem|setItem|removeItem)\('([^']+)'/g)].map((m) => m[1]))]
  .sort()
  .map((key) => ({ kind: 'setting', id: key, label: SETTING_LABELS[key] ? (SETTING_LABELS[key] + ' (' + key + ')') : key, where: pagePath }));

// ---- الويدجت: سطح بره التطبيق ----
/* الويدجت مش شاشة في الصفحة ومش زرار، وكان غايب من الخريطة خالص: «فين الويدجت؟» كانت بترجّع
   «مش في الخريطة» وهو موجود ومتركّب. سطره بيقول حالته بس — القاعدة إنه ما يعرضش كلام حد. */
const widgetProvider = 'app/src/main/java/com/builder/htmlapp/NovaWidget.java';
const widgetLayout = 'app/src/main/res/layout/nova_widget.xml';
const quickTileProvider = 'app/src/main/java/com/builder/htmlapp/NovaQuickTalkTileService.java';
read(widgetProvider);
read(widgetLayout);
read(quickTileProvider);
const parts = [
  { kind: 'part', id: 'NovaWidget', label: 'الويدجت اللي على شاشة القفل — حالة بس (جاهزة / بتفكر + ثواني / خلصت)', where: widgetProvider },
  { kind: 'part', id: 'nova_widget', label: 'شكل الويدجت اللي بيتحط على الشاشة', where: widgetLayout },
  { kind: 'part', id: 'NovaQuickTalkTileService', label: 'بلاطة نوفا في الإعدادات السريعة — تفتح الكلام السريع', where: quickTileProvider },
];

// ---- الأدوات: من جدول الأدوات في الصفحة نفسه، مش من قايمة مكتوبة بإيد ----
/* السبب: الخريطة كانت بتوصف الشاشات والجسور والصلاحيات، ومش بتوصف الأدوات نفسها — فسؤال
   «عندك أداة اتصال؟» كان بيتجاوب من الحد («مفيش اتصال») حتى بعد ما الاتصال بقى موجود. الأداة
   بتتقرا من `var TOOLS` بنفس النمط الثابت، والمرادفات المصرية بتتحط في EGY_KEYS تحت بإيد. */
const toolsBlock = (() => {
  const at = page.indexOf('var TOOLS=[{function_declarations:[');
  const end = page.indexOf(']}];', at);
  if (at < 0 || end < 0) return '';
  return page.slice(at, end);
})();
const toolsAt = page.indexOf('var TOOLS=[{function_declarations:[');
const tools = [...toolsBlock.matchAll(/\{name:'([a-z_0-9]+)',description:'/g)].map((m) => {
  const from = toolsAt + m.index + m[0].length;
  const to = page.indexOf("',parameters:", from);
  const text = to > from ? page.slice(from, to) : '';
  return {
    kind: 'tool',
    id: m[1],
    label: text.slice(0, 120),
    line: lineOf(page, toolsAt + m.index),
    where: `${pagePath}:{line}`,
  };
});

// ---- أندرويد: الجسور والصلاحيات ----
const activity = read('app/src/main/java/com/builder/htmlapp/MainActivity.java');
const activityPath = 'app/src/main/java/com/builder/htmlapp/MainActivity.java';

/* الجسور: كل نداء addJavascriptInterface، مش اللي بيتعمل بـnew بس.
   السبب: NovaBrain (الموديل) وNovaVoice (الصوت) بيتعملوا كمتغيّر أو كائن داخلي، فكانوا بره الخريطة —
   يعني «عندك موديل؟» و«صوتك بتاع مين؟» مكانوش بيوصلوا للجسر الحقيقي. */
/* سكانر بيتخطى النصوص والتعليقات وحروف الـchar.
   السبب (٣٠ ديسمبر): كائن الجسر «Android» طوله ~٢٢٠٠ سطر، وفيه علامات تنصيص وأقواس جوه نصوص
   وتعليقات. الموازنة الساذجة كانت بتتلخبط، فـcallArgs ترجّع ٢٥٠ ألف حرف بدل جسم الكائن،
   والجسر كله (١٢٠+ دالة) يتشال من الخريطة بصمت و`--check` يفضل أخضر. */
function codeMask(text) {
  const out = text.split('');
  const blank = (from, to) => { for (let k = from; k < to && k < out.length; k++) { if (out[k] !== '\n') out[k] = ' '; } };
  for (let i = 0; i < text.length; i++) {
    const c = text[i], d = text[i + 1];
    if (c === '/' && d === '/') { let j = text.indexOf('\n', i); if (j < 0) j = text.length; blank(i, j); i = j; continue; }
    if (c === '/' && d === '*') { let j = text.indexOf('*/', i + 2); j = j < 0 ? text.length : j + 2; blank(i, j); i = j - 1; continue; }
    if (c === '"' && d === '"' && text[i + 2] === '"') { let j = text.indexOf('"""', i + 3); j = j < 0 ? text.length : j + 3; blank(i, j); i = j - 1; continue; }
    if (c === '"' || c === "'") {
      let j = i + 1;
      while (j < text.length) {
        if (text[j] === '\\') { j += 2; continue; }
        if (text[j] === c) { j++; break; }
        if (text[j] === '\n' && c === "'") { break; }
        j++;
      }
      blank(i, j); i = j - 1; continue;
    }
  }
  return out.join('');
}

function callArgs(text, openParen, masked) {
  const scan = masked || codeMask(text);
  let depth = 0;
  for (let i = openParen; i < text.length; i++) {
    const c = scan[i];
    if (c === '(') depth++;
    else if (c === ')') { depth--; if (depth === 0) return text.slice(openParen + 1, i); }
  }
  return '';
}

/* الاسم الكامل للصنف: الخريطة اللي بتسمّي جسر باسم ناقص بتضلّل اللي بيقراها بعدين.
   بنبني فهرس اسم-ملف → اسم كامل مرة واحدة من شجرة المصدر (سطر package في الملف نفسه). */
const _fqnIndex = (() => {
  const idx = new Map();
  const stack = ['app/src/main/java'];
  while (stack.length) {
    const dir = stack.pop();
    let entries = [];
    try { entries = readdirSync(join(root, dir), { withFileTypes: true }); } catch (_) { continue; }
    for (const e of entries) {
      const rel = dir + '/' + e.name;
      if (e.isDirectory()) { stack.push(rel); continue; }
      const m = e.name.match(/^([A-Za-z_$][\w$]*)\.(kt|java)$/);
      if (!m) continue;
      try {
        const src = readFileSync(join(root, rel), 'utf8');
        const pm = src.match(/^\s*package\s+([\w.]+)/m);
        if (pm) idx.set(m[1], pm[1] + '.' + m[1]);
      } catch (_) {}
    }
  }
  return idx;
})();
function fqn(simple) {
  if (!simple || simple.indexOf('.') >= 0 || simple.startsWith('(')) return simple;
  return _fqnIndex.get(simple) || simple;
}

function bridgeClass(activityText, expr) {
  const e = expr.trim();
  const direct = e.match(/^new\s+([\w.]+)\s*\(/);
  if (direct) return direct[1] === 'Object' ? '(كائن داخلي)' : fqn(direct[1]);
  if (!/^[A-Za-z_$][\w$]*$/.test(e)) return '';
  const decl = activityText.match(new RegExp('([A-Za-z_$][\\w$.]*)\\s+' + e + '\\s*[=;]'));
  if (decl) {
    const t = decl[1];
    if (t !== 'final' && t !== 'return' && t !== 'new') return fqn(t);
  }
  const assign = activityText.match(new RegExp(e + '\\s*=\\s*new\\s+([\\w.]+)\\('));
  if (assign) return assign[1] === 'Object' ? '(كائن داخلي)' : fqn(assign[1]);
  const factory = activityText.match(new RegExp(e + '\\s*=\\s*([A-Z][\\w.]*)\\.'));
  if (factory) return fqn(factory[1]);
  const reflect = activityText.match(new RegExp('Class\\.forName\\("([\\w.$]+)"\\)[\\s\\S]{0,500}?' + e));
  if (reflect) return reflect[1];
  return '';
}

/* جسم الصنف الداخلي: `private final class X { ... }` جوه النشاط. جسر زي NovaLifecycleNative
   مالوش ملف لوحده، فطرقه كانت بتطلع صفر. */
function classBody(text, masked, name) {
  const at = masked.search(new RegExp('class\\s+' + name + '\\b'));
  if (at < 0) return '';
  const open = masked.indexOf('{', at);
  if (open < 0) return '';
  let depth = 0;
  for (let i = open; i < masked.length; i++) {
    if (masked[i] === '{') depth++;
    else if (masked[i] === '}') { depth--; if (depth === 0) return text.slice(open + 1, i); }
  }
  return '';
}

const ACTIVITY_MASK = codeMask(activity);

/* عدد النداءات الحقيقية: من الكود بس، مش من التعليقات (في تعليق في الملف بيشرح النداء نفسه). */
const registrationCount = (ACTIVITY_MASK.match(/addJavascriptInterface\s*\(/g) || []).length;

/* الجسور اللي مصدرها بيتبنى وقت البناء: مسموحة بالاسم الصريح بس.
   الثغرة اللي اتلقطت في مراجعة #134: أي جسر كلاسه مش موجود في الشجرة كان بيعدّي بصفر دالة
   و`exit 0` — يعني FQN غلط في النداء كان بيسكت الحاجز بدل ما يفشّله. */
const EXTERNAL_BRIDGES = new Set(['NativeTts']);

/* الجسر اللي بيتسجّل بـClass.forName(...) مصدره مش في الشجرة بطبيعته (بيتحقن وقت البناء). */
function fromReflection(expr) {
  const e = String(expr || '');
  if (!/^[A-Za-z_$][\w$]*$/.test(e)) return false;
  return new RegExp('Class\\.forName\\("[\\w.$]+"\\)[\\s\\S]{0,500}?' + e).test(activity);
}

const METHOD_RE = /@JavascriptInterface\s+(?:public\s+)?[\w<>\[\], .?]+\s+(\w+)\s*\(/g;

const bridges = (() => {
  const out = [];
  const re = /addJavascriptInterface\s*\(/g;
  let m;
  while ((m = re.exec(ACTIVITY_MASK)) !== null) {
    const open = ACTIVITY_MASK.indexOf('(', m.index);
    const args = callArgs(activity, open, ACTIVITY_MASK);
    if (!args) continue;
    const quoted = args.match(/,\s*"([^"]+)"\s*$/);
    if (!quoted) continue;
    const expr = args.slice(0, args.length - quoted[0].length).trim();
    if (!expr) continue;
    out.push({
      kind: 'bridge',
      id: quoted[1],
      label: quoted[1],
      java: bridgeClass(activity, expr) || '(غير معروف)',
      line: lineOf(activity, m.index),
      where: `${activityPath}:{line}`,
      _expr: expr,
      _args: args,
    });
  }
  return out;
})();

/* الحاجز: عدد الجسور اللي طلعت في الخريطة لازم يساوي عدد النداءات في الكود.
   من غيره، أي جسر بيتوه بيختفي من الخريطة والبناء يفضل أخضر (وده اللي حصل مع Android). */
if (bridges.length !== registrationCount) {
  const found = new Set(bridges.map((b) => b.id));
  const lost = [];
  const re2 = /addJavascriptInterface\s*\(/g;
  let m2;
  while ((m2 = re2.exec(ACTIVITY_MASK)) !== null) {
    const open = ACTIVITY_MASK.indexOf('(', m2.index);
    const args = callArgs(activity, open, ACTIVITY_MASK);
    const name = (String(args).match(/,\s*"([^"]+)"\s*$/) || [])[1] || '';
    if (!name || !found.has(name)) lost.push(`${name || '(بلا اسم)'}@${lineOf(activity, m2.index)}`);
  }
  console.error(`self-map bridge coverage: ${registrationCount} addJavascriptInterface calls in ${activityPath}, ${bridges.length} bridges in the map`);
  if (lost.length) console.error('  lost: ' + lost.join(', '));
  console.error('  a bridge that is registered but not in the map is invisible to every check that reads the map');
  process.exit(1);
}

// طرق كل جسر: من ملف الصنف، أو من جسم الكائن المكتوب في النداء، أو من الصنف الداخلي.
const bridgeMethods = {};
for (const b of bridges) {
  if (AR_BRIDGE[b.id]) b.ar = AR_BRIDGE[b.id];

  const file = 'app/src/main/java/' + b.java.replace(/\./g, '/') + '.kt';
  const javaFile = 'app/src/main/java/' + b.java.replace(/\./g, '/') + '.java';
  const path = existsSync(join(root, file)) ? file : existsSync(join(root, javaFile)) ? javaFile : null;
  let names = [];
  let from = path;
  if (path) {
    const src = read(path);
    names = [...src.matchAll(METHOD_RE)].map((x) => x[1]);
  }
  /* كائن مجهول مكتوب جوه النداء: طرقه في نص الوسائط نفسه. */
  if (!names.length) {
    const inline = [...String(b._args || '').matchAll(METHOD_RE)].map((x) => x[1]);
    if (inline.length) { names = inline; from = activityPath; }
  }
  /* صنف داخلي في النشاط: جسمه من نفس الملف. */
  if (!names.length && b.java && b.java.indexOf('.') < 0 && b.java !== '(كائن داخلي)') {
    const body = classBody(activity, ACTIVITY_MASK, b.java);
    if (body) {
      const inner = [...body.matchAll(METHOD_RE)].map((x) => x[1]);
      if (inner.length) { names = inner; from = activityPath; }
    }
  }
  /* متغيّر معرّف قبل النداء: `final Object novaVoice = new Object() { ... }` — جسمه في مكان تاني. */
  if (!names.length && /^[A-Za-z_$][\w$]*$/.test(String(b._expr || ''))) {
    const decl = new RegExp('Object\\s+' + b._expr + '\\s*=\\s*new\\s+Object\\s*\\(\\s*\\)\\s*\\{');
    const dm = decl.exec(ACTIVITY_MASK);
    if (dm) {
      const open = ACTIVITY_MASK.indexOf('{', dm.index + dm[0].length - 1);
      let depth = 0;
      for (let i = open; i < ACTIVITY_MASK.length; i++) {
        if (ACTIVITY_MASK[i] === '{') depth++;
        else if (ACTIVITY_MASK[i] === '}') {
          depth--;
          if (depth === 0) {
            const objBody = activity.slice(open + 1, i);
            const objMethods = [...objBody.matchAll(METHOD_RE)].map((x) => x[1]);
            if (objMethods.length) { names = objMethods; from = activityPath; }
            break;
          }
        }
      }
    }
  }
  const externalOk = EXTERNAL_BRIDGES.has(b.id) || fromReflection(b._expr);
  if (names.length) bridgeMethods[b.id] = { path: from, methods: [...new Set(names)] };
  else if (!from && externalOk) b.methodsExternal = true;  /* مصدره بره الشجرة — مسموح بالاسم */
  else b.unreadable = true;                                /* جسم مش موجود ومش مسموح، أو موجود ومقريش */
  delete b._expr;
  delete b._args;
}

/* حاجز تاني: أي جسر اتقرأ جسمه (ملف أو كائن أو صنف داخلي) وطلع صفر دالة = عيب في القراية.
   الوحيد المسموح بصفر هو جسر بيتبني وقت البناء من مصدر مش في الشجرة (NativeTts من native-tts/). */
const emptyRead = bridges.filter((b) => b.unreadable);
if (emptyRead.length) {
  console.error('self-map bridge methods: no readable body for ' + emptyRead.map((b) => `${b.id} (${b.java})`).join(', '));
  console.error('  a bridge whose class is not in the tree is allowed by name only: ' + [...EXTERNAL_BRIDGES].join(', ') + ', or one registered through Class.forName');
  process.exit(1);
}
for (const b of bridges) {
  if (b.methodsExternal) console.log(`self-map: ${b.id} — its source is built outside the tree, so it has no method list (allowed by name)`);
}
for (const b of bridges) { delete b.unreadable; delete b.methodsExternal; }

const manifest = read('app/src/main/AndroidManifest.xml');
const manifestPath = 'app/src/main/AndroidManifest.xml';
const permissions = collect(manifest, /<uses-permission[^>]*android:name="([^"]+)"/g, (m) => ({
  kind: 'permission',
  id: m[1].split('.').pop(),
  label: m[1],
  where: `${manifestPath}:{line}`,
}));
for (const pm of permissions) {
  if (AR_PERMISSION[pm.id]) pm.ar = AR_PERMISSION[pm.id];
}

// ---- الموديلات: أصول بيحمّلها الكود أو البناء ----
const modelFiles = [
  ['ocr/rec.onnx', 'عارض قراءة السطور العربي (arabic-ocr-nano) — في نسخة التطوير بس'],
  ['ocr/vocab.json', 'مفردات عارض القراءة'],
  ['arz-esp.zip', 'صوت مصري (espeak-ng arz)'],
];
const models = modelFiles.map(([id, label]) => ({ kind: 'model', id, label, where: 'app/src/main/assets/' + id }));

// ---- الأدوات اللي نوفا بتصنعها بنفسها (القوالب) ----
// الكتالوج بيتقرا من الملف اللي التطبيق بيشغّله فعلًا (ai-agent/nova-forge.js)، مش مكتوب هنا بإيد.
// يعني أي قالب جديد بيظهر في الخريطة بحكم البناء، و`--check` بيفشل لو الملف المتولّد ما اتحدّثش.
// الأدوات نفسها بتتولد وقت التشغيل في localStorage، فالخريطة بتقول مكانها وقوالبها، والصفحة
// بتقرا السجل الحقيقي لما تتسأل.
await import(pathToFileURL(join(root, 'ai-agent/nova-forge.js')).href);
const FORGE = globalThis.NovaForge;
if (!FORGE || !Array.isArray(FORGE.TEMPLATES)) { throw new Error('nova-forge.js did not expose its templates'); }
const forgeTemplates = FORGE.TEMPLATES.map((t) => ({
  kind: 'template',
  id: t.id,
  label: t.name,
  icon: t.icon,
  for: t.blurb,
  slots: t.slots.slice(),
  where: 'ai-agent/nova-forge.js',
}));
const customTools = {
  kind: 'customTools',
  label: 'أدوات بتتصنع من كلامه وقت التشغيل (قوالب جاهزة، مش كود)',
  storage: FORGE.TOOLS_KEY,
  state: FORGE.STATE_KEY,
  madeBy: FORGE.MADE_BY,
  max: FORGE.MAX_TOOLS,
  templates: forgeTemplates,
};

// ---- الحدود: اللي مش موجود، مكتوب صريح ----
// كل سطر هنا لازم يبقى له سبب في الكود: إما الموديل مش في نسخة الإصدار، أو الجسر مش مسجّل.
const boundaries = [
  {
    id: 'no-reader-in-release',
    short: 'قراية الصور في نسخة الإصدار',
    label: 'قراءة الصور مش في نسخة الإصدار (الموديل بيتحمّل في build-debug بس)',
    because: 'build-native.yml مابينزّلش ocr/rec.onnx، وOcrWiringTest بيتأكد من غيابه في الإصدار',
  },
  {
    id: 'no-transcription-model',
    short: 'تفريغ صوتي محلي',
    label: 'مفيش موديل تفريغ صوتي محلي (التفريغ محتاج تنزيل ٦٩ ميجا)',
    because: 'الصفحة بتقول «نزّل موديل التفريغ (69 ميجا)» — يعني مش موجود افتراضيًا',
  },
  {
    id: 'no-calls',
    short: 'مكالمة بتطلع لوحدها',
    label: 'مفيش اتصال بيطلع من غير ما تدوس «اتصال» بنفسك، ومفيش رسايل بتتبعت من غير ما تدوس إرسال',
    because: 'جسر الاتصال بيفتح شاشة الاتصال (ACTION_DIAL) بس والصفحة بتقول «هو اللي يدوس»، والمكالمة الفعلية (ACTION_CALL) مقفولة إلا لو صلاحية الاتصال ممنوحة والبوابة سألته ووافق',
  },
];

// ---- المرادفات المصرية: مكتوبة بإيد، مش مولّدة ----
// السبب: فتحي بيسأل «عندك كاميرا؟» مش «CAMERA»، و«فين بتخزني كلامي؟» مش «NovaRecall». الأداة كانت
// بتدوّر على الاسم الحرفي بس، فكانت بترجّع «مش في الخريطة» على حاجات موجودة. الكلمات دي بتتحط جوه
// الخريطة نفسها (keys)، فبتوصل لأي حد بيقرا الملف: الصفحة وأي كود تاني.
const KIND_KEYS = {
  screens: ['شاشة', 'صفحة', 'واجهة'],
  buttons: ['زرار', 'زر'],
  bridges: ['جسر'],
  permissions: ['صلاحية', 'إذن', 'تصريح'],
  /* الإعدادات من غير كلمة عامة: «إعداد» و«مفتاح» كانوا بيتحطوا على الـ105 إعداد كلهم، فسؤال
     «فين إعداد المفتاح؟» كان بيرجّع الأذكار بثقة (كلهم score متساوي والترتيب هو اللي بيحكم).
     الاسم العربي لكل إعداد بقى هو اللي بيوصّله. */
  settings: [],
  models: ['موديل', 'مودل', 'دماغ', 'عقل'],
  boundaries: ['حدود', 'ناقص', 'مش عندي'],
  parts: ['ويدجت', 'widget'],
  /* الأدوات من غير كلمة عامة: «أداة» على الـ83 كلهم بترجّع أول واحد في القايمة بثقة، زي درس
     الإعدادات. اللي بيوصّل للأداة هو مرادفها المكتوب بإيد تحت، أو اسمها. */
  tools: [],
};

const EGY_KEYS = [
  { kind: 'permissions', id: /CAMERA/, keys: ['كاميرا', 'كاميره', 'تصوير', 'صورة', 'صور'] },
  { kind: 'permissions', id: /RECORD_AUDIO/, keys: ['صوت', 'مايك', 'ميكروفون', 'تسجيل', 'كلام'] },
  { kind: 'permissions', id: /^INTERNET$/, keys: ['نت', 'انترنت', 'شبكة'] },
  { kind: 'permissions', id: /BLUETOOTH|NFC/, keys: ['بلوتوث', 'قريب'] },
  { kind: 'permissions', id: /LOCATION|ACCESS_FINE|ACCESS_COARSE/, keys: ['مكان', 'موقع', 'فين'] },
  { kind: 'permissions', id: /CONTACTS/, keys: ['جهات', 'ارقام', 'ناس'] },
  { kind: 'permissions', id: /CALENDAR/, keys: ['معاد', 'مواعيد', 'كالندر'] },
  { kind: 'permissions', id: /SMS|PHONE_STATE|CALL/, keys: ['اتصال', 'مكالمه', 'رسايل'] },
  { kind: 'permissions', id: /NOTIFICATION/, keys: ['تنبيه', 'اشعار'] },
  { kind: 'permissions', id: /SYSTEM_ALERT_WINDOW|OVERLAY/, keys: ['فوق', 'شاشة'] },
  { kind: 'permissions', id: /(READ|WRITE)_(EXTERNAL|MEDIA)|MANAGE_EXTERNAL/, keys: ['ملفات', 'تخزين', 'حفظ'] },
  { kind: 'permissions', id: /FOREGROUND_SERVICE/, keys: ['خدمة', 'شغالة'] },
  { kind: 'permissions', id: /POST_NOTIFICATIONS/, keys: ['تنبيه', 'اشعار'] },
  { kind: 'bridges', id: /NovaRecall/, keys: ['ذاكرة', 'بتخزني', 'بتفتكري', 'كلامي', 'افتكر', 'حفظ'] },
  /* طبقة الذاكرة المستقلة: الفهرس الدلالي. كلماتها غير كلمات جسر النسخة النصية. */
  { kind: 'bridges', id: /^NovaMemory$/, keys: ['ذاكرة', 'بتفتكري', 'فاكر', 'نسيان', 'فيكتور', 'دلالي'] },
  /* بوابة الـAPK: الفحص قبل التسطيب. */
  { kind: 'bridges', id: /^NovaApk$/, keys: ['apk', 'نسخة', 'تسطيب', 'تحديث', 'فحص'] },
  { kind: 'bridges', id: /NovaBrain/, keys: ['موديل', 'دماغ', 'عقل', 'رد', 'اوفلاين', 'بدون نت'] },
  { kind: 'bridges', id: /^NovaVoice$/, keys: ['صوت', 'كلام', 'تتكلمي', 'سمع', 'مصري'] },
  /* جسر «نوفا سامعاك» (حزمة سلمى، ٢٦ ديسمبر): الخدمة اللي بتسمع من غير «يا نوفا».
     من غير مرادفات، الجسر مش بيتوصل بأي كلمة مصرية والفحص بيوقّع. */
  { kind: 'bridges', id: /^VoiceMode$/, keys: ['سماع', 'سامعاك', 'سمعني', 'ميك', 'دايم', 'جسر'] },
  { kind: 'bridges', id: /^NativeTts$/, keys: ['صوت', 'كلام', 'الجهاز'] },
  { kind: 'bridges', id: /^NovaTg$/, keys: ['تليجرام', 'رسايل'] },
  { kind: 'bridges', id: /^NovaTheme$/, keys: ['مظهر', 'لون', 'شكل'] },
  { kind: 'bridges', id: /^NovaAvatar$/, keys: ['صورة', 'وش'] },
  { kind: 'bridges', id: /^NovaBridge$/, keys: ['تحكم', 'الوصول', 'شاشة', 'ادوات'] },
  { kind: 'bridges', id: /NovaLifecycleNative/, keys: ['حياة', 'خلفية', 'دورة'] },
  { kind: 'bridges', id: /NovaVision/, keys: ['صور', 'قراية', 'اقرا', 'شوف', 'كاميرا', 'ocr'] },
  { kind: 'bridges', id: /NovaKnowledge/, keys: ['كتب', 'كتاب', 'مكتبة', 'سلمى', 'بحث', 'مقاطع'] },
  { kind: 'bridges', id: /NovaVoice/, keys: ['صوت', 'كلام', 'تتكلمي', 'سمع'] },
  { kind: 'bridges', id: /NovaBand/, keys: ['شريط', 'ستاتس', 'حالة'] },
  { kind: 'bridges', id: /NovaSelfLog/, keys: ['تشخيص', 'لوج', 'سجل'] },
  { kind: 'bridges', id: /NovaContract/, keys: ['عقد', 'اتفاق'] },
  { kind: 'bridges', id: /NovaDesktop/, keys: ['كمبيوتر', 'الكمبيوتر', 'ديسكتوب', 'امر', 'نفّذ'] },
  /* الجسر العام: كل نداء «Android.اسم» في الصفحة (توست، صوت، تنبيه، مايك، مشاركة، فتح تطبيق،
     حفظ ملف، إشعار، بطارية، فلاش، نسخ). كان غايب عن الخريطة كلها، فسؤال «عندك تنبيه؟» أو
     «بتعرف تفتح تطبيق؟» مكانش بيلاقي الجسر اللي بينفذهم فعلًا. */
  { kind: 'bridges', id: /^Android$/, keys: ['تحكم', 'أوامر', 'صوت', 'كلام', 'مايك', 'ميكروفون', 'سمع', 'تنبيه', 'منبه', 'تذكير', 'إشعار', 'رسالة', 'واتساب', 'اتصال', 'كاميرا', 'مشاركة', 'نسخ', 'فتح', 'تطبيق', 'شاشة', 'فلاش', 'لمبة', 'قفل', 'بطارية', 'صلاة', 'أذان', 'ملف', 'حفظ', 'تنزيل', 'صلاحية'] },
  { kind: 'models', id: /rec\.onnx|vocab\.json/, keys: ['قراية', 'صور', 'اقرا', 'ocr'] },
  { kind: 'models', id: /arz-esp/, keys: ['صوت', 'مصري', 'كلام'] },
  { kind: 'buttons', label: /بدون نت|offline/i, keys: ['بدون نت', 'اوفلاين', 'انترنت', 'نت'] },
  { kind: 'buttons', label: /موديل/, keys: ['موديل', 'دماغ', 'عقل', 'تنزيل', 'تحميل'] },
  { kind: 'buttons', label: /كاميرا|صورة|attachment|مرفق/i, keys: ['كاميرا', 'صورة', 'تصوير', 'مرفق'] },
  { kind: 'buttons', label: /ذاكرة/, keys: ['ذاكرة', 'كلامي', 'بتخزني'] },
  { kind: 'buttons', label: /تشخيص/, keys: ['تشخيص', 'لوج', 'سجل'] },
  { kind: 'buttons', label: /صوت|كلام|فويس/i, keys: ['صوت', 'كلام', 'تتكلمي'] },
  { kind: 'buttons', label: /تفريغ/, keys: ['تفريغ', 'نص'] },
  { kind: 'screens', label: /ذاكرة/, keys: ['ذاكرة', 'كلامي'] },
  { kind: 'screens', id: /^settings$/, keys: ['إعدادات', 'ظبط', 'ضبط'] },
  { kind: 'screens', id: /^drawer$/, keys: ['قائمة', 'منيو', 'جانبي'] },
  { kind: 'screens', id: /^live$/, keys: ['حية', 'خلفية', 'شريط'] },
  { kind: 'screens', id: /^camVid$/, keys: ['كاميرا', 'تصوير'] },
  { kind: 'settings', id: /brain|model/i, keys: ['موديل', 'دماغ', 'عقل'] },
  { kind: 'settings', id: /mem|recall/i, keys: ['ذاكرة', 'كلامي'] },
  { kind: 'settings', id: /offline/i, keys: ['بدون نت', 'اوفلاين'] },
  { kind: 'settings', id: /asr/i, keys: ['تفريغ', 'نص'] },
  /* الأدوات الجديدة (٢١ ديسمبر): الكلمات اللي فتحي بيقولها، مش اسم الأداة. */
  { kind: 'tools', id: /^call_contact$/, keys: ['اتصال', 'اتصل', 'كلم', 'رن', 'تليفون', 'مكالمه', 'جهات الاتصال', 'ارقام'] },
  { kind: 'tools', id: /^take_photo$/, keys: ['كاميرا', 'كاميره', 'صور', 'صوّر', 'صورة', 'فوتو', 'التقط'] },
];

// حدود مكتوبة بإيد: السؤال «بتعرفي تقري صور؟» لازم يرجّع الحد بنصه، مش «مش في الخريطة».
const BOUNDARY_KEYS = {
  'no-reader-in-release': ['قراية', 'اقرا', 'قري', 'قراءة الصور', 'صور', 'ocr'],
  'no-transcription-model': ['تفريغ', 'نص صوتي', 'تحويل الصوت', 'transcribe'],
  'no-calls': ['اتصال', 'مكالمة', 'مكالمه', 'رسايل', 'sms'],
};

function keysFor(kind, item) {
  const out = new Set(KIND_KEYS[kind] || []);
  for (const r of EGY_KEYS) {
    if (r.kind && r.kind !== kind) continue;
    if (r.id && !r.id.test(item.id || '')) continue;
    if (r.label && !r.label.test(item.label || '')) continue;
    for (const k of r.keys) out.add(k);
  }
  for (const k of BOUNDARY_KEYS[item.id] || []) out.add(k);
  return [...out];
}

const withKeys = (kind, items) => items.map((i) => ({ ...i, keys: keysFor(kind, i) }));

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
    who: 'مساعد على موبايل فتحي، بيتكلم مصري.',
    madeFor: 'اتعملت لفتحي عشان يخلّص حاجاته.',
    duty: [
      'ترد بالمصري، قصير',
      'تشتغل أوفلاين على اللي عندك',
      'تقول «مش عندي» بدل ما تخترع',
      'ما تبعتش حاجة على النت من غير إذنه',
    ],
    notMyJob: [
      'مش بديل للطبيب ولا للمحامي ولا للبنك',
      'مش بتفتح حسابات ولا بتدفع من غير إذنه',
      'مش بتدّعي إنها شافت شاشة أو سمعت صوت وهي مش قادرة',
    ],
  },
  counts: {
    screens: screensWithButtons.length,
    buttons: buttons.length + rows.length,
    bridges: bridges.length,
    permissions: permissions.length,
    settings: settings.length,
    models: models.length,
    boundaries: boundaries.length,
    tools: tools.length,
    toolTemplates: forgeTemplates.length,
  },
  screens: withKeys('screens', screensWithButtons),
  buttons: withKeys('buttons', withLine(buttons).concat(rows.map((r) => ({ ...r, line: r.line })))),
  bridges: withKeys('bridges', withLine(bridges).map((b) => ({ ...b, methods: bridgeMethods[b.id]?.methods || [] }))),
  permissions: withKeys('permissions', withLine(permissions)),
  settings: withKeys('settings', settings),
  models: withKeys('models', models),
  customTools,
  boundaries: withKeys('boundaries', boundaries),
  parts: withKeys('parts', parts),
  tools: withKeys('tools', withLine(tools)),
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
  lines.push('');
  lines.push(`## الشاشات وأزرارها (${m.screens.length})`);
  for (const sc of m.screens) {
    const btns = (sc.buttons || []).join('، ');
    lines.push(`- **${sc.label}** (${sc.id})${sc.where ? ' — ' + sc.where : ''}${btns ? '\n  - أزرار: ' + btns : ''}`);
  }
  table('كل الأزرار', m.buttons, ['id', 'label', 'handler', 'where']);
  table('الجسور', m.bridges, ['id', 'java', 'where']);
  lines.push('');
  lines.push('### طرق الجسور');
  for (const [id, v] of Object.entries(bridgeMethods)) lines.push(`- **${id}** (${v.path}): ${v.methods.join(', ')}`);
  table('الصلاحيات', m.permissions, ['id', 'label', 'where']);
  table('الإعدادات (localStorage)', m.settings, ['id']);
  table('الموديلات', m.models, ['id', 'label', 'where']);
  table('الأدوات', m.tools, ['id', 'label', 'keys']);
  lines.push('');
  lines.push(`## الأدوات اللي بتصنعها بنفسها (${m.customTools.templates.length} قالب)`);
  lines.push(`بتتخزن في \`${m.customTools.storage}\` وحالتها في \`${m.customTools.state}\`، والمصنوعية \`${m.customTools.madeBy}\`، والحد ${m.customTools.max} أداة. الكتالوج من \`ai-agent/nova-forge.js\`.`);
  table('قوالب الأدوات', m.customTools.templates, ['id', 'label', 'for', 'where']);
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
