/* ترتيب الذاكرة بيحسب الأيام مش المرات (بدون embeddings).
 * العيب اللي اتقاس في التصميم: حقيقة اتقالت ٤ مرات في يوم واحد طلعت فوق حقيقة اتقالت مرة واحدة
 * وهي الأهم. التكرار في يوم مش متانة، فالسطر الأول من كل يوم بياخد مكانه والتكرار بيرجع لآخر الطابور.
 * اللي مابيتأكدش منه هنا: الترتيب الحقيقي جوه FTS5 على الموبايل (bm25) — ده بيتأكد من
 * SqliteMemoryStoreTest؛ اللي بيتأكد هنا هو ترتيب النتايج اللي بتوصل للمستخدم.
 * التشغيل: node ai-agent/nova-mem-ranking.test.mjs */
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import { readFileSync } from 'node:fs';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');

let failures = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failures++; console.log('FAIL: ' + m); };
const check = (cond, m) => (cond ? ok(m) : bad(m));

function fn(src, name) {
  const start = src.indexOf('function ' + name + '(');
  if (start < 0) { return null; }
  const end = src.indexOf('\n}', start);
  return end < 0 ? null : src.slice(start, end + 2);
}

const names = ['nvDayOf', 'nvDayCap', 'nvMemNorm', 'nvMemTerms', 'nvMemWordHit', 'nvMemIntent', 'nvMemPick', 'nvMemWhen', 'nvMemCompose', 'nvMemMiss', 'nvMemAnswer'];
const parts = names.map((n) => fn(page, n));
if (parts.some((p) => !p)) {
  bad('دوال الترتيب مش موجودة: ' + names.filter((n, i) => !parts[i]).join(', '));
  process.exit(1);
}
const stop = /var NV_MEM_STOP=\{[^}]*\};/.exec(page);
const api = new Function(stop[0] + '\n' + parts.join('\n') + '\nreturn {answer:nvMemAnswer,pick:nvMemPick,terms:nvMemTerms,dayOf:nvDayOf,dayCap:nvDayCap};')();

const day = (d, h) => Date.parse(d + 'T' + (h || '12:00') + ':00+02:00');
const q = 'فاكر العربية اللي قلتلك عليها؟';

/* ---- الحالة اللي اتقاست في التصميم: ٤ مرات في يوم واحد ضد مرة واحدة في يوم تاني ---- */
const crowded = [];
for (let i = 0; i < 4; i++) {
  crowded.push({ r: 'user', t: 'أنا قلقان على العربية الزرقا وعايز أصلحها', ts: day('2026-12-18', '0' + (9 + i) + ':10') });
}
const onceOtherDay = { r: 'user', t: 'العربية أهم حاجة عندي دلوقتي، كل حاجة تانية تستنى', ts: day('2026-12-10') };
const picked = api.pick([...crowded, onceOtherDay], api.terms(q));
check(picked.length >= 1, 'فيه نتايج اترشحت');
const days = picked.map((x) => api.dayOf(x.ts));
check(new Set(days).size === days.length, 'مفيش يوم مكرر في النتايج: ' + days.join(', '));
check(days.includes('2026-12-10'), 'اليوم التاني ظهر رغم إن اليوم التاني فيه ٤ تكرارات');
check(picked.filter((x) => api.dayOf(x.ts) === '2026-12-18').length === 1,
  'التكرار في يوم واحد اتلم في سطر واحد (' + picked.filter((x) => api.dayOf(x.ts) === '2026-12-18').length + ')');

/* ---- لما مفيش يوم تاني كفاية: أول سطر من كل يوم قبل أي تكرار ---- */
const distinctSameDay = [
  { r: 'user', t: 'العربية الزرقا في الورشة', ts: day('2026-12-18', '09:00') },
  { r: 'user', t: 'العربية محتاجة كاوتش جديد', ts: day('2026-12-18', '10:00') },
  { r: 'user', t: 'العربية فيها خبطة في الباب', ts: day('2026-12-18', '11:00') },
  { r: 'user', t: 'العربية أهم حاجة الشهر ده', ts: day('2026-12-11') }
];
const p4 = api.pick(distinctSameDay, ['العربية']);
const firstDays = p4.slice(0, 2).map((x) => api.dayOf(x.ts));
check(new Set(firstDays).size === 2, 'أول سطرين من يومين مختلفين: ' + firstDays.join(', '));

/* ---- نفس النص مكرر في أيام مختلفة: النص المكرر ميزاحمش ---- */
const dup = [
  { r: 'user', t: 'بحب القهوة السادة', ts: day('2026-12-18') },
  { r: 'user', t: 'بحب القهوة السادة', ts: day('2026-12-17') },
  { r: 'user', t: 'بحب القهوة السادة', ts: day('2026-12-16') }
];
const p2 = api.pick(dup, ['القهوة', 'السادة']);
check(p2.length === 1, 'نفس الجملة بتتحسب مرة واحدة: ' + p2.length);

/* ---- الترتيب لسه بيحترم قوة المطابقة الأول ---- */
const strong = { r: 'user', t: 'العربية الزرقا في الورشة', ts: day('2026-12-01') };
const weak = { r: 'user', t: 'العربية', ts: day('2026-12-19') };
const p3 = api.pick([weak, strong], ['العربية', 'الزرقا']);
check(p3.length >= 1 && p3[0].h === strong, 'الأقوى مطابقة بيجي الأول حتى لو أقدم');

/* ---- الإجابة نفسها بتستفيد: سطر من كل يوم، والنص الأصلي زي ما هو ---- */
const r = api.answer(q, () => [...crowded, onceOtherDay]);
check(r && r.miss === false, 'الإجابة اتكوّنت');
check(r && r.text.includes('العربية أهم حاجة عندي'), 'السطر اللي اتقال مرة واحدة ظهر في الإجابة');
check(r && !/قلقان على العربية الزرقا[\s\S]*قلقان على العربية الزرقا/.test(r.text),
  'السطر المتكرر مش متكرر في الإجابة');

/* ---- مفيش embeddings ولا أي موديل في المسار ده ---- */
const memBlock = page.slice(page.indexOf('function nvDayOf('), page.indexOf('function nvMemSearch('));
check(!/embedding|vector|cosine|dot\(/i.test(memBlock), 'مفيش embeddings في مسار الترتيب');
check(!/Android\.|NovaBrain|fetch\(/.test(memBlock), 'مفيش نداء موديل أو شبكة في مسار الترتيب');
check(/nvDayCap\(hits/.test(page), 'بلوك السياق كمان بيترتب بالأيام');

console.log(failures ? `FAILURES: ${failures}` : 'ALL OK');
process.exit(failures ? 1 : 0);
