// حزمة فحص النسخة (٢٤ ديسمبر): كل قدرة بحالتها ودليلها، قراءة بس.
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const PAGE = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const src = PAGE.slice(PAGE.indexOf('async function nvSelfCheck('));
const fnSrc = src.slice(0, src.indexOf('\n/* ===== تقرير التطوير'));
/* الصفحة بتستخدم nvB() (بتدوّر على الدالة في التلات جسور)، فالساندبوكس لازم يضمّها. */
const nvBSrc = PAGE.slice(PAGE.indexOf('function nvB('), PAGE.indexOf('function brB('));

function run(stubs) {
  const ctx = vm.createContext(Object.assign({
    console, Date, JSON, Number, String, Array, Math,
    nvLog: () => {},
    DB: { count: async () => 12 },
    localStorage: { getItem: () => null },
  }, stubs));
  ctx.window = ctx;
  vm.runInContext(nvBSrc + fnSrc + '\n;globalThis.__c=nvSelfCheck;', ctx);
  return ctx.__c();
}

test('من غير جسر: القدرات اللي محتاجة جسر تبقى «مش شغالة» أو «مش مقيسة»، مش «شغالة»', async () => {
  const r = await run({});
  const by = {}; r.rows.forEach((x) => { by[x.name] = x; });
  assert.equal(by['الجسر والنسخة'].status, 'مش شغالة');
  assert.equal(by['قدرات الموبايل'].status, 'مش مقيسة');
  assert.equal(by['الملفات'].status, 'مش مقيسة');
  assert.equal(by['فتح تطبيق'].status, 'مش مقيسة');
  assert.match(r.report, /شغالة: \d+ · مش شغالة: \d+ · مش مقيسة: \d+/);
});

test('الفحص قراءة بس: مفيش كتابة ولا مسح ولا صوت', async () => {
  assert.ok(!/DB\.clearAll|localStorage\.removeItem|removeItem\(|speakReply|startVoiceInput|openApp\(/.test(fnSrc),
    'الفحص بيعدّل أو بيمسح أو بيشغّل حاجة');
});

test('مع جسر كامل: القدرات المقيسة بتظهر بأدلتها', async () => {
  const r = await run({
    Android: {
      appVersion: () => '1337',
      capabilitiesJson: () => JSON.stringify({ capabilities: [{ id: 'a', state: 'ready' }, { id: 'b', state: 'needs' }], summary: { ready: 1, needs: 1 } }),
      memoryCommand: () => '- بند أول\n- بند تاني',
      daysCount: () => 3,
      appsJson: () => JSON.stringify([{ label: 'YouTube' }, { label: 'WhatsApp' }]),
      statusJson: () => '{"loaded":true}',
    },
    NovaVoice: { asrStatus: () => JSON.stringify({ state: 'READY', ready: true, percent: 100 }) },
    NovaForge: { list: () => [{ id: 'f1' }] },
    NovaCompose: { list: () => [] },
  });
  const by = {}; r.rows.forEach((x) => { by[x.name] = x; });
  assert.equal(by['الجسر والنسخة'].status, 'شغالة');
  assert.match(by['الجسر والنسخة'].evidence, /1337/);
  assert.equal(by['التفريغ على الجهاز'].status, 'شغالة');
  assert.match(by['الأدوات (إنشاء/تثبيت/فتح)'].evidence, /قوالب: 1/);
  assert.match(by['الذاكرة'].evidence, /رسايل الشاشة: 12/);
  assert.match(by['الذاكرة'].evidence, /ذاكرة شخصية: 2/);
  assert.match(by['قايمة التطبيقات'].evidence, /تطبيقات: 2/);
  assert.ok(r.counts.ok >= 4, 'المقيس السليم مش بيتعدّ');
});

test('القسم المنفصل: «بيقول ومش شغال» بيجمع اللي وقع بس', async () => {
  const r = await run({ Android: { appVersion: () => '0' } });
  const bad = r.rows.filter((x) => x.status === 'مش شغالة').map((x) => x.name);
  assert.ok(bad.length >= 1);
  assert.match(r.report, /بيقول\/بيدّعي ومش شغال فعليًا/);
  bad.forEach((n) => assert.ok(r.report.indexOf(n) >= 0, 'الاسم مش في القسم: ' + n));
});

test('البوابة في الشات بتعرض التقرير ككارت وبتسجله', () => {
  const at = PAGE.indexOf('فحص شامل');
  assert.ok(at > 0, 'مفيش بوابة للفحص');
  const block = PAGE.slice(Math.max(0, at - 600), at + 900);
  assert.match(block, /nvSelfCheck\(\)/, 'البوابة مش بتشغّل الفحص');
  assert.match(block, /addMsg\('bot',_sc\.report\)/, 'التقرير مش بيظهر في الشات');
  assert.match(block, /confirmCard\('فحص النسخة'/, 'مفيش كارت');
  assert.match(block, /DB\.add\('model',_sc\.report\)/, 'التقرير مش بيتسجل');
});
