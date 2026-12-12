/* تستات ربط «الخطة المحلية» بالصفحة: الملخص الصباحي والروتين والاستكمال بيشتغلوا من غير موديل،
 * وأي خطوة برّه الموبايل بتستنى فتحي.
 * اللي بيتأكد منه: القرار في الصفحة نفسها اللي بتتبني، بمحاكاة كاملة للروتين وللاستكمال.
 * اللي مابيتأكدش منه: الإشعار والمنبه على تليفون فتحي — ده محتاج جهاز.
 * التشغيل: node ai-agent/local-wiring.test.mjs */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');
const mod = readFileSync(join(here, 'local-planner.js'), 'utf8');

let bad = 0;
const ok = (m) => console.log('PASS: ' + m);
const no = (m) => { bad++; console.log('FAIL: ' + m); };

function block(startMarker) {
  const i = page.indexOf(startMarker);
  if (i < 0) { throw new Error('block not found: ' + startMarker); }
  const open = page.indexOf('{', i);
  let depth = 0;
  for (let k = open; k < page.length; k++) {
    if (page[k] === '{') { depth++; }
    else if (page[k] === '}') { depth--; if (depth === 0) { return page.slice(i, k + 1); } }
  }
  throw new Error('unbalanced block: ' + startMarker);
}

/* 1) الملف محمّل في الصفحة قبل استخدامه */
{
  if (page.indexOf('<script src="local-planner.js"></script>') < 0) no('local-planner.js is not loaded by the page');
  else if (page.indexOf('local-planner.js') > page.indexOf('async function autoMorning(){')) no('the script tag is after its first use');
  else ok('الصفحة بتحمّل local-planner.js');
}

/* 2) الملخص الصباحي محلي: مفيش send() ومفيش مزود */
{
  const auto = block('async function autoMorning(){');
  const info = block('async function morningInfo(){');
  if (auto.indexOf('NovaLocal.brief(') < 0) no('autoMorning does not build the local brief');
  else if (auto.indexOf('send(') >= 0) no('autoMorning still goes through the model path');
  else if (auto.indexOf('NovaLocal.shouldMorning(') < 0) no('autoMorning has no once-a-day gate');
  else if (info.indexOf('NovaLocal.brief(') < 0) no('morningInfo does not use the local brief');
  else ok('الملخص الصباحي بيتبني محلي، مرة واحدة بعد الميعاد');
}

/* 3) الروتين محلي، وأي خطوة مش محلية بتوقف */
{
  const chk = block('async function checkRoutines(){');
  if (chk.indexOf('NovaLocal.dueRoutines(') < 0) no('checkRoutines does not use dueRoutines');
  else if (chk.indexOf('NovaLocal.routinePlan(') < 0) no('checkRoutines does not use routinePlan');
  else if (chk.indexOf('send(') >= 0) no('checkRoutines still pushes the routine into the model');
  else if (chk.indexOf('if(!plan.auto)') < 0) no('a non-local routine is not held');
  else ok('الروتين بيشتغل محلي، وغير المحلي بيتعرض على فتحي');
}

/* 4) كل خطوة اتنفذت بتتسجل، والمهمة الجديدة بتبدأ من الأول */
{
  const run = block('async function runTool(name,args){', 'async function runToolInner(name,args){');
  if (run.indexOf('cpSave({name:name,kind:kind,ok:true})') < 0) no('runTool does not record an executed step');
  else if (run.indexOf('cpSave({name:name,kind:kind,ok:false})') < 0) no('runTool does not record a failed step');
  else if (page.indexOf("function taskReset(){TASKLEDGER={};try{localStorage.removeItem('aiTaskCp')") < 0) no('a new task does not clear the old checkpoint');
  else if (page.indexOf("setTimeout(function(){try{resumeOffer();}catch(e){}},3500);") < 0) no('the resume offer never runs after boot');
  else if (page.indexOf("/* المهمة خلصت في الشات، فمفيش حاجة نكملها في الفتحة الجاية. */") < 0) no('a finished turn leaves its checkpoint behind');
  else ok('الخطوات بتتسجل، والمهمة الجديدة بتمسح اللي قبلها، والاستكمال بيشتغل بعد الفتح');
}

