/* تستات حراس الحلقة وكشف الأدوات، بنفس طريقة باقي تستات ai-agent: node لوحده.
 * التشغيل:  node ai-agent/agent-loop.test.mjs
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
await import(new URL('./agent-loop.js', import.meta.url).href);
const Nv = globalThis.NvLoop;

let pass = 0, bad = 0;
function ok(name, cond, extra) {
  if (cond) { pass++; console.log('ok   ' + name); }
  else { bad++; console.log('FAIL ' + name + (extra ? ' :: ' + extra : '')); }
}

/* ===== ١) سقف النداءات في الدور ===== */
{
  const t = Nv.newTurn();
  ok('turn starts open', t.canCall() && t.left() === 5);
  for (let i = 0; i < 5; i++) t.spend(1);
  ok('five calls spent', t.calls === 5 && t.left() === 0);
  ok('sixth call refused', t.canCall() === false);
  ok('no tools after the cap', t.toolsPayload(['x']) === undefined);
}

/* ===== ٢) نداءين فاشلين ورا بعض ===== */
{
  const t = Nv.newTurn();
  t.result(false);
  ok('one failure keeps tools', t.canCall() && !t.noTools);
  t.result(true);
  ok('a success resets the streak', t.fails === 0 && t.canCall());
  t.result(false); t.result(false);
  ok('two in a row drops tools', t.noTools === true && t.canCall() === false);
  ok('dropped turn sends no tools', t.toolsPayload(['x']) === undefined);
}

/* ===== ٣) الدور اللي وقف على سقف التوكن ===== */
{
  const t = Nv.newTurn();
  t.finish('MAX_TOKENS');
  ok('MAX_TOKENS stops tools', t.capStop === true && t.canCall() === false && t.cut === 'MAX_TOKENS');
  const s = Nv.newTurn();
  s.finish('STOP');
  ok('STOP is a normal finish', s.capStop === false && s.canCall() === true);
  const e = Nv.newTurn();
  e.finish('');
  ok('no reason is a normal finish', e.capStop === false);
}

/* ===== ٤) قص نتيجة الأداة على ٥١٢ توكن ===== */
{
  const long = 'س'.repeat(10000);
  const c = Nv.clip(long);
  ok('long result is cut to 2048 chars', c.length === Nv.LIMITS.resultChars, String(c.length));
  ok('cut result says so', /اتقص/.test(c));
  ok('short result is untouched', Nv.clip('تم') === 'تم');
  ok('512-token budget', Nv.approxTokens(Nv.clip(long)) <= 512, String(Nv.approxTokens(c)));
  ok('null is empty', Nv.clip(null) === '');
}

/* ===== ٥) المهل ===== */
{
  const v = await Nv.withTimeout(Promise.resolve('ok'), 1000);
  ok('fast promise passes', v === 'ok');
  let code = '';
  try { await Nv.withTimeout(new Promise(() => {}), 30); } catch (e) { code = e.code; }
  ok('slow promise times out', code === 'timeout');
  let thrown = '';
  try { await Nv.withTimeout(Promise.reject(new Error('boom')), 1000); } catch (e) { thrown = e.message; }
  ok('rejection passes through', thrown === 'boom');
  ok('tool timeout is 10s', Nv.LIMITS.toolTimeoutMs === 10000);
  ok('network timeout is 30s', Nv.LIMITS.netTimeoutMs === 30000);
}

/* ===== ٦) فشل الأداة بيتعرف من نصها ===== */
{
  ok('خطأ is a failure', Nv.isFailure('خطأ: الشبكة وقعت'));
  ok('unknown tool is a failure', Nv.isFailure('أداة غير معروفة'));
  ok('false is a failure', Nv.isFailure(false));
  ok('{error} is a failure', Nv.isFailure({ error: 'البحث مش متاح' }));
  ok('normal text is not', Nv.isFailure('اتحفظت الملاحظة رقم ٣') === false);
  ok('object result is not', Nv.isFailure({ title: 'x' }) === false);
}

/* ===== ٧) BM25 على كتالوج الأدوات الحقيقي ===== */
const html = readFileSync(join(here, 'index.html'), 'utf8');
const start = html.indexOf('var TOOLS=[{function_declarations:[');
const end = html.indexOf(']}];', start);
const tools = Function('return ' + html.slice(start + 'var TOOLS='.length, end + 3).replace(/;\s*$/, '') + ';')()[0].function_declarations;
ok('the real catalog loaded', tools.length > 50, String(tools.length));

/* تلميح عربي لكل أداة: نص الليبل بتاعها في index.html لو موجود. */
const labelStart = html.indexOf('var STEP_LABELS={');
const labelEnd = html.indexOf('\n};', labelStart);
const labels = Function('var STEP_LABELS=' + html.slice(labelStart + 'var STEP_LABELS='.length, labelEnd + 2) + '; return STEP_LABELS;')();
function hint(name) {
  const f = labels[name];
  if (typeof f !== 'function') return '';
  try { return String(f({}) || ''); } catch (e) { return ''; }
}
const docs = tools.map(t => ({ name: t.name, description: String(t.description || '') + ' ' + hint(t.name) }));
const ix = Nv.index(docs);
ok('index covers every tool', ix.n === tools.length, ix.n + '/' + tools.length);

