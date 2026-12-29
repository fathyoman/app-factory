/* تستات عدّاد الرد (تحميل الموديل / أول توكن / الرد كامل) — نفس طريقة phone-task.test.mjs:
 * الكود بيتقص من index.html نفسه، وكل تست في عملية node لوحده.
 * التشغيل: node ai-agent/perf-counter.test.mjs
 */
import { execFileSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const target = join(here, 'index.html');

const stub = `
import { readFileSync } from 'node:fs';
globalThis.window = globalThis;
const PAGE = readFileSync(${JSON.stringify(target)}, 'utf8');
const S = "var NV_PERF_KEY='nvPerfRing';";
const E = 'function offlineJob(';
const start = PAGE.indexOf(S);
const end = PAGE.indexOf(E, start);
if (start < 0 || end < 0) { console.log('FAIL: the perf block is not in the page'); process.exit(1); }
const BLOCK = PAGE.slice(start, end);
const store = new Map();
globalThis.localStorage = {
  getItem: k => (store.has(k) ? store.get(k) : null),
  setItem: (k, v) => store.set(k, String(v)),
  removeItem: k => store.delete(k),
};
globalThis.__status = {};
globalThis.brainB = () => ({ statusJson: () => JSON.stringify(globalThis.__status) });
(0, eval)(BLOCK);
const pass = m => { console.log('PASS: ' + m); process.exit(0); };
const fail = m => { console.log('FAIL: ' + m); process.exit(1); };
`;

const tests = {
  t1_empty_says_nothing_recorded: `
    if (!/لسه مفيش رد/.test(nvPerfLine())) return fail('empty state not stated: ' + nvPerfLine());
    pass('empty counter says nothing is recorded yet');`,

  t2_average_of_three: `
    nvPerfAdd({ loadMs: 3000, firstMs: 1200, totalMs: 6000, tps: 9, pssMb: 300, ts: 1 });
    nvPerfAdd({ loadMs: 0,    firstMs: 900,  totalMs: 3000, tps: 11, pssMb: 310, ts: 2 });
    nvPerfAdd({ loadMs: 1500, firstMs: 1500, totalMs: 9000, tps: 8, pssMb: 320, ts: 3 });
    const line = nvPerfLine();
    if (!/متوسط 3 رد/.test(line)) return fail('count wrong: ' + line);
    /* التحميل: اللي صفر بيتشال من المتوسط، فالمتوسط (3000+1500)/2 = 2250 */
    if (!/تحميل 2250ms/.test(line)) return fail('load average ignores the zero-load reply: ' + line);
    /* أول توكن: (1200+900+1500)/3 = 1200 */
    if (!/أول توكن 1200ms/.test(line)) return fail('first-token average wrong: ' + line);
    /* كامل: (6000+3000+9000)/3 = 6000 */
    if (!/كامل 6000ms/.test(line)) return fail('total average wrong: ' + line);
    if (!/آخر رد/.test(line)) return fail('last reply line missing: ' + line);
    pass('averages computed from the recorded replies');`,

  t3_ring_keeps_twenty: `
    for (let i = 1; i <= 25; i++) nvPerfAdd({ loadMs: i, firstMs: i, totalMs: i, tps: 0, pssMb: 0, ts: i });
    const a = nvPerfAll();
    if (a.length !== 20) return fail('ring kept ' + a.length + ' records');
    if (a[0].ts !== 6) return fail('ring kept the wrong window: first ts ' + a[0].ts);
    if (a[19].ts !== 25) return fail('ring lost the newest: last ts ' + a[19].ts);
    pass('ring keeps the last 20 replies');`,

  t4_snapshot_reads_the_bridge: `
    globalThis.__status = { lastModelLoadMs: 1200, firstMs: 900, lastMs: 4000, tokensPerSec: 12.5, pssMb: 340 };
    const s = nvPerfSnap();
    if (s.loadMs !== 1200) return fail('loadMs ' + s.loadMs);
    if (s.firstMs !== 900) return fail('firstMs ' + s.firstMs);
    if (s.totalMs !== 4000) return fail('totalMs ' + s.totalMs);
    if (s.tps !== 12.5) return fail('tps ' + s.tps);
    if (s.pssMb !== 340) return fail('pssMb ' + s.pssMb);
    /* الجسر بيرجع -1 لما مفيش تحميل حصل في الرد ده: لازم تتقال صفر مش -1 */
    globalThis.__status = { lastModelLoadMs: -1, firstMs: 700, lastMs: 2000, tokensPerSec: 0, pssMb: 300 };
    const z = nvPerfSnap();
    if (z.loadMs !== 0) return fail('negative load not zeroed: ' + z.loadMs);
    pass('snapshot takes the bridge numbers and zeroes a missing load');`,

  t5_bridge_failure_does_not_throw: `
    globalThis.brainB = () => { throw new Error('no bridge'); };
    const s = nvPerfSnap();
    if (s.loadMs !== 0 || s.totalMs !== 0) return fail('a broken bridge produced numbers: ' + JSON.stringify(s));
    pass('a broken bridge records zeros instead of throwing');`,

  t6_only_a_finished_reply_is_recorded: `
    const src = PAGE;
    const okLine = "if(v&&v.ok){try{nvPerfAdd(nvPerfSnap());}catch(e){}}";
    if (src.indexOf(okLine) < 0) return fail('offlineJob does not record on a successful reply');
    const i = src.indexOf('function finish(v)');
    const j = src.indexOf('var iv=setInterval', i);
    const body = src.slice(i, j);
    if (body.indexOf(okLine) < 0) return fail('the record call is not inside finish()');
    if ((src.match(/nvPerfAdd\\(/g) || []).length > 2) return fail('the counter is recorded from more than one place');
    pass('only a reply that actually finished is recorded');`,

  t7_shown_in_the_diagnostics_screen: `
    const i = PAGE.indexOf('function dgRender()');
    const j = PAGE.indexOf('}', PAGE.indexOf('t.textContent', i));
    const body = PAGE.slice(i, j);
    if (body.indexOf('nvPerfLine()') < 0) return fail('dgRender does not show the perf line');
    pass('the diagnostics screen shows the counter');`,
};

let bad = 0;
for (const [name, body] of Object.entries(tests)) {
  const src = stub + `
(async () => {
${body}
})();
await new Promise(r => setTimeout(r, 4000)); fail('timeout');`;
  try {
    const out = execFileSync(process.execPath, ['--input-type=module', '-e', src], { stdio: 'pipe', timeout: 15000 });
    process.stdout.write('[' + name + '] ' + out.toString());
  } catch (e) {
    bad++;
    const o = e.stdout?.toString() || '';
    process.stdout.write('[' + name + '] ' + o);
    if (!o.length) { console.log('FAIL ' + name + ': ' + e.message); }
  }
}
console.log(bad ? ('FAILED ' + bad) : 'ALL PASS');
process.exit(bad ? 1 : 0);
