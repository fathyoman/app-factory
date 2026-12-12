/* تستات «الخطة المحلية»: نص ملخص الصبح، وروتين اليوم، وخطة الاستكمال بعد ما التطبيق يتقفل.
 * اللي بيتأكد منه: القرار نفسه من بيانات محلية بس، من غير نت ومن غير موديل.
 * اللي مابيتأكدش منه: شكل الشاشة أو الإشعار على تليفون فتحي — ده محتاج جهاز.
 * التشغيل: node ai-agent/local-planner.test.mjs */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const src = readFileSync(join(here, 'local-planner.js'), 'utf8');
(0, eval)(src);
const L = globalThis.NovaLocal;

let bad = 0;
const ok = (m) => console.log('PASS: ' + m);
const no = (m) => { bad++; console.log('FAIL: ' + m); };

const at = (h, m, day = 12) => new Date(2026, 11, day, h, m, 0, 0);

/* 1) التاريخ والتحية */
{
  if (L.dateLine(at(7, 30)) !== 'السبت 12 ديسمبر 2026') no('date line: ' + L.dateLine(at(7, 30)));
  else if (L.dateKey(at(23, 59)) !== '2026-12-12') no('date key: ' + L.dateKey(at(23, 59)));
  else if (L.greeting(at(7, 30)) !== 'صباح الخير') no('morning greeting');
  else if (L.greeting(at(20, 0)) !== 'مساء الخير') no('evening greeting');
  else if (L.clock(L.parseHM('7:05')) !== '07:05') no('clock/parseHM');
  else ok('التاريخ والتحية والوقت ثابتين');
}

/* 2) الملخص بيقرا المهام والتذكيرات والروتين المحلي */
{
  const b = L.brief({
    now: at(7, 30),
    tasks: [{ title: 'مراجعة العقد', p: 1 }, { title: 'مكالمة سلمى', p: 2, due: '2026-12-11' }, { title: 'مقفولة', done: true }],
    reminders: [{ title: 'الدوا', at: at(9, 0).getTime() }, { title: 'بكرة', at: at(9, 0, 13).getTime() }],
    routines: [{ time: '07:00', prompt: 'ملخص الصبح والمهام', done: '' }],
    notes: [{ text: 'ملاحظة قديمة' }]
  });
  if (!b.speech.includes('السبت 12 ديسمبر 2026')) no('no date in the brief');
  else if (!b.speech.includes('عندك مهمتين مفتوحتين')) no('task count: ' + b.speech);
  else if (!b.speech.includes('مراجعة العقد')) no('first task missing');
  else if (!b.speech.includes('منهم واحدة متأخرة')) no('overdue not counted: ' + b.speech);
  else if (!b.speech.includes('09:00 الدوا')) no('today reminder missing: ' + b.speech);
  else if (b.speech.includes('بكرة')) no('a tomorrow reminder leaked into today');
  else if (!b.speech.includes('روتين مستني النهارده: 07:00')) no('due routine missing');
  else if (b.counts.tasks !== 2 || b.counts.reminders !== 1 || b.counts.routines !== 1) no('counts wrong: ' + JSON.stringify(b.counts));
  else ok('الملخص بيجمع المهام والتذكيرات والروتين من غير نت');
}

/* 3) يوم فاضي: بيقول فاضي، ومابيخترعش طقس */
{
  const b = L.brief({ now: at(8, 0), tasks: [], reminders: [], routines: [] });
  if (!b.speech.includes('مفيش مهام مفتوحة')) no('empty tasks line: ' + b.speech);
  else if (!b.speech.includes('مفيش تذكيرات النهارده')) no('empty reminders line');
  else if (b.speech.includes('الطقس')) no('invented weather: ' + b.speech);
  else if (b.notify.length > 160) no('notification too long: ' + b.notify.length);
  else ok('يوم فاضي بيتقال صريح من غير اختراع');
}

/* 4) الطقس بس لما يكون معانا فعلًا */
{
  const w = L.brief({ now: at(8, 0), weather: 'دلوقتي 18 درجة' });
  const off = L.brief({ now: at(8, 0), includeWeather: true });
  if (!w.speech.includes('الطقس: دلوقتي 18 درجة')) no('given weather not used');
  else if (!off.speech.includes('الطقس مش متاح من غير نت')) no('offline weather line missing');
  else ok('الطقس بيتقال لو موجود، وبيقول مش متاح لو مش موجود');
}

/* 5) سقف طول الكلام */
{
  const many = [];
  for (let i = 0; i < 40; i++) many.push({ title: 'مهمة رقم ' + i + ' بوصف طويل شوية عشان نختبر الطول' });
  const b = L.brief({ now: at(8, 0), tasks: many, reminders: many.map((_, i) => ({ title: 'تذكير ' + i, at: at(9, 0).getTime() + i })) });
  if (b.speech.length > 600) no('speech over the cap: ' + b.speech.length);
  else ok('الكلام متقفل عند 600 حرف');
}