/* 5) الاستكمال: قراءة محلية بس */
{
  const res = block('async function resumeOffer(){');
  if (res.indexOf('NovaLocal.resumePlan(') < 0) no('resumeOffer does not use resumePlan');
  else if (res.indexOf('p.safe') < 0) no('resumeOffer does not limit itself to the safe steps');
  else if (res.indexOf('send(') >= 0) no('resumeOffer can reach the model');
  else if (res.indexOf('runTool(p.safe[i]') < 0) no('resumeOffer does not re-read the safe steps');
  else if ((res.match(/removeItem\('aiTaskCp'\)/g) || []).length < 2) no('resumeOffer leaves the checkpoint behind after replaying it');
  else ok('الاستكمال بيعيد قراءة الخطوات المحلية الآمنة بس');
}

/* 6) محاكاة روتين محلي كامل، وروتين فيه إرسال */
async function simRoutines() {
  const env = `(function(){
    globalThis.window = globalThis;
    ${mod}
    const store = new Map();
    globalThis.localStorage = {
      getItem: k => (store.has(k) ? store.get(k) : null),
      setItem: (k, v) => { store.set(k, String(v)); },
      removeItem: k => { store.delete(k); }
    };
    globalThis.busy = false; globalThis.ready = true;
    const msgs = [], calls = [], steps = [];
    globalThis.addMsg = (cls, t) => { msgs.push(String(t)); return {}; };
    globalThis.addStep = t => { steps.push(String(t)); return {}; };
    globalThis.runTool = async (n, a) => { calls.push(n); return 'نتيجة ' + n; };
    globalThis.openTasks = () => [];
    globalThis.rmUpcoming = () => [];
    globalThis.lsGet = k => { try { return JSON.parse(store.get(k) || '[]'); } catch (e) { return []; } };
    globalThis.lsSet = (k, v) => { store.set(k, JSON.stringify(v)); };
    ${block('async function checkRoutines(){')}
    globalThis.__out = { msgs, calls, steps, store, checkRoutines };
  })();`;
  (0, eval)(env);
  const o = globalThis.__out;
  const run = async (routines) => {
    o.msgs.length = 0; o.calls.length = 0;
    o.store.set('aiRoutines', JSON.stringify(routines));
    await o.checkRoutines();
    return { msgs: o.msgs.slice(), calls: o.calls.slice(), saved: JSON.parse(o.store.get('aiRoutines') || '[]') };
  };
  const now = new Date();
  const t = String(now.getHours()).padStart(2, '0') + ':' + String(now.getMinutes()).padStart(2, '0');
  const today = now.getFullYear() + '-' + String(now.getMonth() + 1).padStart(2, '0') + '-' + String(now.getDate()).padStart(2, '0');

  const local = await run([{ time: t, prompt: 'المهام والتذكيرات', done: '' }]);
  if (!local.calls.includes('list_tasks') || !local.calls.includes('list_reminders')) no('the local routine did not read tasks and reminders: ' + JSON.stringify(local.calls));
  else if (!local.msgs.some((m) => m.indexOf('روتين ' + t) === 0)) no('no routine message was posted');
  else if (local.saved[0].done !== today) no('the routine was not marked done for today');

  const again = await run([{ time: t, prompt: 'المهام', done: today }]);
  if (again.calls.length) no('the routine ran twice in one day: ' + JSON.stringify(again.calls));

  const send = await run([{ time: t, prompt: 'ابعت رسالة لأحمد', done: '' }]);
  if (send.calls.length) no('a send routine reached a tool: ' + JSON.stringify(send.calls));
  else if (!send.msgs.some((m) => m.indexOf('مش هشغله لوحده') >= 0)) no('the send routine was not held with a reason: ' + JSON.stringify(send.msgs));

  if (!bad) ok('الروتين المحلي بيتنفذ مرة واحدة، وروتين الإرسال بيتوقف عند فتحي');
}

