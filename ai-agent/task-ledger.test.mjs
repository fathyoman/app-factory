/* تستات «قرار واحد لكل مهمة»: نفس الفعل بنفس المعاملات ما يتكررش في نفس المهمة، والفعل الجديد
 * أو المعاملات اللي اتغيرت بتاخد قرارها لوحدها. التشغيل: node ai-agent/task-ledger.test.mjs */
import { execFileSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import { readFileSync } from 'node:fs';

const here = dirname(fileURLToPath(import.meta.url));
const page = join(here, 'index.html');

const stub = `
import { readFileSync } from 'node:fs';
globalThis.window = globalThis;
const PAGE = readFileSync(${JSON.stringify(page)}, 'utf8');
function cut(a, b) {
  const i = PAGE.indexOf(a), j = PAGE.indexOf(b, i);
  if (i < 0 || j < 0) { console.log('FAIL: block not found: ' + a); process.exit(1); }
  return PAGE.slice(i, j);
}
const LEDGER = cut('/* قرار واحد لكل مهمة', 'async function runTool(name,args){');
const KEY = cut('function ledgerKey(name,args){', 'async function runTool(name,args){');
(0, eval)(LEDGER);
(0, eval)(KEY);
const pass = m => { console.log('PASS: ' + m); process.exit(0); };
const fail = m => { console.log('FAIL: ' + m); process.exit(1); };
const sleep = ms => new Promise(r => setTimeout(r, ms));
`;

const tests = {
  t1_same_action_same_key: `
    const a = ledgerKey('send_whatsapp', { to: 'Ahmed', text: 'hi' });
    const b = ledgerKey('send_whatsapp', { text: 'hi', to: 'Ahmed' });
    if (a !== b) return fail('key order changed the key: ' + a + ' vs ' + b);
    if (ledgerKey('send_whatsapp', { to: 'Ahmed', text: 'bye' }) === a) return fail('different text got the same key');
    if (ledgerKey('send_sms', { to: 'Ahmed', text: 'hi' }) === a) return fail('different action got the same key');
    pass('same action and parameters give one key, any change gives another');`,

  t2_new_task_clears: `
    TASKLEDGER[ledgerKey('send_whatsapp', { to: 'x' })] = true;
    if (Object.keys(TASKLEDGER).length !== 1) return fail('ledger did not record');
    taskReset();
    if (Object.keys(TASKLEDGER).length !== 0) return fail('taskReset left entries behind');
    pass('a new message from Fathy starts with an empty ledger');`,

  t3_run_tool_consults_the_ledger: `
    const src = PAGE;
    if (src.indexOf('if(kind!==\\'read\\'&&TASKLEDGER[_lk])') < 0) return fail('runTool does not check the ledger before running');
    if (src.indexOf('TASKLEDGER[_lk]=true;') < 0) return fail('runTool does not record the action after it runs');
    /* المهم إن taskReset() بتحصل في أول send() وقبل أي مزوّد — مش إنها أول سطر بالحرف.
       الشكل القديم كان بيربط التست بمسافات وأول سطر، فأي سطر يتزاد قبله كان بيوقّعه. */
    const sendAt = src.indexOf('async function send(');
    if (sendAt < 0) return fail('send() is not in the page');
    const resetAt = src.indexOf('taskReset();', sendAt);
    if (resetAt < 0) return fail('send() does not reset the ledger');
    if (resetAt - sendAt > 400) return fail('the ledger reset is not at the start of send()');
    const providerAt = ['chatGemini(', 'chatOAI('].map(n => src.indexOf(n, sendAt)).filter(k => k > 0).sort((a, b) => a - b)[0];
    if (providerAt && resetAt > providerAt) return fail('the ledger resets after a provider is already called');
    pass('the ledger is checked before a write, set after it, and reset per message');`,
};

let bad = 0;
for (const [name, body] of Object.entries(tests)) {
  const src = stub + `
(async () => {
${body}
})();
await sleep(4000); fail('timeout');`;
  try {
    const out = execFileSync(process.execPath, ['--input-type=module', '-e', src], { stdio: 'pipe', timeout: 15000 });
    process.stdout.write('[' + name + '] ' + out.toString());
  } catch (e) {
    bad++;
    const o = e.stdout?.toString() || '';
    process.stdout.write('[' + name + '] ' + o);
    if (!o.length) console.log('FAIL ' + name + ': ' + e.message);
  }
}
console.log(bad ? ('FAILURES: ' + bad) : 'ALL PASS');
process.exit(bad ? 1 : 0);
