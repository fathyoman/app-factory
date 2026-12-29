/* تست النسخ الاحتياطي والاسترجاع من الشات.
 * التشغيل:  node ai-agent/backup.test.mjs
 *
 * اللي بيتأكد منه فعليًا: إن النسخة بتتكتب بالشكل اللي الاسترجاع بيقراه، وإن كل فشل بيطلع بالبادئة
 * الثابتة، وإن الاسترجاع بيسأل قبل ما يمسح، ولو الاعتذار أو نسخة الأمان فشلت مفيش حاجة بتتمسح.
 * اللي مابيتأكدش منه: الكتابة الحقيقية على الموبايل — الجسر (MainActivity) متأكد منه بالنص بس،
 * ومحدش شغّله.
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const repo = join(here, '..');
const PAGE = readFileSync(join(here, 'index.html'), 'utf8');
const JAVA = readFileSync(join(repo, 'app/src/main/java/com/builder/htmlapp/MainActivity.java'), 'utf8');

let failed = 0;
const ok = m => console.log('PASS: ' + m);
const bad = m => { failed++; console.log('FAIL: ' + m); };
const eq = (a, b, m) => (a === b ? ok(m) : bad(m + ' (expected ' + JSON.stringify(b) + ', got ' + JSON.stringify(a) + ')'));

const A = '/* ===== النسخ الاحتياطي والاسترجاع =====';
const B = '/* ===== نهاية النسخ الاحتياطي ===== */';
const i = PAGE.indexOf(A), j = PAGE.indexOf(B);
if (i < 0 || j < 0) { bad('the backup block is not in the page'); process.exit(1); }

/* ---------- a page-shaped world ---------- */
const world = {};
function reset() {
  world.msgs = [{ role: 'user', text: 'قديم', ts: 1 }];
  world.cleared = 0;
  world.added = [];
  world.loadRecent = 0;
  world.saved = null;
  world.picked = null;
  world.answer = true;
  world.bridge = 'ok';
  world.chatsSaved = 0;
  if (globalThis.localStorage) { globalThis.localStorage._m.clear(); }
}
reset();

/* The payload reads preferences out of localStorage now, so the world needs one. */
globalThis.localStorage = {
  _m: new Map(),
  getItem(k) { return this._m.has(k) ? this._m.get(k) : null; },
  setItem(k, v) { this._m.set(k, String(v)); },
  removeItem(k) { this._m.delete(k); },
};
globalThis.window = globalThis;
globalThis.CHATS = [{ id: 'c0', name: 'المحادثة الأولى', ts: 0 }];
globalThis.CUR = 'c0';
globalThis.CHATGEN = 0;
globalThis.summary = '';
globalThis.sumCount = 0;
globalThis.loadRecent = async () => { world.loadRecent++; };
globalThis.chatsSave = async () => { world.chatsSaved++; };
globalThis.confirmCard = async () => world.answer;
globalThis.nvPickedFile = async () => world.picked;
/* btoa and unescape exist in node; the page uses them to carry Arabic through base64. */
globalThis.btoa = globalThis.btoa || (s => Buffer.from(s, 'binary').toString('base64'));
globalThis.DB = {
  all: async () => world.msgs.slice(),
  clearAll: async () => { world.cleared++; world.msgs = []; },
  tx: async (t, m, fn) => { fn({ add: o => { world.added.push(o); world.msgs.push(o); } }); },
  setMeta: async (k, v) => { world.saved = world.saved || {}; world.saved[k] = v; },
};
globalThis.Android = {
  saveBackup(b64) {
    if (world.bridge === 'missing') { throw new Error('no bridge'); }
    if (world.bridge === 'fail') { return JSON.stringify({ ok: false, why: 'القرص مليان' }); }
    const raw = Buffer.from(b64, 'base64');
    world.written = raw.toString('utf8');
    world.writtenBytes = raw.length;
    /* The bridge reads the file back and reports the size it found, so a fixture that models it has
       to say the same: bytes is the size on disk after the read-back, not the size we asked for. */
    if (world.bridge === 'short') { return JSON.stringify({ ok: true, name: 'nova-backup-short.json', bytes: raw.length - 10, verified: true }); }
    return JSON.stringify({ ok: true, name: 'nova-backup-2026-12-13-1800.json', bytes: raw.length, verified: true });
  },
  restoreFile() { return JSON.stringify({ ok: true }); },
};
/* ٢٧ ديسمبر: الدالة بقت ترجّع غلاف (nvToolFail) — الغلاف لازم يكون محمّل قبل الـeval. */
{
  const ci = PAGE.indexOf('var NV_TOOL_CODES=');
  const ni = PAGE.indexOf('function nvToolNorm(');
  let d = 0, end = -1;
  for (let k = PAGE.indexOf('{', ni); k < PAGE.length; k++) {
    if (PAGE[k] === '{') d++;
    else if (PAGE[k] === '}') { d--; if (d === 0) { end = k + 1; break; } }
  }
  (0, eval)(PAGE.slice(ci, end));
}
(0, eval)(PAGE.slice(i, j));
/* حالة الرد في الصفحة متغيّر عام بره الشريحة اللي بنفكّها — التست بيعرّفه عشان يطبّع الكود،
   مش العكس. (ودي كمان الحالة الطبيعية: مفيش رد شغال.) */