/* 6) الروتين: ميعاده جه ولا لسه، واتنفذ النهارده ولا لأ */
{
  const r = [{ time: '07:00', prompt: 'ملخص الصبح' }, { time: '21:00', prompt: 'المهام' }, { time: 'xx', prompt: 'وقت غلط' }];
  const before = L.dueRoutines(r, at(6, 59));
  const after = L.dueRoutines(r, at(7, 5));
  const doneToday = L.dueRoutines([{ time: '07:00', prompt: 'x', done: '2026-12-12' }], at(8, 0));
  const lateNight = L.dueRoutines([{ time: '07:00', prompt: 'x' }], at(23, 0));
  const tomorrow = L.dueRoutines([{ time: '07:00', prompt: 'x', done: '2026-12-11' }], at(7, 5));
  if (before.length !== 0) no('ran a routine before its time');
  else if (after.length !== 1 || after[0].index !== 0 || after[0].late) no('due routine wrong: ' + JSON.stringify(after));
  else if (doneToday.length !== 0) no('ran a routine twice in one day');
  else if (lateNight.length !== 1 || !lateNight[0].stale) no('a 16h-late routine was not marked stale');
  else if (tomorrow.length !== 1) no('a routine done yesterday is not due today');
  else if (L.dueRoutines(r, at(23, 0)).length !== 2) no('invalid time was not ignored');
  else ok('الروتين بيتنفذ مرة واحدة في اليوم، ومابيتنفذش قبل ميعاده');
}

/* 7) الروتين اللي بيخرج من الموبايل ما بيتنفذش لوحده */
{
  const local = L.routinePlan('ملخص الصبح وبعدها المهام والتذكيرات');
  const send = L.routinePlan('ابعت رسالة لأحمد');
  const unknown = L.routinePlan('راجع ملفات المشروع');
  if (!local.auto) no('a local routine was not auto: ' + JSON.stringify(local));
  else if (local.steps.length !== 3) no('local steps: ' + JSON.stringify(local.steps));
  else if (send.auto) no('a send routine would run on its own');
  else if (!send.why.includes('إذنك')) no('no reason for the send refusal');
  else if (unknown.auto) no('an unknown routine would run on its own');
  else ok('الروتين المحلي بس هو اللي بيشتغل لوحده');
}

/* 8) الاستكمال: قراءة محلية بس، والكتابة بتستنى إذن */
{
  let cp = L.checkpoint(null, { name: 'list_tasks', kind: 'read', ok: true }, at(8, 0).getTime(), 'رتب يومي');
  cp = L.checkpoint(cp, { name: 'search_web', kind: 'read', ok: true }, at(8, 1).getTime(), 'رتب يومي');
  cp = L.checkpoint(cp, { name: 'send_whatsapp', kind: 'irreversible', ok: true }, at(8, 2).getTime(), 'رتب يومي');
  const p = L.resumePlan(cp, at(8, 30).getTime());
  if (!p) no('no plan for a fresh checkpoint');
  else if (p.safe.join(',') !== 'list_tasks') no('safe steps: ' + p.safe.join(','));
  else if (!p.blocked.includes('send_whatsapp')) no('the send was not held back');
  else if (!p.text.includes('مش هعملها لوحدي')) no('plan text does not say the blocked steps are held: ' + p.text);
  else if (L.resumePlan(cp, at(8, 0).getTime() + 25 * 3600 * 1000)) no('an old checkpoint was offered');
  else ok('الاستكمال بيعيد القراءة المحلية بس، والإرسال بيستنى فتحي');
}

/* 9) الخطوات الفاشلة بتتقال */
{
  let cp = L.checkpoint(null, { name: 'list_notes', kind: 'read', ok: false }, at(8, 0).getTime(), 'شوف ملاحظاتي');
  const p = L.resumePlan(cp, at(8, 5).getTime());
  if (!p || p.failed.join(',') !== 'list_notes') no('a failed step was not reported');
  else if (p.safe.length) no('a failed step was offered as safe');
  else ok('الخطوة اللي فشلت بتتقال ومش بتتعرض كإنها آمنة');
}

/* 10) نقطة الحفظ: سقف، ومهمة جديدة تبدأ من الأول */
{
  let cp = null;
  for (let i = 0; i < 30; i++) cp = L.checkpoint(cp, { name: 'list_tasks', kind: 'read', ok: true }, at(8, 0).getTime() + i * 1000, 'مهمة طويلة');
  if (cp.steps.length !== 20) no('cap not applied: ' + cp.steps.length);
  const other = L.checkpoint(cp, { name: 'list_notes', kind: 'read', ok: true }, at(8, 10).getTime(), 'مهمة تانية');
  if (other.steps.length !== 1 || other.request !== 'مهمة تانية') no('a new request did not reset the checkpoint');
  else ok('نقطة الحفظ متقفلة عند 20 خطوة، والمهمة الجديدة بتبدأ من الأول');
}

/* 11) ملخص الصبح مرة واحدة في اليوم وبعد الميعاد */
{
  if (L.shouldMorning('', at(7, 0), 450)) no('fired before its time');
  else if (!L.shouldMorning('', at(7, 31), 450)) no('did not fire after its time');
  else if (L.shouldMorning('2026-12-12', at(9, 0), 450)) no('fired twice in one day');
  else if (!L.shouldMorning('2026-12-11', at(9, 0, 13), 450)) no('did not fire the next day');
  else if (L.shouldMorning('', at(9, 0), NaN)) no('fired with no time set');
  else ok('ملخص الصبح بيطلع مرة واحدة بعد الميعاد');
}

if (bad) { console.log('---'); console.log(bad + ' فشل'); process.exit(1); }
console.log('---');
console.log('كل تستات الخطة المحلية نجحت');
