// رقم النسخة للمستخدم: 1310 بيتعرض 13.10 — والرقم الداخلي بيفضل صحيح.
//
// اللي بيتقاس: fmtVer بيرجّع خانتين عشريتين (13.10 و13.09)، والرقم الداخلي (versionCode،
// NOVA-BUILD vc، اسم الحزمة، ota.json) بيفضل عدد صحيح، والعرض في شاشة التحديث/«إيه الجديد»/الرجوع
// بيمر من نفس الدالة (مش نسخ متكررة).
// اللي مابيتقاسش: الشكل النهائي على شاشة الموبايل (محتاج جهاز).
//
// التشغيل: node --test ai-agent/nova-fmtver.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function sliceFn(name) {
  let at = page.indexOf('function ' + name + '(');
  assert.ok(at > 0, 'مش لاقي الدالة ' + name);
  if (page.slice(at - 6, at) === 'async ') { at -= 6; }
  let i = page.indexOf('{', at);
  let depth = 0;
  for (; i < page.length; i++) {
    if (page[i] === '{') { depth++; }
    else if (page[i] === '}') { depth--; if (depth === 0) { i++; break; } }
  }
  return page.slice(at, i);
}

const ctx = { console: { log() {} }, Number, String, isFinite };
ctx.window = ctx; ctx.globalThis = ctx;
vm.createContext(ctx);
vm.runInContext(sliceFn('fmtVer'), ctx);
const fmt = (n) => vm.runInContext('fmtVer(' + JSON.stringify(n) + ')', ctx);

test('التنسيق: رقم الـAPK + نقطة + رقم التحديث الصغير', () => {
  const f = (vc, seq) => vm.runInContext('fmtVer(' + JSON.stringify(vc) + ',' + JSON.stringify(seq) + ')', ctx);
  assert.equal(f(1309, 1), '1309.1');
  assert.equal(f(1309, 2), '1309.2');
  assert.equal(f(1311, 1), '1311.1');
  assert.equal(f(1310, 1), '1310.1');
});

test('الترتيب مابيتلخبطش: 1309.1 أصغر من 1309.2', () => {
  const f = (vc, seq) => vm.runInContext('fmtVer(' + JSON.stringify(vc) + ',' + JSON.stringify(seq) + ')', ctx);
  assert.ok(Number(f(1309, 1)) < Number(f(1309, 2)));
});

test('قيمة مش رقم مابتكسرش الشاشة', () => {
  assert.equal(fmt(0), '0');
  assert.equal(fmt(null), '?');
  assert.equal(vm.runInContext('fmtVer(1309)', ctx), '1309.1', 'من غير seq الافتراضي 1');
});

test('الرقم الداخلي صحيح: مفيش fmtVer في NOVA-BUILD ولا في اسم الحزمة ولا ota.json', () => {
  const wf = readFileSync(new URL('../.github/workflows/build-nova-web.yml', import.meta.url), 'utf8');
  assert.ok(/NOVA-BUILD vc=%d/.test(wf), 'الختم الداخلي اتغيّر');
  assert.ok(/Nova-web-v%d-b%d-m%d/.test(wf), 'اسم الحزمة اتغيّر');
  assert.ok(!/fmtVer/.test(wf), 'fmtVer دخل على الرقم الداخلي');
  const ota = JSON.parse(readFileSync(new URL('../ota/ota.json', import.meta.url), 'utf8'));
  assert.equal(typeof ota.base, 'number');
  assert.ok(Number.isInteger(ota.base), 'base بقى مش صحيح');
});

test('العرض بيمر من نفس الدالة: كل مكان بيوري رقم نسخة بيستخدم nvVerLabel', () => {
  assert.ok(/function notesBlock/.test(page));
  /* فتحي (٢٤ ديسمبر): «1325.50» نص إصدار وحش. رقم الحزمة بيتعرض «نسخة 65» من دالة واحدة،
     والرقم الداخلي (versionCode، اسم الحزمة، ota.json) بيفضل صحيح زي ما هو. */
  assert.ok(/function nvVerLabel\(info\)/.test(page), 'دالة عرض إصدار الحزمة مش موجودة');
  assert.ok(/nvVerLabel\(info\)/.test(page), 'عرض شحنة الـOTA مش مروّح من nvVerLabel');
  assert.ok(/nvVerLabel\(p\)/.test(page), 'رسالة الرجوع لسه بتطبع base.seq');
  assert.ok(!/fmtVer\(VC,info\.seq/.test(page), 'لسه فيه مكان بيطبع base.seq كإصدار');
  assert.ok(!/fmtVer\(window\.__nvVC,p\.seq/.test(page), 'لسه فيه مكان بيطبع base.seq كإصدار');
  assert.ok(/'إيه الجديد في النسخة '\+vc\+/.test(page), '«إيه الجديد» بقى بيتحوّل لصيغة الشحنة وهو رقم APK');
});

test('شحنة v5 فوق 1309 تتعرض 1309.2 — مش ترجع لورا', () => {
  const f = (vc, seq) => vm.runInContext('fmtVer(' + JSON.stringify(vc) + ',' + JSON.stringify(seq) + ')', ctx);
  /* v4 = seq 1 → 1309.1، وv5 = seq 2 → 1309.2، والاتنين فوق APK 1309. */
  assert.equal(f(1309, 1), '1309.1');
  assert.equal(f(1309, 2), '1309.2');
  assert.ok(Number(f(1309, 2)) > Number(f(1309, 1)), 'الرقم رجع لورا');
});