globalThis.busy = false;

/* ---------- 1) the backup file the restore can read back ---------- */
{
  reset();
  const out = await globalThis.nvBackupData();
  const j2 = JSON.parse(world.written);
  eq(j2.app, 'mosaadi', 'the backup carries the app marker the importer looks for');
  eq(j2.version, 4, 'the backup keeps the same version the settings backup writes');
  eq(j2.messages.length, 1, 'every message is in the backup');
  eq(Array.isArray(j2.chats) && j2.chats.length, 1, 'the chat list travels with it');
  ok('the reply names the file and the count: ' + out);
  eq(out.indexOf('nova-backup-2026-12-13-1800.json') > 0, true, 'the reply states the real file name');
}

/* ---------- 2) a backup that did not happen says so ---------- */
{
  reset();
  world.bridge = 'fail';
  const out = await globalThis.nvBackupData();
  eq(out.indexOf('مفيش نسخة احتياطية: ') === 0, true, 'a failed write starts with the fixed prefix');
  eq(out.indexOf('القرص مليان') > 0, true, 'and it says the reason it got');
}
{
  reset();
  const keep = globalThis.Android.saveBackup;
  delete globalThis.Android.saveBackup;
  const out = await globalThis.nvBackupData();
  eq(out.indexOf('مفيش نسخة احتياطية: ') === 0, true, 'a missing bridge is a loud failure, not a quiet success');
  globalThis.Android.saveBackup = keep;
}

/* ---------- 2b) a write that does not match what we wrote is a failure ---------- */
{
  reset();
  world.bridge = 'short';
  const out = await globalThis.nvBackupData();
  eq(out.indexOf('مفيش نسخة احتياطية') === 0, true, 'a short write is not reported as a backup: ' + out);
  eq(out.indexOf('مضمونة') > 0, true, 'and it says the copy is not verified');
}

