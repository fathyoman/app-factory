/* Test: قطع الدور بيبلّغ الجسر (عيب nvAbort_).
 *
 * العيب (٢٦ ديسمبر): abandonJob كان بيتنادى في المهلة بس (سطر 3064). لو الدور اتقطع بأي طريق
 * تاني — حارس الدور، أو زرار إيقاف — المهمة المحلية تفضل ماسكة المكان، والسؤال اللي بعده
 * يتزنق وراها أو يترفض. النتيجة اللي فتحي بيحسها: يسأل، يستنى، يسأل تاني، يلاقي «مشغول».
 *
 * الإصلاح المقاس هنا:
 *  ١. offlineJob بيسجّل رقم المهمة الشغالة (NV_JOB_ID) وبيفضّيه في كل طريق خروج.
 *  ٢. nvAbortTurn بتبلّغ الجسر بـjobAbandon وتفضّي الرقم.
 *  ٣. nvStopTurn (زرار الإيقاف) بتقطع الدور فورًا بدل انتظار المهلة.
 *  ٤. حارس الدور لما يضرب بالمهلة بيبلّغ الجسر كمان.
 *
 * Run: node --test ai-agent/turn-abort.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const html = readFileSync(join(here, 'index.html'), 'utf8');

function fn(name) {
  const re = new RegExp('(?:^|\\n)function ' + name + '\\s*\\(', 'g');
  const m = re.exec(html);
  if (!m) { throw new Error('not found: ' + name); }
  let i = html.indexOf('{', m.index + m[0].length - 1);
  let depth = 0;
  for (; i < html.length; i++) {
    if (html[i] === '{') { depth++; } else if (html[i] === '}') { depth--; if (depth === 0) { i++; break; } }
  }
  return html.slice(m.index, i);
}

function makeSandbox(pollsBeforeDone) {
  const g = {
    said: [], abandoned: [], busy: false, CHATGEN: 0, polls: 0,
    bandStart() {}, bandEnd() {}, bandStep() {}, nvLog() {},
    nvSay(t) { g.said.push(t); },
    novaSetBusy(v) { g.busy = !!v; },
    document: { getElementById() { return null; } },
    setInterval, clearInterval, setTimeout, clearTimeout, Date, Promise, console,
    TEXTGEN_MS: 40000,
    /* ٣١ ديسمبر: الرد المحلي بيتنضّف من وسوم التفكير جوه finish — العارض ده بيسيب النص زي ما هو. */
    nvStripThink: (t) => String(t == null ? '' : t)
  };
  g.brainB = () => g.brain;
  g.brain = {
    jobStart: () => JSON.stringify({ id: 7 }),
    jobPoll: () => {
      g.polls++;
      if (pollsBeforeDone != null && g.polls > pollsBeforeDone) { return JSON.stringify({ ok: true, text: 'تمام' }); }
      return JSON.stringify({ pending: true });
    },
    jobAbandon: (id) => { g.abandoned.push(id); return '{"abandoned":true}'; }
  };
  const src = ['offlineJob', 'abandonJob', 'nvAbortTurn', 'nvStopTurn'].map(fn).join('\n');
  const run = new Function('g', 'with(g){' + src +
    '\nreturn {offlineJob:offlineJob,nvAbortTurn:nvAbortTurn,nvStopTurn:nvStopTurn,getJob:function(){return NV_JOB_ID;},setJob:function(v){NV_JOB_ID=v;}};}');
  g.api = run(g);
  return g;
}

test('offlineJob بيسجّل رقم المهمة وبيفضّيه بعد ما تخلص', async () => {
  const s = makeSandbox(2);
  const p = s.api.offlineJob('ask', 'sys', 'q', 3000);
  assert.equal(s.api.getJob(), 7, 'الرقم مش متسجّل والمهمة شغالة');
  const r = await p;
  assert.equal(r.ok, true);
  assert.equal(s.api.getJob(), 0, 'الرقم فضل مسجّل بعد ما المهمة خلصت');
});

test('nvAbortTurn بيبلّغ الجسر ويفضّي الرقم', async () => {
  const s = makeSandbox(2);
  const p = s.api.offlineJob('ask', 'sys', 'q', 3000);
  assert.equal(s.api.getJob(), 7);
  const id = s.api.nvAbortTurn();
  assert.equal(id, 7);
  assert.deepEqual(s.abandoned, [7], 'الجسر مابلّغش إن الصفحة بطلت تستنى');
  assert.equal(s.api.getJob(), 0);
  await p;
});

test('nvStopTurn بيقفل الدور فورًا وبيبلّغ الجسر', async () => {
  const s = makeSandbox(2);
  const p = s.api.offlineJob('ask', 'sys', 'q', 3000);
  const before = s.CHATGEN;
  const id = s.api.nvStopTurn();
  assert.equal(id, 7);
  assert.deepEqual(s.abandoned, [7]);
  assert.equal(s.CHATGEN, before + 1, 'الدور ماقفلش (CHATGEN)');
  assert.equal(s.busy, false, 'الواجهة فضلت مشغولة');
  /* النص بقى بيقول الحقيقة: الرد اتلغى والتوليد بيكمل — مش «وقفت». */
  assert.ok(s.said.some((t) => t.indexOf('اتلغى') === 0), 'مفيش كلام يقول إن الرد اتلغى');
  assert.ok(s.said.every((t) => t.indexOf('وقفت') !== 0), 'لسه بيقول «وقفت» والتوليد بيكمّل');
  await p;
});

test('قطع دور من غير مهمة شغالة: مفيش بلاغ كدب ومفيش كسر', () => {
  const s = makeSandbox(null);
  assert.equal(s.api.nvAbortTurn(), 0);
  assert.deepEqual(s.abandoned, []);
  s.api.nvStopTurn();
  assert.ok(s.said.some((t) => t.indexOf('مفيش رد') === 0));
});

test('حارس الدور بيبلّغ الجسر لما يضرب بالمهلة', () => {
  const i = html.indexOf('function nvTurnGuard(');
  assert.ok(i > 0);
  const body = html.slice(i, i + 900);
  assert.match(body, /indexOf\('timeout'\)===0\)\{try\{nvAbortTurn\(\)/);
});

test('زرار الإيقاف موجود وموصول وظاهر مع الدور بس', () => {
  assert.ok(html.includes('id="nvStopTurnBtn"'), 'الزرار مش موجود');
  assert.ok(html.includes('onclick="nvStopTurn()"'), 'الزرار مش موصول');
  const i = html.indexOf('function novaSetBusy(value)');
  const body = html.slice(i, i + 500);
  assert.ok(body.includes('nvStopTurnBtn'), 'الزرار مابيتظهرش ويختفي مع الدور');
});