/* 7) محاكاة الاستكمال: قراءة محلية بتتعاد، والإرسال بيتقال ومش بيتنفذ */
async function simResume() {
  const env = `(function(){
    globalThis.window = globalThis;
    ${mod}
    const store = new Map();
    globalThis.localStorage = {
      getItem: k => (store.has(k) ? store.get(k) : null),
      setItem: (k, v) => { store.set(k, String(v)); },
      removeItem: k => { store.delete(k); }
    };
    const msgs = [], calls = [];
    globalThis.addMsg = (cls, t) => { msgs.push(String(t)); return {}; };
    globalThis.addStep = () => ({});
    globalThis.runTool = async (n) => { calls.push(n); return 'نتيجة ' + n; };
    ${block('function cpSave(ev){')}
    ${block('async function resumeOffer(){')}
    globalThis.__out2 = { msgs, calls, store, cpSave, resumeOffer };
  })();`;
  (0, eval)(env);
  const o = globalThis.__out2;
  o.store.set('aiTaskReq', 'رتب يومي');
  o.cpSave({ name: 'list_tasks', kind: 'read', ok: true });
  o.cpSave({ name: 'send_whatsapp', kind: 'irreversible', ok: true });
  await o.resumeOffer();
  if (!o.calls.includes('list_tasks')) no('the safe local read was not replayed');
  else if (o.calls.includes('send_whatsapp')) no('a send was replayed on resume');
  else if (!o.msgs.some((m) => m.indexOf('مش هعملها لوحدي') >= 0)) no('the blocked step was not stated: ' + JSON.stringify(o.msgs));
  else if (o.store.get('aiTaskCp')) no('the checkpoint was left behind and would be offered again');
  else ok('الاستكمال بيعيد القراءة المحلية وبيسيب الإرسال لفتحي');
}

/* 8) محاكاة ملخص الصبح: بيطلع مرة واحدة، من غير نت، وبإشعار قصير */
async function simMorning() {
  const env = `(function(){
    globalThis.window = globalThis;
    ${mod}
    const store = new Map();
    globalThis.localStorage = {
      getItem: k => (store.has(k) ? store.get(k) : null),
      setItem: (k, v) => { store.set(k, String(v)); },
      removeItem: k => { store.delete(k); }
    };
    globalThis.busy = false; globalThis.ready = true; globalThis.morningOn = true;
    globalThis.mins = () => 450;
    const msgs = [], notes = [], spoken = [];
    globalThis.addMsg = (cls, t) => { msgs.push(String(t)); return {}; };
    globalThis.addStep = () => ({});
    globalThis.speakReply = (t) => { spoken.push(String(t)); };
    globalThis.openTasks = () => [{ title: 'مراجعة العقد', p: 1 }];
    globalThis.rmUpcoming = () => [];
    globalThis.lsGet = k => { try { return JSON.parse(store.get(k) || '[]'); } catch (e) { return []; } };
    globalThis.lsSet = (k, v) => { store.set(k, JSON.stringify(v)); };
    globalThis.Android = { notify: (t, b) => { notes.push([String(t), String(b)]); } };
    globalThis.fetch = () => { throw new Error('no network in this test'); };
    ${block('async function autoMorning(){')}
    globalThis.__out3 = { msgs, notes, spoken, store, autoMorning, NovaLocal };
  })();`;
  (0, eval)(env);
  const o = globalThis.__out3;
  await o.autoMorning();
  const before = o.msgs.length;
  o.store.set('aiMorningDone', o.NovaLocal.dateKey(new Date()));
  await o.autoMorning();
  const after = o.msgs.length;
  if (before !== 1) no('the morning summary did not post exactly once: ' + before);
  else if (after !== before) no('the morning summary posted twice in one day');
  else if (!o.msgs[0].includes('مراجعة العقد')) no('the summary lost the task: ' + o.msgs[0]);
  else if (!o.notes.length || o.notes[0][1].length > 160) no('no short notification was sent');
  else if (!o.spoken.length) no('the summary was not spoken');
  else ok('ملخص الصبح بيطلع مرة واحدة، بيتكلم، وبيروح للإشعار من غير نت');
}

(async () => {
  await simRoutines();
  await simResume();
  await simMorning();
  if (bad) { console.log('---'); console.log(bad + ' فشل'); process.exit(1); }
  console.log('---');
  console.log('كل تستات ربط الخطة المحلية نجحت');
})();