/* ---------- 2c) the file carries every store, and no key ---------- */
{
  reset();
  globalThis.localStorage.setItem('aiNotes', JSON.stringify([{ ts: 1, text: 'ملاحظة' }]));
  globalThis.localStorage.setItem('aiTasks', JSON.stringify([{ title: 'مهمة', p: 2, done: false }]));
  globalThis.localStorage.setItem('aiRoutines', JSON.stringify([{ time: '07:00', prompt: 'صباح' }]));
  globalThis.localStorage.setItem('aiCustomSkills', JSON.stringify([{ id: 'c1', name: 'مهارة', text: 'خطوات' }]));
  globalThis.localStorage.setItem('aiPacks', JSON.stringify({ c1: true }));
  globalThis.localStorage.setItem('aiProvider', 'gemini');
  globalThis.localStorage.setItem('geminiKey', 'AIzaSECRETKEYVALUE');
  globalThis.localStorage.setItem('aiGhTok', 'ghp_SECRETTOKEN');
  const out = await globalThis.nvBackupData();
  const saved = JSON.parse(world.written);
  eq(out.indexOf('اتعملت نسخة احتياطية') === 0, true, 'a verified write is reported as a backup: ' + out);
  eq(saved.notes.length, 1, 'notes are in the file');
  eq(saved.tasks.length, 1, 'tasks are in the file');
  eq(saved.routines.length, 1, 'routines are in the file');
  eq(saved.skills.length, 1, 'skills are in the file');
  eq(Object.keys(saved.packs).length, 1, 'the enabled packs are in the file');
  eq(saved.prefs.aiProvider, 'gemini', 'preferences are in the file');
  eq(world.written.indexOf('AIzaSECRETKEYVALUE') < 0, true, 'the provider key is not in the file');
  eq(world.written.indexOf('ghp_SECRETTOKEN') < 0, true, 'the GitHub token is not in the file');
  eq(out.indexOf('مفاتيح المزودين') > 0, true, 'and the answer says the keys are not inside');
}

/* ---------- 3) restore asks first ---------- */
{
  reset();
  world.answer = false;
  const out = await globalThis.nvRestoreData();
  eq(world.cleared, 0, 'saying no clears nothing');
  eq(world.added.length, 0, 'saying no adds nothing');
  eq(out.indexOf('اتلغى') === 0, true, 'saying no is reported as cancelled: ' + out);
}

/* ---------- 4) no safety backup, no restore ---------- */
{
  reset();
  world.bridge = 'fail';
  const out = await globalThis.nvRestoreData();
  eq(world.cleared, 0, 'a failed safety backup means the old chats are left alone');
  eq(out.indexOf('مفيش استرجاع: ') === 0, true, 'and it fails with the fixed prefix: ' + out);
  eq(world.msgs.length, 1, 'the messages that were there are still there');
}

/* ---------- 5) a good restore ---------- */
{
  reset();
  world.picked = { ok: true, name: 'nova-backup-old.json', text: JSON.stringify({
    app: 'mosaadi', version: 4, chats: [{ id: 'c9', name: 'محادثة قديمة', ts: 5 }],
    summary: 'ملخص قديم', sumCount: 2, messages: [{ role: 'user', text: 'أ', ts: 7 }, { role: 'bot', text: 'ب', ts: 8 }],
  }) };
  const out = await globalThis.nvRestoreData();
  eq(world.cleared, 1, 'the restore clears the old memory once');
  eq(world.added.length, 2, 'both messages came back');
  eq(world.added[0].text, 'أ', 'in the order they were written');
  eq(globalThis.CUR, 'c9', 'the chat list came back and the last chat is current');
  eq(world.saved.summary, 'ملخص قديم', 'the summary came back with it');
  eq(world.loadRecent, 1, 'the screen is reloaded from the restored memory');
  eq(out.indexOf('اترجعت 2 رسالة') === 0, true, 'the reply states what actually happened: ' + out);
  eq(out.indexOf('نسخة الأمان') > 0 || out.indexOf('نسخة اللي كان موجود') > 0, true, 'and says a safety copy was kept');
}

/* ---------- 6) a bad file changes nothing ---------- */
{
  reset();
  world.picked = { ok: true, name: 'x.json', text: 'not json at all' };
  const out = await globalThis.nvRestoreData();
  eq(world.cleared, 0, 'an unreadable file clears nothing');
  eq(out.indexOf('مفيش استرجاع: ') === 0, true, 'and fails loudly: ' + out);
}
{
  reset();
  world.picked = { ok: true, name: 'x.json', text: JSON.stringify({ hello: 1 }) };
  const out = await globalThis.nvRestoreData();
  eq(world.cleared, 0, 'a JSON file that is not a backup clears nothing');
  eq(out.indexOf('مفيش استرجاع: ') === 0, true, 'and says why: ' + out);
}
{
  reset();
  world.picked = { ok: false, why: 'محدش اختار ملف خلال دقيقتين' };
  const out = await globalThis.nvRestoreData();
  eq(world.cleared, 0, 'no file picked clears nothing');
  eq(out.indexOf('مفيش استرجاع: ') === 0, true, 'and fails loudly: ' + out);
}

