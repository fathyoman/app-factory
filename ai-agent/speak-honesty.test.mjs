/* أداة speak: "تم" معناها الصوت بدأ فعلًا، مش إننا طلبناه.
 * التشغيل:  node ai-agent/speak-honesty.test.mjs
 *
 * اللي بيتأكد منه فعليًا: الدالة اللي بتستنى إشارة البدء، بأربع حالات: المحرك بيقول بدأ، المحرك بيرمي،
 * المحرك ساكت (فبتقول اتطلب)، وإن __onSpeakStart بيرجع زي ما كان بعد كل حالة. اللي مابيتأكدش منه:
 * الصوت نفسه على الموبايل.
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const PAGE = readFileSync(join(here, 'index.html'), 'utf8');

let failed = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failed++; console.log('FAIL: ' + m); };
const eq = (a, b, m) => (a === b ? ok(m) : bad(m + ' (expected ' + JSON.stringify(b) + ', got ' + JSON.stringify(a) + ')'));

const A = 'function nvSpeakStarted(';
const i = PAGE.indexOf(A);
if (i < 0) { bad('nvSpeakStarted is not in the page'); process.exit(1); }
const j = PAGE.indexOf('\nasync function runToolInner(', i);
globalThis.window = globalThis;
(0, eval)(PAGE.slice(i, j));

const run = async () => {
  /* 1) the engine reports the start */
  let said = '';
  globalThis.speakReply = (t) => { said = t; setTimeout(() => globalThis.__onSpeakStart && globalThis.__onSpeakStart(), 5); };
  const prev = () => {};
  globalThis.__onSpeakStart = prev;
  eq(await globalThis.nvSpeakStarted('أهلا', 500), true, 'a start from the engine is reported as started');
  eq(said, 'أهلا', 'the text is what was handed to the engine');
  eq(globalThis.__onSpeakStart, prev, 'the page callback is put back afterwards');

  /* 2) the engine throws: not started */
  globalThis.speakReply = () => { throw new Error('no engine'); };
  eq(await globalThis.nvSpeakStarted('أهلا', 200), false, 'an engine that throws is not "started"');

  /* 3) the engine says nothing: not started, and it does not hang */
  globalThis.speakReply = () => {};
  const t0 = Date.now();
  eq(await globalThis.nvSpeakStarted('أهلا', 60), false, 'silence is not "started"');
  eq(Date.now() - t0 < 2000, true, 'and it gives up instead of waiting forever');

  /* 4) the tool itself no longer answers "تم" on its own */
  const tool = PAGE.slice(PAGE.indexOf("if(name==='speak'){"), PAGE.indexOf("if(name==='toast'"));
  eq(tool.indexOf("return 'تم'") < 0, true, 'the speak tool no longer says "done" by itself');
  eq(tool.indexOf('nvSpeakStarted(') > 0, true, 'it waits for the start signal');
  eq(tool.indexOf('اتطلب الكلام') > 0, true, 'and it has the honest answer for when the signal never comes');
};

run().then(() => process.exit(failed ? 1 : 0), (e) => { bad('threw: ' + e.message); process.exit(1); });
