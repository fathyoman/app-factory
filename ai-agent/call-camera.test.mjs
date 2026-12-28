// الأداتين الجداد: الاتصال والكاميرا. اللي بيتأكد منه هنا هو اللي الكود بيقدر يثبته:
//
//   ١) الأداتين موجودين فعلًا في جدول الأدوات، وداخلين خريطة القدرات (يعني شاشة «الأدوات
//      والصلاحيات» بتعرضهم و«امنعها» بتمنعهم فعلًا).
//   ٢) تصنيفهم في بوابة الالتزام مكتوب ومش «read»: الاتصال والكاميرا بيخرجوا من التطبيق.
//   ٣) التوجيه بيوصلهم من الكلام المصري بتاع فتحي، والمجموعة مش أكبر من ١٢.
//   ٤) مفيش مكالمة بتطلع من غير دوسة: الصفحة بتبعت call_now، والجسر مش بينادي ACTION_CALL غير
//      جوه بوابة place_call وبعد CallPlan، وCallPlan نفسها محتاجة التلاتة مع بعض.
//   ٥) مفيش شبكة في مسار الأداتين.
//   ٦) الخريطة (selfmap.json) فيها الأداتين بمرادفاتهم المصرية.
//
// اللي مابيتأكدش منه: إن كاميرا فتحي بتفتح، وإن جهات اتصاله فيها «ماما». دول على الجهاز.
// التشغيل: node --test ai-agent/call-camera.test.mjs
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import test from 'node:test';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const page = fs.readFileSync(path.join(HERE, 'index.html'), 'utf8');
const __ENV = (() => {
  const ci = page.indexOf('var NV_TOOL_CODES=');
  const ni = page.indexOf('function nvToolNorm(');
  let d = 0, end = -1;
  for (let k = page.indexOf('{', ni); k < page.length; k++) {
    if (page[k] === '{') d++;
    else if (page[k] === '}') { d--; if (d === 0) { end = k + 1; break; } }
  }
  return page.slice(ci, end);
})();
(0, eval)(__ENV);
const map = JSON.parse(fs.readFileSync(path.join(HERE, 'selfmap.json'), 'utf8'));
const activity = fs.readFileSync(path.join(HERE, '..', 'app/src/main/java/com/builder/htmlapp/MainActivity.java'), 'utf8');
const catalog = fs.readFileSync(path.join(HERE, '..', 'app/src/main/java/com/builder/htmlapp/engine/NovaActions.kt'), 'utf8');
const callPlan = fs.readFileSync(path.join(HERE, '..', 'app/src/main/java/com/builder/htmlapp/engine/CallPlan.java'), 'utf8');

const NEW = ['call_contact', 'take_photo'];

