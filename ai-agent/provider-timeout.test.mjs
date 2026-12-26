/* Test: نافذة المحاولة على المزوّد بتتشتق من ميزانية الدور، والرقم اللي بيتقال لفتحي هو المفروض.
 * ٢٦ ديسمبر (v151 على تليفونه): «حاولت مرتين على كل مزود (كل محاولة لحد ٤٠ ثانية)» — والكود كان
 * بيقطع المحاولة عند ٤٥٠٠ مللي (index.html:__cap) والمجموع المسموح للموديلات ٢٠٠٠٠.
 * على نت الموبايل ده بيقطع كل المزودين وينزل على Qwen المحلي.
 * Run: node --test ai-agent/provider-timeout.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import vm from 'node:vm';

const here = dirname(fileURLToPath(import.meta.url));
const html = readFileSync(join(here, 'index.html'), 'utf8');

function grab(name) {
  const i = html.indexOf('function ' + name + '(');
  assert.ok(i > 0, 'مش موجود: ' + name);
  let j = html.indexOf('{', i);
  let depth = 0;
  for (; j < html.length; j++) {
    if (html[j] === '{') { depth++; } else if (html[j] === '}') { depth--; if (depth === 0) { j++; break; } }
  }
  return html.slice(i, j);
}

/* الساعة تحت إيدنا: كل محاولة بتقدّم الوقت اللي استهلكته. */
function world() {
  const clock = { t: 1_000_000 };
  const ctx = {
    console: { log() {} }, Math, Number, String, JSON,
    Date: { now: () => clock.t },
  };
  ctx.window = ctx;
  ctx.globalThis = ctx;
  vm.createContext(ctx);
  const a = html.indexOf('var NV_REQ_BUDGET_MS=');
  const b = html.indexOf('async function chatGeminiInner(');
  assert.ok(a > 0 && b > a, 'بلوك الميزانية مش موجود');
  vm.runInContext(html.slice(a, b) + '\n;globalThis.__w={nvTryWindowMs:nvTryWindowMs,nvBudgetInit:nvBudgetInit,'
    + 'nvBudgetSpend:nvBudgetSpend,nvBudgetLeftModel:nvBudgetLeftModel,nvTurnLeftMs:nvTurnLeftMs,'
    + 'NV_TURN_MAX_MS:NV_TURN_MAX_MS,NV_MODEL_WAIT_MS:NV_MODEL_WAIT_MS,NV_FIRST_TRY_MS:NV_FIRST_TRY_MS,'
    + 'nvBudgetCanTry:nvBudgetCanTry};', ctx);
  return { w: ctx.__w, clock, ctx };
}

test('مهلة الدور ٤٠ ثانية (رقم فتحي) وميزانية الموديلات هي نفسها', () => {
  const { w } = world();
  assert.equal(w.NV_TURN_MAX_MS, 40000);
  assert.equal(w.NV_MODEL_WAIT_MS, w.NV_TURN_MAX_MS, 'ميزانية الموديلات أقل من مهلة الدور');
});

test('أول محاولة بتاخد نافذة حقيقية ١٢–١٥ ثانية مش ٤.٥', () => {
  const { w } = world();
  w.nvBudgetInit();
  const first = w.nvTryWindowMs(0);
  assert.ok(first >= 12000, 'أول محاولة نافذتها صغيرة: ' + first);
  assert.ok(first <= 15000, 'أول محاولة نافذتها كبيرة أكتر من اللازم: ' + first);
  assert.ok(w.NV_FIRST_TRY_MS >= 12000 && w.NV_FIRST_TRY_MS <= 15000);
});

test('المحاولات اللي بعدها بتاخد اللي فاضل، والمجموع مايزيدش عن ٤٠ ثانية', () => {
  const { w, clock } = world();
  w.nvBudgetInit();
  let total = 0;
  for (let mi = 0; mi < 6; mi++) {
    if (!w.nvBudgetCanTry(mi)) { break; }
    const win = w.nvTryWindowMs(mi);
    assert.ok(win > 0);
    total += win;
    clock.t += win;
    w.nvBudgetSpend(win);
  }
  assert.ok(total <= w.NV_TURN_MAX_MS, 'المجموع عدّى ٤٠ ثانية: ' + total);
  assert.ok(total >= 30000, 'المجموع صغير أوي فالمحاولات بتتقطع بدري: ' + total);
});

test('المحاولة التانية مابتاخدش أكتر من الباقي من الدور', () => {
  const { w, clock } = world();
  w.nvBudgetInit();
  const first = w.nvTryWindowMs(0);
  clock.t += first; w.nvBudgetSpend(first);
  const second = w.nvTryWindowMs(1);
  assert.ok(second <= w.NV_TURN_MAX_MS - first + 1, 'التانية أكبر من الباقي: ' + second);
  assert.ok(second > 1200);
});

test('الرقم اللي في الرسالة هو نفس المدة المفروضة', () => {
  const { w } = world();
  w.nvBudgetInit();
  const enforced = Math.round(w.nvTryWindowMs(0) / 1000);
  const box = { console: { log() {} }, Math, Number, String, JSON };
  box.window = box; box.globalThis = box;
  vm.createContext(box);
  const a = html.indexOf('var NV_REQ_BUDGET_MS=');
  const b = html.indexOf('async function chatGeminiInner(');
  vm.runInContext(html.slice(a, b) + '\n' + grab('nvTurnFailText') + '\n;nvBudgetInit();\n;globalThis.__t=nvTurnFailText;', box);
  const txt = box.__t('__nvDeadline', 40000, false);
  assert.ok(txt.includes(String(enforced)), 'الرسالة بتقول رقم غير المفروض (' + enforced + '): ' + txt);
  assert.ok(!/كل محاولة لحد 40/.test(txt), 'الرسالة لسه بتقول ٤٠ لكل محاولة: ' + txt);
});

test('مؤقت المحاولة بيمر على nvTryWindowMs مش رقم مكتوب', () => {
  const i = html.indexOf('var __cap=');
  assert.ok(i > 0, 'مفيش __cap');
  const line = html.slice(i, html.indexOf('\n', i));
  assert.ok(/nvTryWindowMs\(mi\)/.test(line), 'المؤقت لسه على رقم ثابت: ' + line);
  assert.ok(!/mi<2\?4500/.test(line), 'الرقم الثابت القديم لسه موجود: ' + line);
});

test('التدوير بين الموديلات زي ما هو', () => {
  const i = html.indexOf('if(fe&&fe.name===\'AbortError\'&&mi<GMODELS.length-1)');
  assert.ok(i > 0, 'التدوير مش موجود');
  const seg = html.slice(i, i + 260);
  assert.ok(/gbadMark\(__old\)/.test(seg), 'الموديل الفاشل مش بيتعلّم');
  assert.ok(/gmIdx=\(gmIdx\+1\)%GMODELS\.length/.test(seg), 'الدوران بين الموديلات اتغيّر');
  assert.ok(/for\(var mi=0;mi<GMODELS\.length;mi\+\+\)/.test(html), 'حلقة الموديلات اتغيّرت');
});
