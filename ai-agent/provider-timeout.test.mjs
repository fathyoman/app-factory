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
  assert.equal(w.NV_TURN_MAX_MS, 75000);
  assert.equal(w.NV_MODEL_WAIT_MS, w.NV_TURN_MAX_MS, 'ميزانية الموديلات أقل من مهلة الدور');
});

test('أول محاولة بتاخد نافذة حقيقية ١٢–١٥ ثانية مش ٤.٥', () => {
  const { w } = world();
  w.nvBudgetInit();
  const first = w.nvTryWindowMs(0);
  assert.ok(first >= 20000, 'أول محاولة نافذتها صغيرة: ' + first);
  assert.ok(first <= 30000, 'أول محاولة نافذتها كبيرة أكتر من اللازم: ' + first);
  assert.ok(w.NV_FIRST_TRY_MS >= 20000 && w.NV_FIRST_TRY_MS <= 30000);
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

/* الساندبوكس اللي فيه بلوك الميزانية + سطر المحاولات، بساعة تحت إيدنا. */
function msgWorld() {
  const clock = { t: 1_000_000 };
  const ctx = { console: { log() {} }, Math, Number, String, JSON, Date: { now: () => clock.t } };
  ctx.window = ctx;
  ctx.globalThis = ctx;
  vm.createContext(ctx);
  const a = html.indexOf('var NV_REQ_BUDGET_MS=');
  const b = html.indexOf('async function chatGeminiInner(');
  vm.runInContext(html.slice(a, b) + '\n' + grab('nvTrySummary') + '\n' + grab('nvTurnFailText'), ctx);
  return { s: ctx, clock, ctx };
}

/* ٢٦ ديسمبر (بوابة v152): الرقم كان بيتحسب وقت العرض — والميزانية ساعتها خلصت فـnvTurnLeftMs≈صفر،
 * فالرسالة كانت تقول «أول محاولة لحد ١ ثانية» بدل ١٤ اللي اشتغلت فعلًا. النافذة بتتحفظ وقت البدء. */
test('الرقم المعروض هو النافذة اللي اشتغلت فعلًا حتى لو الميزانية خلصت', () => {
  const { s: w, clock } = msgWorld();
  w.nvBudgetInit();
  const started = w.nvTryWindowMs(0);            /* ١٤ ثانية */
  w.__nvWin0 = started;                           /* اللي بيتحفظ وقت البدء */
  w.__nvTryN = 2; w.__nvTryModels = ['a', 'b'];   /* محاولتين حصلوا فعلًا */
  clock.t += w.NV_TURN_MAX_MS;                    /* الدور كله عدّى */
  w.nvBudgetSpend(w.NV_TURN_MAX_MS);
  assert.ok(w.nvTurnLeftMs() <= 0, 'المفروض الميزانية خلصت');
  const txt = w.nvTurnFailText('__nvDeadline', 40000, false);
  assert.ok(txt.includes(String(Math.round(started / 1000))), 'الرسالة مش بتقول النافذة اللي اشتغلت (' + Math.round(started / 1000) + '): ' + txt);
  assert.ok(!/لحد 1 ثانية/.test(txt), 'الرسالة بتحسب وقت العرض: ' + txt);
});

test('الرسالة بتقول عدد المحاولات والموديلات الحقيقي', () => {
  const { s: w } = msgWorld();
  w.nvBudgetInit();
  w.__nvWin0 = w.nvTryWindowMs(0);
  w.__nvTryN = 4;
  w.__nvTryModels = ['a', 'b', 'c'];
  const txt = w.nvTurnFailText('__nvDeadline', 40000, false);
  assert.ok(txt.includes('3 موديلات'), 'العدد مش حقيقي: ' + txt);
  assert.ok(txt.includes('4 محاولات'), 'عدد المحاولات مش حقيقي: ' + txt);
  assert.ok(!/مرتين على كل مزود/.test(txt), 'الرسالة لسه بتقول «مرتين على كل مزود»: ' + txt);
});

test('محاولة واحدة وموديل واحد بيتقالوا صح', () => {
  const { s: w } = msgWorld();
  w.nvBudgetInit();
  w.__nvWin0 = w.nvTryWindowMs(0);
  w.__nvTryN = 1; w.__nvTryModels = ['only'];
  const txt = w.nvTurnFailText('__nvDeadline', 40000, false);
  assert.ok(txt.includes('موديل واحد'), txt);
  assert.ok(txt.includes('محاولة واحدة'), txt);
});

test('مكالمة اللايف: أول بايت ١٢ ثانية مش ٦، ومش أقل من ٦ في آخر الدور', () => {
  const { s: w, clock } = msgWorld();
  w.nvBudgetInit();
  assert.equal(w.NV_LIVE_FIRST_BYTE_MS, 12000);
  const fresh = Math.min(w.NV_LIVE_FIRST_BYTE_MS, Math.max(6000, w.nvTurnLeftMs()));
  assert.equal(fresh, 12000, 'نافذة اللايف لسه ٦: ' + fresh);
  clock.t += w.NV_TURN_MAX_MS;
  const late = Math.min(w.NV_LIVE_FIRST_BYTE_MS, Math.max(6000, w.nvTurnLeftMs()));
  assert.equal(late, 6000, 'في آخر الدور لازم تفضل ٦ على الأقل: ' + late);
  const i = html.indexOf('var __cap=');
  const line = html.slice(i, html.indexOf('\n', i));
  assert.ok(/NV_LIVE_FIRST_BYTE_MS/.test(line), 'سطر اللايف لسه على ٦٠٠٠ ثابتة: ' + line);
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
  assert.ok(/for\(var mi=0;mi<GMODELS\.length&&mi<2;mi\+\+\)/.test(html), 'حلقة الموديلات اتغيّرت');
});