/* ---------- أدوات الصفحة: نفس الطريقة اللي capabilities.test.mjs بيقرا بيها ---------- */
const toolsAt = page.indexOf('var TOOLS=[{function_declarations:[');
const toolsEnd = page.indexOf(']}];', toolsAt);
assert.ok(toolsAt > 0 && toolsEnd > toolsAt, 'the tool table is gone');
const declared = [...page.slice(toolsAt, toolsEnd).matchAll(/\{name:'([a-z_0-9]+)'/g)].map((m) => m[1]);

function sliceBraces(from, openAt) {
  let depth = 0;
  for (let i = openAt; i < page.length; i++) {
    if (page[i] === '{') depth++;
    else if (page[i] === '}') { depth--; if (depth === 0) return page.slice(from, i + 1); }
  }
  assert.fail('unclosed brace');
}
function varArray(name) {
  const at = page.indexOf('var ' + name + '=[');
  assert.ok(at > 0, name + ' is gone from the page');
  const open = page.indexOf('[', at);
  let depth = 0;
  for (let i = open; i < page.length; i++) {
    if (page[i] === '[') depth++;
    else if (page[i] === ']') { depth--; if (depth === 0) return page.slice(open, i + 1); }
  }
  assert.fail('unclosed ' + name);
}
function fn(name, next) {
  const i = page.indexOf('function ' + name + '(');
  assert.ok(i >= 0, name + ' is missing');
  const j = page.indexOf('function ' + next + '(', i);
  assert.ok(j > i, 'cannot delimit ' + name);
  return page.slice(i, j);
}

const CAP_GROUPS = new Function('return ' + varArray('CAP_GROUPS'))();
const GATEKIND = new Function(page.slice(page.indexOf('var GATEKIND={'), page.indexOf('/* فحص قبل التنفيذ')) + '; return GATEKIND;')();

/* ---------- ١) في الجدول، وفي الخريطة، وفي شاشة الصلاحيات ---------- */
test('الأداتين متعرّفين للموديل', () => {
  for (const t of NEW) assert.ok(declared.includes(t), t + ' is not declared to the model');
  assert.equal(new Set(declared).size, declared.length, 'a tool is declared twice');
  assert.ok(declared.length >= 83, 'the table shrank: ' + declared.length);
});

test('الأداتين في خريطة القدرات، وكل أداة في مجموعة واحدة بس', () => {
  const mapped = CAP_GROUPS.flatMap((g) => g.tools);
  for (const t of NEW) {
    assert.equal(mapped.filter((x) => x === t).length, 1, t + ' is not in exactly one group');
  }
  const missing = declared.filter((t) => !mapped.includes(t));
  assert.deepEqual(missing, [], 'declared but not mapped: ' + missing.join(', '));
});

test('شاشة «الأدوات والصلاحيات» بتعرضهم، و«امنعها» بتمنعهم فعلًا', () => {
  const src = [
    'var CAP_GROUPS=' + varArray('CAP_GROUPS') + ';',
    'var TOOLS=[{function_declarations:[' + declared.map((n) => '{name:"' + n + '"}').join(',') + ']}];',
    'var GATEKIND=' + JSON.stringify(GATEKIND) + ';',
    'function nvSay(){}function nvPermRender(){}',
    'var localStorage={getItem:function(k){return __s[k]===undefined?null:__s[k];},setItem:function(k,v){__s[k]=v;}};',
    'var __s={aiToolBlocked:JSON.stringify(__blocked)};',
    fn('nvPermBlocked', 'nvPermIsBlocked'),
    fn('nvPermIsBlocked', 'nvPermToggle'),
    fn('nvPermRows', 'nvPermRender'),
    'globalThis.__rows=nvPermRows;globalThis.__blocked=nvPermIsBlocked;',
  ].join('\n');
  const load = (blocked) => {
    const ctx = vm.createContext({ __blocked: blocked || [] });
    vm.runInContext(src, ctx);
    return { rows: ctx.__rows(), blocked: ctx.__blocked };
  };

  const g = load([]);
  const rows = g.rows.flatMap((x) => x.rows);
  for (const t of NEW) {
    const row = rows.find((r) => r.name === t);
    assert.ok(row, t + ' is not on the permissions screen');
    assert.equal(row.kind, 'compensatable', t + ' has the wrong kind on the screen: ' + row.kind);
    assert.equal(row.off, false, t + ' starts switched off');
  }
  const off = load(NEW);
  for (const t of NEW) assert.equal(off.blocked(t), true, t + ' is not refused when he switches it off');
});

/* ---------- ٢) البوابة: التصنيف مكتوب، ومش «read» ---------- */
test('كل أداة جديدة مصنّفة في بوابة الالتزام، ومش read', () => {
  for (const t of NEW) {
    assert.ok(GATEKIND[t], t + ' has no GATEKIND classification');
    assert.notEqual(GATEKIND[t], 'read', t + ' is classified read although it leaves the app');
  }
  /* نفس التصنيف اللي شاشته بتقوله — الشاشة بتقرا من نفس الجدول، فالاختلاف مستحيل. */
  for (const t of NEW) assert.equal(GATEKIND[t], 'compensatable');
});

test('الاتصال بيتفحص قبل ما يتنفذ: من غير اسم ولا رقم بيترفض', () => {
  const at = page.indexOf('var GATECHECK={');
  const block = page.slice(at, page.indexOf('var GATELOG=[];', at));
  const GATE = new Function(block + '; return GATECHECK;')();
  assert.ok(GATE.call_contact, 'call_contact has no pre-run check');
  assert.ok(GATE.call_contact({}), 'an empty call_contact is accepted');
  assert.equal(GATE.call_contact({ name: 'ماما' }), '', 'a name is refused');
  assert.equal(GATE.call_contact({ number: '01001234567' }), '', 'a number is refused');
});

/* ---------- ٣) التوجيه من الكلام المصري ---------- */
test('التوجيه بيوصل للأداتين من كلام فتحي', () => {
  const box = new Function(
    'var NV_ROUTE_ALWAYS=' + varArray('NV_ROUTE_ALWAYS') + ';' +
    'var NV_ROUTE_CAP=' + (/var NV_ROUTE_CAP=(\d+);/.exec(page)[1]) + ';' +
    'var NV_ROUTE_GROUPS=' + varArray('NV_ROUTE_GROUPS') + ';' +
    'var NV_ROUTE_GENERAL=' + varArray('NV_ROUTE_GENERAL') + ';' +
    'var TOOLS=' + varArray('TOOLS') + ';' +
    'var window={};\n' +
    fn('nvRouteNorm', 'nvRouteHit') + '\n' + fn('nvRouteHit', 'nvRoutePick') + '\n' +
    fn('nvRoutePick', 'nvToolRoute') + '\n' + fn('nvToolRoute', 'nvToolDecls') + '\n' +
    'return nvToolRoute;'
  )();
  const cases = [
    ['اتصل بماما', 'call_contact'],
    ['كلم أحمد في التليفون', 'call_contact'],
    ['اعمل مكالمة لرقم ٠١٠٠١٢٣٤٥٦٧', 'call_contact'],
    ['رن على ماما', 'call_contact'],
    ['صور الحوالة دي', 'take_photo'],
    ['افتح الكاميرا', 'take_photo'],
    ['خد صورة سيلفي', 'take_photo'],
  ];
  for (const [q, want] of cases) {
    const r = box(q, []);
    assert.ok(r.names.includes(want), '«' + q + '» does not reach ' + want + ' (intent ' + r.intent + ': ' + r.names.join(', ') + ')');
    assert.ok(r.names.length <= Number(/var NV_ROUTE_CAP=(\d+);/.exec(page)[1]), '«' + q + '» sees ' + r.names.length + ' tools');
  }
});

/* ---------- ٣ب) سلوك الأداة نفسها: واحد، وأكتر من واحد، ومفيش، وإذن مقفول ---------- */
test('الأداة بتسأل لما يبقى فيه أكتر من واحد، وبتفتح الاتصال لما يبقى واحد', async () => {
  const from = page.indexOf('/* ===== اتصال من جهات الاتصال =====');
  const to = page.indexOf('/* ===== كاميرا ===== */');
  assert.ok(from > 0 && to > from, 'the call block is gone');
  const block = page.slice(from, to);

  const run = async (findReply) => {
    const calls = [];
    const fake = {
      contactsFind: (q) => { calls.push(['find', q]); return JSON.stringify(findReply); },
      dial: (num, name, callNow) => { calls.push(['dial', num, name, callNow]); return JSON.stringify({ ok: true, mode: 'dial', number: num, name }); },
    };
    /* ٢٧ ديسمبر: الدالة بقت ترجّع غلاف (nvToolFail) — الغلاف بيتحمّل في نفس الساندبوكس. */
    const ctx = vm.createContext({ window: { Android: fake }, Android: fake, console });
    vm.runInContext(__ENV + '\n' + block + '\nglobalThis.__call = nvCallContact;', ctx);
    /* ٢٧ ديسمبر: الغلاف نص مغلّف — النص نفسه هو اللي بيتقارن. */
    const out = String(await ctx.__call({ name: 'ماما' }));
    return { out, calls };
  };

  const one = await run({ ok: true, rows: [{ name: 'أمى', number: '01000000009', label: 'موبايل' }] });
  assert.ok(one.calls.some((c) => c[0] === 'dial' && c[1] === '01000000009'), 'one match did not reach the dialer');
  assert.match(one.out, /فتحت شاشة الاتصال/, one.out);
  assert.match(one.out, /ما تقولش إن المكالمة حصلت/, one.out);

  const many = await run({ ok: true, rows: [
    { name: 'محمد على', number: '01000000001', label: 'موبايل' },
    { name: 'محمد حسن', number: '01000000002', label: 'شغل' },
  ] });
  assert.equal(many.calls.filter((c) => c[0] === 'dial').length, 0, 'it dialed without asking which one');
  assert.match(many.out, /مش هختار لوحدي/, many.out);
  assert.match(many.out, /01000000001/, many.out);
  assert.match(many.out, /01000000002/, many.out);

  const none = await run({ ok: true, rows: [] });
  assert.equal(none.calls.filter((c) => c[0] === 'dial').length, 0, 'it dialed with no match');
  assert.match(none.out, /مفيش جهة اتصال اسمها/, none.out);
  assert.match(none.out, /ما تخترعش رقم/, none.out);

  const denied = await run({ ok: false, code: 'need_permission', why: 'مقفولة' });
  assert.equal(denied.calls.filter((c) => c[0] === 'dial').length, 0, 'it dialed while the permission was closed');
  assert.match(denied.out, /صلاحية قراءة جهات الاتصال مقفولة/, denied.out);
});

/* ---------- ٤) مفيش مكالمة من غير دوسة ---------- */
test('الصفحة بتفتح شاشة الاتصال، والجسر هو اللي بيقرر المكالمة', () => {
  const at = page.indexOf('async function nvCallContact(');
  assert.ok(at > 0, 'nvCallContact is gone');
  const body = page.slice(at, page.indexOf('/* ===== كاميرا ===== */', at));
  assert.ok(body.includes('Android.dial('), 'the tool never reaches the dial bridge');
  assert.ok(body.includes('Android.contactsFind('), 'the tool never reads the contacts');
  /* الصفحة مش بتقول «اتصل» من غير رد الجسر، والرد لازم يقول mode. */
  assert.ok(body.includes("r.mode==='call'"), 'the page does not separate a real call from the dialer');
  assert.ok(/ما تقولش إن المكالمة حصلت/.test(body), 'the tool does not tell the model the call did not happen');
  /* ولا حاجة بتختار من نفسها لما يكون فيه أكتر من واحد. */
  assert.ok(body.includes('rows.length>1'), 'more than one match is not asked about');
});

test('ACTION_CALL في الجسر جوه بوابة place_call وبعد CallPlan بس', () => {
  /* موضع واحد بينادي مكالمة فعلية: جوه بوابة place_call وبعد CallPlan.wantsCall. */
  const calls = [...activity.matchAll(/startTel\(Intent\.ACTION_CALL/g)].map((m) => m.index);
  assert.equal(calls.length, 1, 'ACTION_CALL is dispatched from ' + calls.length + ' places; it must be one');
  const around = activity.slice(Math.max(0, calls[0] - 1200), calls[0]);
  assert.ok(around.includes('NovaGate.invoke("place_call"'), 'ACTION_CALL is not behind the place_call gate');
  assert.ok(around.includes('CallPlan.wantsCall('), 'ACTION_CALL is not behind CallPlan');
  /* والموضع التاني لـACTION_CALL (فلاج NEW_TASK جوه startTel) مش بينادي حاجة لوحده. */
  const all = [...activity.matchAll(/Intent\.ACTION_CALL/g)].map((m) => m.index);
  for (const at of all) {
    if (at >= calls[0] && at < calls[0] + 40) continue;   /* نفس موضع النداء المحروس */
    const before = activity.slice(Math.max(0, at - 400), at);
    assert.ok(before.includes('private boolean startTel('), 'ACTION_CALL is used outside the guarded dispatch');
  }
  assert.ok(activity.includes('startTel(Intent.ACTION_DIAL'), 'the dialer is not used at all');
  /* والقرار نفسه: التلاتة مع بعض أو شاشة الاتصال. */
  assert.ok(/askedToCall && hasCallPermission && gateAllowed\) \? CALL : DIAL/.test(callPlan),
    'CallPlan does not require all three conditions');
});

test('البوابة الأصلية عندها الأفعال التلاتة مصنّفة', () => {
  for (const [name, category] of [['DIAL', 'APPS'], ['PLACE_CALL', 'COMMANDS'], ['CAPTURE_PHOTO', 'APPS']]) {
    assert.ok(new RegExp('const val ' + name + ' = "').test(catalog), name + ' is not in the catalog');
    assert.ok(new RegExp('NovaAction\\(' + name + ', GateCategory\\.' + category).test(catalog),
      name + ' is not classified ' + category);
  }
  /* المكالمة الفعلية تصنيفها «أوامر» = سؤال كل مرة، مش مسموح دايم. */
  assert.ok(!/NovaAction\(PLACE_CALL, GateCategory\.APPS/.test(catalog), 'a real call is classified like opening an app');
});

/* ---------- ٥) مفيش شبكة في مسار الأداتين ---------- */
test('مفيش شبكة ولا رفع في الاتصال والكاميرا', () => {
  const from = page.indexOf('/* ===== اتصال من جهات الاتصال =====');
  const to = page.indexOf('/* ===== نهاية الاتصال والكاميرا ===== */');
  assert.ok(from > 0 && to > from, 'the call/camera block is gone');
  const block = page.slice(from, to);
  for (const bad of ['fetch(', 'XMLHttpRequest', 'sendBeacon', 'WebSocket', 'navigator.sendBeacon', 'FormData']) {
    assert.ok(block.indexOf(bad) < 0, 'the call/camera path contains ' + bad);
  }
});

/* ---------- ٦) الخريطة: الأداتين بمرادفاتهم ---------- */
test('الخريطة فيها الأداتين، ومرادفاتهم المصرية بإيد', () => {
  const tools = map.tools || [];
  assert.ok(tools.length >= 83, 'the map does not carry the tools: ' + tools.length);
  const call = tools.find((t) => t.id === 'call_contact');
  const photo = tools.find((t) => t.id === 'take_photo');
  assert.ok(call && photo, 'a new tool is missing from the self-map');
  for (const k of ['اتصل', 'كلم', 'رن', 'تليفون']) assert.ok(call.keys.includes(k), 'call_contact has no «' + k + '»');
  for (const k of ['صوّر', 'كاميرا', 'صورة']) assert.ok(photo.keys.includes(k), 'take_photo has no «' + k + '»');
  /* والحد القديم اللي كان بيقول «مفيش اتصال» اتصلّح: بقى عن المكالمة اللي بتطلع لوحدها. */
  const boundary = (map.boundaries || []).find((b) => b.id === 'no-calls');
  assert.ok(boundary, 'the no-calls boundary disappeared');
  assert.ok(/ACTION_DIAL/.test(boundary.because), 'the boundary does not say the bridge opens the dialer');
});

/* ٢٧ ديسمبر: الغلاف ({ok,code,text}) لازم يكون محمّل قبل أي eval/Function لسlices من الصفحة. */

/* الدوال بتتحط على globalThis كمان، لأن new Function بيلاقي الجلوبال بس. */
globalThis.nvToolRes = nvToolRes; globalThis.nvToolOk = nvToolOk; globalThis.nvToolFail = nvToolFail;
globalThis.nvToolDegraded = nvToolDegraded; globalThis.nvToolNeutral = nvToolNeutral; globalThis.nvToolNorm = nvToolNorm;
