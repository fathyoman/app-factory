/* القدرات الأربعة في الصفحة (٢٤ ديسمبر): النداءات موجودة، والمنطق بيعمل الصح.
 * اللي بيتقاس: النص اللي في index.html، وسلوك الدوال نفسها لما نشغّلها بجسر وهمي.
 * اللي مابيتقاسش: إن الجسر الأصلي بيرد فعلاً — ده بيتقاس في APK على جهاز. */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');

function block() {
  const start = page.indexOf('/* ---- القدرات الأربعة');
  const end = page.indexOf('window.__nvBooted=1;');
  assert.ok(start > 0 && end > start, 'بلوك القدرات مش موجود');
  return page.slice(start, end);
}

function run(bridge, opts = {}) {
  const said = [];
  const ctx = {
    brB: () => bridge,
    addMsg: (cls, text) => said.push([cls, text]),
    confirmCard: opts.confirm || (async () => true),
    window: {},
    console,
  };
  vm.createContext(ctx);
  vm.runInContext(block(), ctx);
  return { ctx, said };
}

test('النداءات الأربعة موجودة في الصفحة', () => {
  assert.match(page, /nvPagePromiseNote\(String\(text\|\|''\)\)/, 'رد نوفا مش بيوصل للوعود');
  assert.match(page, /if\(cls==='me'\)\{try\{nvPageOnUserText\(String\(text\|\|''\)\);\}catch\(e\)\{\}\}/, 'كلام المستخدم مش بيوصل');
  assert.match(page, /try\{nvPagePromiseDue\(\);\}catch\(e\)\{\}/, 'الوعود المستحقة مش بتتسأل عند الفتح');
  assert.match(page, /async function nvForgeMake\(a\)\{[\s\S]{0,400}await nvPageGateAsk\('make_tool'/, 'البوابة مش قبل بناء الأداة');
  assert.ok(page.includes("if(name==='make_tool'){return nvToolOk(await nvForgeMake(args||{}));}"), 'مسار make_tool الأصلي اتغيّر');
});

test('الوعد بيتبعت للجسر من غير ما الصفحة تحكم', () => {
  const calls = [];
  const { ctx } = run({ promiseCommand: (a) => { calls.push(a); return ''; } });
  ctx.nvPagePromiseNote('هبعتلك الملف بعد ساعة');
  assert.deepEqual(calls, ['add هبعتلك الملف بعد ساعة']);
});

test('مفيش جسر = مفيش كسر', () => {
  const { ctx, said } = run(null);
  ctx.nvPagePromiseNote('هبعتلك الملف بعد ساعة');
  ctx.nvPageOnUserText('افتكر إن مواعيدي الصبح');
  ctx.nvPagePromiseDue();
  assert.equal(said.length, 0);
  assert.equal(ctx.NV_PROMISE_ASK, null);
});

test('الوعد المستحق بيتعرض، والرد عليه بيتحوّل done أو cancel', async () => {
  const calls = [];
  const bridge = { promiseCommand: (a) => { calls.push(a); return a === 'due' ? '#3 هبعتلك الملف' : 'تمام'; } };
  const { ctx, said } = run(bridge);
  ctx.nvPagePromiseDue();
  assert.equal(said.length, 1);
  assert.match(said[0][1], /#3/);
  assert.equal(ctx.NV_PROMISE_ASK, 3);
  ctx.nvPagePromiseAnswer('أيوه عملتها');
  assert.ok(calls.includes('done 3'), calls.join(' | '));
  assert.equal(ctx.NV_PROMISE_ASK, null);
});

test('«لأ» بتلغي الوعد مش بتعمله', () => {
  const calls = [];
  const { ctx } = run({ promiseCommand: (a) => { calls.push(a); return a === 'due' ? '#7 هكلمك' : 'تمام'; } });
  ctx.nvPagePromiseDue();
  ctx.nvPagePromiseAnswer('لأ لسه');
  assert.ok(calls.includes('cancel 7'), calls.join(' | '));
});

test('«افتكر إن» بتتكتب في الذاكرة، وغيرها مابيتكتبش', () => {
  const calls = [];
  const { ctx, said } = run({ memoryCommand: (a) => { calls.push(a); return 'اتسجل #1'; } });
  ctx.nvPageOnUserText('افتكر إن مواعيدي الصبح');
  assert.deepEqual(calls, ['add مواعيدي الصبح']);
  assert.match(said[0][1], /حفظت/);
  ctx.nvPageOnUserText('الجو حلو النهاردة');
  assert.equal(calls.length, 1);
});

test('البوابة: ASK بيسأل مرة واحدة، و«لأ» بتمنع', async () => {
  let asked = 0;
  const bridge = { gateDecide: () => JSON.stringify({ state: 'ASK', why: 'إنشاء أداة بيسأل دايماً' }) };
  const { ctx } = run(bridge, { confirm: async (t, b) => { asked++; assert.match(b, /عدّاد/); return false; } });
  const ok = await ctx.nvPageGateAsk('make_tool', { description: 'عدّاد' });
  assert.equal(ok, false);
  assert.equal(asked, 1);
});

test('البوابة: مفيش جسر أو قرار ممنوع', async () => {
  const { ctx } = run(null);
  assert.equal(await ctx.nvPageGateAsk('make_tool', {}), true);
  const blocked = run({ gateDecide: () => JSON.stringify({ state: 'BLOCKED' }) });
  assert.equal(await blocked.ctx.nvPageGateAsk('make_tool', {}), false);
});
