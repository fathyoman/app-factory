/* أول رد بدون نت + رقم الحزمة — الحاجتين اللي فا شافهم على ١٤٤٩.
 * التشغيل: node --test ai-agent/nova-first-reply.test.mjs
 *
 * اللي بيتأكد منه فعلًا: النص اللي بيتحسب للسطر الحي في الحالتين (موديل بيشحن / عادي)، ورسالة
 * المهلة، ورقم الحزمة من الختم. اللي مابيتأكدش منه: إن السطر بيظهر على شاشة جهاز حقيقي.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function fnSrc(name) {
  const at = page.indexOf('function ' + name + '(');
  assert.ok(at > 0, 'الدالة مش موجودة: ' + name);
  let depth = 0, i = page.indexOf('{', at);
  for (let j = i; j < page.length; j++) {
    if (page[j] === '{') depth++;
    else if (page[j] === '}') { depth--; if (depth === 0) return page.slice(at, j + 1); }
  }
  assert.fail('مش مقفولة: ' + name);
}

/* السطر الحي جوه حلقة الاستعلام: بناخد نفس الشيفرة من الصفحة ونشغّلها بقيم مضبوطة. */
function bandLine(tokens, sec, local, engineReady = null) {
  const at = page.indexOf('var _line;');
  assert.ok(at > 0, 'سطر الشريط مش موجود');
  const end = page.indexOf('bandStep(_line', at);
  const src = page.slice(at, end);
  const box = { _tk: tokens, _sec: sec, _line: '', _tx: '', nvLocalLikely: () => local, nvEngineReady: () => engineReady };
  vm.createContext(box);
  vm.runInContext(src, box);
  return box._line;
}

test('أول رد بدون نت: السطر بيفرّق بين «بيحمّل» و«شغال ولسه مطلعش أول كلمة»', () => {
  const early = bandLine(0, 2, true);
  assert.ok(early.includes('بفكر'), 'قبل ٥ ثواني لازم تفضل «بفكر»: ' + early);
  /* ٣١ ديسمبر: المحرك لسه بيحمّل = كلمة صريحة إن فيه تحميل، ومعاها تقدير المدة. */
  const loading = bandLine(0, 6, true, false);
  assert.ok(loading.includes('بيحمّل الموديل'), 'مفيش كلمة إن الموديل بيحمّل: ' + loading);
  assert.ok(loading.includes('دقيقة'), 'مفيش تقدير للمدة: ' + loading);
  /* ٣١ ديسمبر: المحرك جاهز ومطلعش توكن = مش «بفكر» ومش «بيحمّل»؛ الحقيقة اسمها. */
  const ready = bandLine(0, 6, true, true);
  assert.ok(ready.includes('لسه مطلعش أول كلمة'), 'المحرك الجاهز من غير توكن لازم يقول الحقيقة: ' + ready);
  assert.ok(!ready.includes('بيحمّل'), 'المحرك الجاهز مش بيحمّل: ' + ready);
  const writing = bandLine(12, 20, true, true);
  assert.ok(writing.includes('بكتب') && writing.includes('12'), 'بعد أول توكن لازم «بكتب»: ' + writing);
  const cloud = bandLine(0, 6, false, true);
  assert.ok(!cloud.includes('بيحمّل') && !cloud.includes('لسه مطلعش'), 'مع النت مش المفروض يتكلم عن الموديل: ' + cloud);
});

test('رسالة المهلة بتسمّي السبب لما الرد محلي', () => {
  const at = page.indexOf('الموديل المحلي لسه بيشحن');
  assert.ok(at > 0, 'رسالة المهلة مش بتسمّي السبب');
  const line = page.slice(at - 200, at + 400);
  assert.ok(line.includes("nvLocalLikely()"), 'الرسالة مش مربوطة بالوضع المحلي');
  assert.ok(line.includes('شغّل النت'), 'الرسالة مش بتقترح حل');
  /* المهلة نفسها ما اتغيّرتش. */
  assert.ok(page.includes('var TEXTGEN_MS=90000'), 'المهلة الأساسية اتغيّرت');
  assert.ok(page.includes('var BRAIN_LOAD_MS=70000'), 'مهلة تحميل الموديل اتغيّرت');
});

test('رقم الحزمة: من الختم اللي جوه الصفحة، ولو مفيش يرجع للمحفوظ', () => {
  const withStamp = page.replace(
    /<!--NOVA-OTA \{[^}]*\}-->/,
    '<!--NOVA-OTA {"ver":240,"base":1448,"minNative":1321}-->'
  );
  const run = (html, stored) => {
    const src = html.slice(html.indexOf('function otaVer('), html.indexOf('function verLine('));
    const box = {
      appVc: () => '1449',
      NV_UNKNOWN_TEXT: 'مش معروفة',
      localStorage: { getItem: (k) => (k === 'nvOtaVer' ? stored : null) },
      document: { documentElement: { outerHTML: html } },
      JSON,
    };
    vm.createContext(box);
    vm.runInContext(src + '\n;globalThis.__v=nvOwnVer();globalThis.__l=nvVersionLine();', box);
    return { ver: box.__v, line: box.__l };
  };
  const a = run(withStamp, '');
  assert.equal(a.ver, '240', 'الرقم مش بيتقرا من الختم: ' + a.ver);
  assert.ok(a.line.includes('240'), 'سطر النسخة مش فيه الرقم: ' + a.line);
  const b = run(page, '183');
  assert.equal(b.ver, '183', 'الرجوع للمحفوظ مش شغال: ' + b.ver);
  const c = run(page, '');
  assert.ok(c.line.includes('مش معروفة'), 'لازم يقول «مش معروفة» بدل ما يخترع رقم: ' + c.line);
});

test('نوفا تجاوب «نسختك كام» من أداة device_info الموجودة', () => {
  assert.ok(page.includes("Android.deviceInfo()+'\\n'+nvVersionLine()"), 'device_info مش بيرجّع رقم النسخة');
});
