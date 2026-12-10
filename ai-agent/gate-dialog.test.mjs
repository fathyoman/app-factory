/* تستات شاشة الموافقة، بنفس طريقة mic-layer.test.mjs: كل تست بيتشغل في عملية node لوحده.
 * التشغيل:  node ai-agent/gate-dialog.test.mjs
 */
import { execFileSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const target = join(here, 'gate-dialog.js');

const stub = `
globalThis.window = globalThis;
const nodes = [];
function node(tag) {
  return { tag: tag, style: { cssText: '' }, textContent: '', children: [], parentNode: null,
    appendChild(c) { c.parentNode = this; this.children.push(c); return c; },
    removeChild(c) { const i = this.children.indexOf(c); if (i >= 0) { this.children.splice(i, 1); c.parentNode = null; } return c; },
    addEventListener(ev, fn) { this.on = this.on || {}; this.on[ev] = fn; },
    click() { if (this.on && this.on.click) { this.on.click(); } } };
}
globalThis.document = {
  body: node('body'),
  createElement(t) { const n = node(t); nodes.push(n); return n; },
};
function buttons() { return nodes.filter(n => n.tag === 'button'); }
function lastButton(label) { const b = buttons().filter(x => x.textContent === label); return b[b.length - 1]; }
const sleep = ms => new Promise(r => setTimeout(r, ms));
const pass = m => { console.log('PASS: ' + m); process.exit(0); };
const fail = m => { console.log('FAIL: ' + m); process.exit(1); };
`;

const tests = {
  t1_shows_three_buttons_and_answers_once: `
    const calls = [];
    globalThis.Android = { gateAnswer(id, how) { calls.push([id, how]); return '{"ok":true}'; }, toast() {} };
    await import(${JSON.stringify(target)});
    const ok = window.__novaGateAsk('{"id":"gate-1","action":"save_file","question":"نوفا عايزة تكتب في «downloads»"}');
    if (!ok) return fail('dialog did not open');
    if (buttons().length !== 3) return fail('expected 3 buttons, got ' + buttons().length);
    if (!nodes.some(n => n.textContent && n.textContent.indexOf('downloads') >= 0)) return fail('question text not shown');
    lastButton('مرة واحدة').click();
    if (calls.length !== 1 || calls[0][0] !== 'gate-1' || calls[0][1] !== 'once') return fail('answer call wrong: ' + JSON.stringify(calls));
    if (window.__novaGate.current()) return fail('dialog stayed open');
    pass('three buttons, answer sent once, dialog closed');`,

  t2_always_sends_always: `
    const calls = [];
    globalThis.Android = { gateAnswer(id, how) { calls.push([id, how]); return '{"ok":true}'; }, toast() {} };
    await import(${JSON.stringify(target)});
    window.__novaGateAsk({ id: 'gate-2', action: 'device_command', question: 'q' });
    lastButton('دايماً').click();
    if (calls.length !== 1 || calls[0][1] !== 'always') return fail('expected always, got ' + JSON.stringify(calls));
    pass('always is passed through');`,

  t3_reject_sends_reject_and_runs_nothing: `
    const calls = [];
    let ran = 0;
    globalThis.Android = { gateAnswer(id, how) { calls.push([id, how]); return '{"ok":false}'; }, toast() {} };
    globalThis.NovaBridge = { labsRun() { ran++; return 'x'; } };
    await import(${JSON.stringify(target)});
    window.__novaGateAsk({ id: 'gate-3', action: 'device_command', args: { tool: 'labs' }, question: 'q' });
    lastButton('رفض').click();
    if (calls.length !== 1 || calls[0][1] !== 'reject') return fail('expected reject');
    if (ran !== 0) return fail('a rejected action ran');
    pass('reject is passed through and nothing runs');`,

  t4_retry_reissues_the_same_call: `
    globalThis.Android = { gateAnswer() { return '{"ok":true,"retry":true}'; }, toast() {} };
    const seen = [];
    globalThis.NovaBridge = { labsRun(a, b) { seen.push(['labsRun', a, b]); return 'تم: عرض الصلاحيات'; } };
    await import(${JSON.stringify(target)});
    window.__novaGateAsk({ id: 'gate-4', action: 'device_command', args: { tool: 'labs', arg: 'appops' }, question: 'q' });
    lastButton('مرة واحدة').click();
    if (seen.length !== 1 || seen[0][1] !== 'labs' || seen[0][2] !== 'appops') return fail('retry did not re-issue the call: ' + JSON.stringify(seen));
    if (!nodes.some(n => n.textContent && n.textContent.indexOf('تم: عرض الصلاحيات') >= 0)) return fail('result was not shown');
    pass('retry re-issues the same call and shows its text');`,

  t5_grant_and_revoke_go_to_their_own_bridge: `
    globalThis.Android = { gateAnswer() { return '{"ok":true,"retry":true}'; }, toast() {} };
    const seen = [];
    globalThis.NovaBridge = { grantAll(p) { seen.push(['grantAll', p]); return 'ok'; }, revoke(p, perm) { seen.push(['revoke', p, perm]); return 'ok'; }, labsRun() { seen.push(['labsRun']); return 'x'; } };
    await import(${JSON.stringify(target)});
    window.__novaGateAsk({ id: 'g5', action: 'device_command', args: { tool: 'grant', arg: 'com.whatsapp' }, question: 'q' });
    lastButton('دايماً').click();
    window.__novaGateAsk({ id: 'g6', action: 'device_command', args: { tool: 'revoke', arg: 'com.x', perm: 'op:CAMERA' }, question: 'q' });
    lastButton('مرة واحدة').click();
    if (seen.length !== 2 || seen[0][0] !== 'grantAll' || seen[1][0] !== 'revoke' || seen[1][2] !== 'op:CAMERA') return fail('dispatch wrong: ' + JSON.stringify(seen));
    pass('grant and revoke reach their own bridge methods');`,

  t6_no_gate_answer_means_no_dialog: `
    let toasts = 0;
    globalThis.Android = { toast() { toasts++; } };
    await import(${JSON.stringify(target)});
    const ok = window.__novaGateAsk({ id: 'g7', action: 'share', question: 'q' });
    if (ok) return fail('dialog opened without a way to answer');
    if (toasts !== 1) return fail('no toast for an old build');
    pass('an old APK gets a toast and no dead dialog');`,

  t7_bad_payload_is_ignored: `
    globalThis.Android = { gateAnswer() { return '{"ok":true}'; }, toast() {} };
    await import(${JSON.stringify(target)});
    if (window.__novaGateAsk('not json')) return fail('bad json opened a dialog');
    if (window.__novaGateAsk({})) return fail('a question with no id opened a dialog');
    pass('bad payloads are ignored');`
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
    process.stdout.write(out.toString());
  } catch (e) {
    bad++;
    const o = e.stdout?.toString() || '';
    process.stdout.write(o);
    if (!o.length) { console.log('FAIL ' + name + ': ' + e.message); }
  }
}
console.log(bad ? ('FAILURES: ' + bad) : 'ALL PASS');
process.exit(bad ? 1 : 0);