/* ---------- 7) a restore that breaks in the middle puts the old chats back ---------- */
{
  reset();
  world.picked = { ok: true, name: 'x.json', text: JSON.stringify({ messages: [{ role: 'user', text: 'أ' }] }) };
  const realTx = globalThis.DB.tx;
  let calls = 0;
  /* the first write of the new messages fails; the rollback's writes go through */
  globalThis.DB.tx = async (t, m, fn) => { calls++; if (calls === 1) { throw new Error('quota'); } return realTx(t, m, fn); };
  const out = await globalThis.nvRestoreData();
  globalThis.DB.tx = realTx;
  eq(out.indexOf('مفيش استرجاع: ') === 0, true, 'a half-done restore is reported as a failure, not a success');
  eq(out.indexOf('رجّعت المحادثات') > 0, true, 'and it says the old chats were put back: ' + out);
  eq(world.msgs.some(x => x.text === 'قديم'), true, 'the message that was there is really back in the store');
  eq(world.loadRecent, 0, 'and it does not claim to have reloaded anything');
}

/* ---------- 7b) a restore whose writes do not land is a failure, and rolls back ---------- */
{
  reset();
  world.picked = { ok: true, name: 'x.json', text: JSON.stringify({ messages: [{ role: 'user', text: 'أ' }, { role: 'bot', text: 'ب' }] }) };
  const realTx = globalThis.DB.tx;
  /* the store accepts the call and keeps nothing: exactly the case the count check exists for */
  globalThis.DB.tx = async () => {};
  const out = await globalThis.nvRestoreData();
  globalThis.DB.tx = realTx;
  eq(out.indexOf('مفيش استرجاع: ') === 0, true, 'a restore that wrote nothing is not called done');
  eq(out.indexOf('الرجوع التلقائي فشل') > 0, true, 'and it says the rollback failed instead of pretending: ' + out);
  eq(out.indexOf('اترجعت') < 0, true, 'it never claims the restore happened');
}

/* ---------- 7c) a restore carries the small stores too ---------- */
{
  reset();
  world.picked = { ok: true, name: 'x.json', text: JSON.stringify({
    messages: [{ role: 'user', text: 'أ' }],
    notes: [{ ts: 1, text: 'ملاحظة' }], tasks: [{ title: 'مهمة', p: 2 }], routines: [{ time: '07:00', prompt: 'ص' }],
    skills: [{ id: 'c1', name: 'م', text: 'خ' }], packs: { c1: true }, prefs: { aiProvider: 'groq', geminiKey: 'X' },
  }) };
  const out = await globalThis.nvRestoreData();
  eq(out.indexOf('اترجعت') === 0, true, 'the restore is reported: ' + out);
  eq(JSON.parse(globalThis.localStorage.getItem('aiNotes')).length, 1, 'notes came back');
  eq(JSON.parse(globalThis.localStorage.getItem('aiTasks')).length, 1, 'tasks came back');
  eq(JSON.parse(globalThis.localStorage.getItem('aiRoutines')).length, 1, 'routines came back');
  eq(JSON.parse(globalThis.localStorage.getItem('aiCustomSkills')).length, 1, 'skills came back');
  eq(globalThis.localStorage.getItem('aiProvider'), 'groq', 'a preference came back');
  eq(globalThis.localStorage.getItem('geminiKey'), null, 'a key in the file is ignored, never written');
}