const cases = [
  ['flashlight', 'flashlight'],
  ['turn the flashlight on', 'flashlight'],
  ['schedule a reminder in ten minutes', 'schedule_reminder'],
  ['الفلاش', 'flashlight'],
  ['منبه', 'schedule_reminder'],
  ['حاسبة', 'calc'],
  ['ابحث في الانترنت', 'search_web'],
  ['مهمة جديدة', 'add_task'],
  ['احفظ ملاحظة جديدة', 'save_note'],
  ["اقرا مستند", "study_doc"]
];
for (const [q, want] of cases) {
  const got = Nv.search(ix, q, 5);
  ok('find_tools "' + q + '" -> ' + want, got[0] === want, got.slice(0, 3).join(','));
}
ok('never more than five', Nv.search(ix, 'ملف مهمة وقت ملاحظة شبكة', 50).length <= 5);
ok('empty query finds nothing', Nv.search(ix, '', 5).length === 0);
ok('junk finds nothing', Nv.search(ix, 'زززززز', 5).length === 0);

/* خمس أدوات = الطبقة اللي بتتحط في البروميت بدل ٦٧ */
const five = Nv.search(ix, 'search the web and open a page', 5);
const text = Nv.describe(ix, five);
ok('five tools describe with args', /- search_web\(/.test(text) && five.length === 5, text.slice(0, 80));
ok('five tools fit in ~400 tokens', Nv.approxTokens(text) <= 400, String(Nv.approxTokens(text)));
console.log('     خمس أدوات = ' + Nv.approxTokens(text) + ' توكن تقريبًا');

/* ===== ٨) التلوّث: قراية غير موثوقة بتخلي الكتابة تسأل ===== */
{
  const t = Nv.newTaint();
  ok('clean turn: a note does not ask', t.mustAsk('save_note') === false);
  t.note('search_web');
  ok('after a web read: a note asks', t.mustAsk('save_note') === true);
  ok('after a web read: the phone asks', t.mustAsk('send_whatsapp') === true);
  ok('after a web read: a network call asks', t.mustAsk('open_url') === true);
  ok('a read does not ask', t.mustAsk('list_tasks') === false);
  ok('the reason names the read', /search_web/.test(t.why('save_note')));
  const c = Nv.newTaint();
  c.note('list_tasks');
  ok('a read of Nova own data does not taint', c.tainted() === false);
}

/* ===== ٩) المسح المثبّت على النص ===== */
{
  const rows = [{ text: 'أ' }, { text: 'ب' }];
  const miss = Nv.forgetPinned(rows, 1, 'ج');
  ok('changed text is not deleted', miss.ok === false && miss.rows.length === 2);
  const hit = Nv.forgetPinned(rows, 1, 'ب');
  ok('same text is deleted', hit.ok === true && hit.rows.length === 1 && hit.rows[0].text === 'أ');
  const out = Nv.forgetPinned(rows, 9, 'ب');
  ok('out of range is refused', out.ok === false);
  ok('the caller list is not mutated', rows.length === 2);
}


/* ===== ١٠) توصيل index.html: find_tools + call_tool والحل للاسم الحقيقي ===== */
{
  const hStart = html.indexOf('/* ===== طبقة الأدوات وحلقة الوكيل =====');
  const hEnd = html.indexOf('function nvGC(m){', hStart);
  ok('wiring block found', hStart > 0 && hEnd > hStart);
  const store = new Map();
  const fn = Function('TOOLS', 'localStorage', 'confirmCard', 'oaiSchema', 'NvLoop',
    html.slice(hStart, hEnd) + '; return {nvResolve:nvResolve, nvToolNames:nvToolNames, nvGeminiTools:nvGeminiTools, nvDiscoveryOn:nvDiscoveryOn};');
  const W = fn([{ function_declarations: tools }],
    { getItem: k => (store.has(k) ? store.get(k) : null), setItem: (k, v) => store.set(k, v) },
    () => Promise.resolve(true), o => o, Nv);

  ok('discovery is off by default', W.nvDiscoveryOn() === false);
  ok('off: the whole catalog goes in', W.nvToolNames(Nv.newTurn()).length === tools.length);

  store.set('aiToolDiscovery', '1');
  ok('on: only the two discovery tools', W.nvToolNames(Nv.newTurn()).join(',') === 'find_tools,call_tool');
  const spent = Nv.newTurn();
  for (let i = 0; i < 5; i++) spent.spend(1);
  ok('cap: no tools at all', W.nvToolNames(spent) === null);
  ok('cap: the gemini payload drops tools', W.nvGeminiTools(spent) === undefined);
  store.delete('aiToolDiscovery');

  const r1 = W.nvResolve('call_tool', { tool: 'calc', args: '{"expression":"2+2"}' });
  ok('call_tool resolves to the real tool', r1.name === 'calc' && r1.args.expression === '2+2');
  const r2 = W.nvResolve('call_tool', { tool: 'calc', args: 'not json' });
  ok('bad args do not break the call', r2.name === 'calc' && Object.keys(r2.args).length === 0);
  const r3 = W.nvResolve('send_sms', { number: '1' });
  ok('a direct call passes through', r3.name === 'send_sms' && r3.args.number === '1');
  const r4 = W.nvResolve('call_tool', {});
  ok('call_tool with no name is empty', r4.name === '');
}


/* ===== ١١) الأسماء المخترعة: محاولة واحدة وبعدها مفيش أدوات ===== */
{
  const t = Nv.newTurn();
  ok('an unknown tool is recognised', Nv.isUnknownTool('أداة غير معروفة: calculate. الأسماء المتاحة: calc, now'));
  ok('a plain failure is not an unknown name', Nv.isUnknownTool('خطأ: الشبكة وقعت') === false);
  ok('first invented name allows one retry', t.noteUnknown() === true && t.canCall());
  ok('second invented name closes the tools', t.noteUnknown() === false && t.noTools === true);
}

console.log(bad ? ('FAILURES: ' + bad) : ('ALL PASS (' + pass + ')'));
process.exit(bad ? 1 : 0);
