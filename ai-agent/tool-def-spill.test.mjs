/* Test: تعريف أداة مطبوع في الرد مايوصلش الشات.
 * ٢٦ ديسمبر (فتحي): موديل سحابي طبع «name: فاهم فتحي / description: …» + ٦ قواعد مرقّمة جوه الرد،
 * وبعده رد عادي. المطلوب: الرد العادي بس. ولو الرد كله تعريف، يبقى مفيش رد ويتعاد على موديل تاني.
 * Run: node --test ai-agent/tool-def-spill.test.mjs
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

const NEWFNS = ['nvSpillNorm','nvSpillWords','nvSpillShingles','nvSpillIndex','nvSpillCover','nvSpillStripPrompt','nvToolNameList','nvStripSpecBlock','nvSpillCorpus','nvStripSpill','nvSpillExempt','nvOnlyQuestion','nvAllModelsBad'].map(grab).join('\n');
const ctx = { console: { log() {} }, Math, Number, String, JSON, Object, Date, Promise, HIST: [] };
ctx.window = ctx;
ctx.globalThis = ctx;
vm.createContext(ctx);
const defs = html.split('\n').filter((l) => /^var NV_(TOOLDEF_(HEAD|DESC|RULE|SEP)|ECHO_|SPEC_|MIN_|SPILL_)/.test(l)).join('\n');
assert.ok(/NV_TOOLDEF_HEAD/.test(defs) && /NV_TOOLDEF_RULE/.test(defs) && /NV_TOOLDEF_SEP/.test(defs), 'تعريفات البلوك مش موجودة');
/* nvReplyDecide async، والسكربت مش موديول: بنلفّها في async IIFE والتصدير بيحصل قبل أي await. */
vm.runInContext(
  '(async function(){'
  + defs
  + ';' + grab('nvNormText') + '\n' + grab('nvSameText') + '\n' + grab('nvToolDefLines') + '\n' + grab('nvStripToolDef') + '\n'
  + NEWFNS + '\n'
  + grab('nvReplyInvalid') + '\n' + grab('nvReplyDecide').replace(/^function /, 'async function ') + '\n'
  + ';globalThis.__x={strip:nvStripToolDef,lines:nvToolDefLines,decide:nvReplyDecide,invalid:nvReplyInvalid,sep:NV_TOOLDEF_SEP};'
  + '})();', ctx);
const X = ctx.__x;

const SPILL = [
  '—',
  'name: فاهم فتحي',
  'description: اعرف فتحي وافتكر اللي يهمه',
  '—',
  '1. احفظ بـ save_note في سطر يبدأ بـ «عن فتحي:»',
  '2. راجع list_notes قبل أي اقتراح',
  '3. اسأل سؤال واحد بس',
  '4. اعتمد الأحدث',
  '5. متفحصش كلمات سر أو مفاتيح',
  '6. السلام رد عليه من غير أدوات',
  '',
  'أربعت أو أتصل بمين بالتحديد؟'
].join('\n');
/* البلوك لوحده: نفس الشكل من غير الرد اللي بعده. */
const SPILL_ALONE = SPILL.split('\n').slice(0, 10).join('\n');

test('بلوك تعريف أداة + رد عادي: اللي بيوصل هو الرد العادي بس', async () => {
  const d = await X.decide({ reply: SPILL, userText: 'عايز أتواصل مع مين؟', off: false, aborted: false, retry: () => ({ text: 'x' }) });
  assert.equal(d.ok, true, 'الرد اترفض كله: ' + d.why);
  assert.equal(d.reply, 'أربعت أو أتصل بمين بالتحديد؟', 'الرد اللي وصل: ' + JSON.stringify(d.reply));
  assert.doesNotMatch(d.reply, /name:|description:|save_note/);
  /* البلوك بالشكل الحقيقي: سطر شرطات فوق وتحت، والست قواعد. ممنوع يفضل أي حاجة منهم. */
  assert.doesNotMatch(d.reply, /—|--/, 'سطر الفاصل فضل في الشات: ' + JSON.stringify(d.reply));
  assert.doesNotMatch(d.reply, /اعتمد الأحدث|متفحصش كلمات سر|list_notes/, 'قواعد التعريف فضلت: ' + JSON.stringify(d.reply));
});

test('تعريف أداة لوحده = مفيش رد، وبيتعاد على موديل تاني', async () => {
  const alone = SPILL_ALONE;
  let tried = 0;
  const d = await X.decide({ reply: alone, userText: 'إيه الأخبار؟', off: false, aborted: false, retry: () => { tried++; return { text: '' }; } });
  assert.equal(d.ok, false, 'تعريف لوحده عدّي كرد');
  assert.equal(d.why, '__nvToolDef', 'السبب مش واضح: ' + d.why);
  assert.equal(tried, 1, 'ماحاولش تاني');
});

test('لو إعادة المحاولة رجّعت تعريف كمان، يبقى مفيش رد', async () => {
  const alone = SPILL_ALONE;
  const d = await X.decide({ reply: alone, userText: 'إيه الأخبار؟', off: false, aborted: false, retry: () => ({ text: alone }) });
  assert.equal(d.ok, false);
});

test('لو إعادة المحاولة رجّعت رد عادي، ده اللي بيوصل', async () => {
  const alone = SPILL_ALONE;
  const d = await X.decide({ reply: alone, userText: 'إيه الأخبار؟', off: false, aborted: false, retry: () => ({ text: 'الدنيا ماشية، وإنت عامل إيه؟' }) });
  assert.equal(d.ok, true);
  assert.equal(d.reply, 'الدنيا ماشية، وإنت عامل إيه؟');
});

test('الشرطة الواحدة سطر فاصل: NV_TOOLDEF_SEP بتطابقها', () => {
  const sep = X.sep;
  for (const t of ['—', '-', '---', '——', ' *** ', '=']) {
    assert.equal(sep.test(t), true, 'الفاصل مش متطابق: ' + JSON.stringify(t));
  }
  for (const t of ['— نص', 'كلام']) {
    assert.equal(sep.test(t), false, 'ده مش فاصل واتحسب فاصل: ' + JSON.stringify(t));
  }
});

test('رد عادي بيتسيب زي ما هو', async () => {
  const t = 'أهلاً يا فتحي، تحب نبدأ بإيه النهاردة؟';
  assert.equal(X.strip(t), t);
  const d = await X.decide({ reply: t, userText: 'صباح الخير', off: false, aborted: false, retry: () => ({ text: '' }) });
  assert.equal(d.ok, true);
  assert.equal(d.reply, t);
});

test('رد فيه كلمة description في نص عادي مايتشالش', () => {
  const t = 'الوصف اللي في الصفحة مش واضح، تحب أقراه تاني؟';
  assert.equal(X.strip(t), t);
});

test('خط فاصل في رد عادي من غير تعريف مايتشالش', () => {
  const t = 'خلاص كده\n—\nلو عايز نكمل قوللي';
  assert.equal(X.strip(t), t);
});

test('سطر الفاصل لوحده جزء من البلوك (شرطة واحدة، زي اللي فتحي كتبه)', () => {
  const rows = ['—', 'name: x', 'description: y', '—', '1. قاعدة'].join('\n');
  assert.equal(X.strip(rows), '', 'البلوك بالشرطات ماتشالش كله: ' + JSON.stringify(X.strip(rows)));
});