/* ---------- 8) the native half is there, and gated ---------- */
{
  const sb = JAVA.indexOf('public String saveBackup');
  eq(sb > 0, true, 'the bridge has saveBackup');
  eq(JAVA.slice(sb, sb + 900).indexOf('NovaGate.invoke("save_file"') > 0, true, 'writing a backup passes the save_file gate');
  eq(JAVA.indexOf('private String writeBackup') > 0, true, 'the write is one place, not copied around');
  const rf = JAVA.indexOf('public String restoreFile');
  eq(rf > 0, true, 'the bridge has a picker for backup files');
  eq(JAVA.indexOf('RESTORE_FILE_REQUEST') > 0, true, 'and its own request code');
  eq(JAVA.indexOf('private String readRestoreNow') > 0, true, 'and a reader that does not cut the file');
  eq(JAVA.indexOf('capBytes = 8000000') > 0, true, 'the reader keeps up to 8 MB');
  eq(JAVA.indexOf('الملف أكبر من 8 ميجا') > 0, true, 'a file over the cap is refused, not half-read');
  eq(JAVA.indexOf('window.__onPickedFile') > 0, true, 'the answer comes back on the same page callback');
}

/* ---------- 9) wiring: declared, dispatched, gated, mapped ---------- */
{
  const decl = PAGE.slice(PAGE.indexOf('var TOOLS=[{function_declarations:['));
  eq(decl.indexOf("{name:'backup_data'") > 0, true, 'backup_data is declared to the model');
  eq(decl.indexOf("{name:'restore_data'") > 0, true, 'restore_data is declared to the model');
  eq(PAGE.indexOf("if(name==='backup_data'){return nvToolOk(await nvBackupData());}") > 0, true, 'backup_data is dispatched');
  eq(PAGE.indexOf("if(name==='restore_data'){return nvToolOk(await nvRestoreData());}") > 0, true, 'restore_data is dispatched');
  eq(PAGE.indexOf("backup_data:'compensatable',restore_data:'irreversible'") > 0, true, 'restore is gated as irreversible, backup is not');
  eq(PAGE.indexOf("backup_data:function()") > 0, true, 'the step line exists for backup');
  eq(PAGE.indexOf("restore_data:function()") > 0, true, 'the step line exists for restore');
  eq(PAGE.indexOf("tools:['backup_data','restore_data']") > 0, true, 'both sit in the capability map');
  eq(PAGE.indexOf("{t:'النسخ الاحتياطي والاسترجاع'") < 0, true, 'backup is no longer listed as something the app cannot do');
}

/* ---------- 10) the restore cannot wipe chats under a live reply ---------- */
{
  eq(PAGE.indexOf('function nvBusyGuardRestore(') > 0, true, 'there is a busy guard for restore');
  const fn = PAGE.slice(PAGE.indexOf('function nvBusyGuardRestore('));
  const fnBody = fn.slice(0, fn.indexOf('\n}\n'));
  eq(fnBody.indexOf("typeof busy==='undefined'") > 0, true, 'the guard fails closed when the reply state is unreadable');
  eq(fnBody.indexOf("if(!busy){return nvToolOk('');}") > 0, true, 'an idle page passes the guard');
  eq(fnBody.indexOf("confirm(") > 0, true, 'a live reply asks before wiping');
  const restore = PAGE.slice(PAGE.indexOf('async function nvRestoreData(){'));
  const body = restore.slice(0, restore.indexOf('\n}\n'));
  const iGuard = body.indexOf('nvBusyGuardRestore()');
  const iClear = body.indexOf('await DB.clearAll()');
  eq(iGuard > 0, true, 'restore calls the guard');
  eq(iClear > 0, true, 'restore clears the chats');
  eq(iGuard < iClear, true, 'the guard runs before the clear, not after');
  eq(body.indexOf('nvBusyGuardRestore()', iGuard + 1) > 0, true, 'the guard is asked again right before the clear');
}

console.log(failed ? ('\n' + failed + ' FAILED') : '\nALL PASS');
process.exit(failed ? 1 : 0);
