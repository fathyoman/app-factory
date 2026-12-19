/* تستات بوابتين من مراجعة ما قبل البناء:
 *  1) تليجرام مايقومش مع «نوفا حية» لمجرد وجود توكن: لازم اختيار منفصل في الإعدادات، ونوفا شغالة محلي من غيره.
 *  2) إذن المنبه الدقيق: الحالة بتتقال صريحة في الإعدادات، ومفيش وعد بتنبيه مضمون وهو مقفول.
 * اللي مابيتأكدش منه: إن الإشعار بيظهر على تليفون فتحي وإن الإذن بيتفتح من النظام — ده محتاج جهاز.
 * التشغيل: node ai-agent/alarm-gate.test.mjs */
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import { readFileSync } from 'node:fs';

const here = dirname(fileURLToPath(import.meta.url));
const repo = join(here, '..');
const page = readFileSync(join(here, 'index.html'), 'utf8');
const service = readFileSync(join(repo, 'app/src/main/java/com/builder/htmlapp/NovaAliveService.java'), 'utf8');
const main = readFileSync(join(repo, 'app/src/main/java/com/builder/htmlapp/MainActivity.java'), 'utf8');
const tg = readFileSync(join(repo, 'app/src/main/java/com/builder/htmlapp/NovaTelegram.java'), 'utf8');

let failures = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failures++; console.log('FAIL: ' + m); };

/* ---- الصفحة: بنستخرج الدوال اللي بنختبرها من نفس الملف اللي بيتبني ---- */
function fn(src, name) {
  const start = src.indexOf('function ' + name + '(');
  if (start < 0) { return null; }
  const end = src.indexOf('\n}', start);
  return end < 0 ? null : src.slice(start, end + 2);
}

const parts = ['aliveTgOn', 'toggleAliveTg', 'exactState', 'exactPaint', 'exactAsk'].map((n) => fn(page, n));
if (parts.some((p) => !p)) {
  bad('دوال البوابة مش موجودة في الصفحة: ' + parts.map((p, i) => (p ? '' : i)).join(','));
  process.exit(1);
}

const sandbox = { calls: [], said: [], store: {} };
const run = (state, tgOn, docEl) => new Function('calls', 'said', 'docEl', `
  const window = { Android: {
    aliveTgGet: () => (${tgOn} ? 'on' : 'off'),
    aliveTgSet: (v) => calls.push(['aliveTgSet', v]),
    exactAlarmState: () => '${state}',
    exactAlarmAsk: () => calls.push(['exactAlarmAsk']),
  }, NovaTg: { status: () => JSON.stringify({ hasToken: true }) } };
  const Android = window.Android;
  const document = { getElementById: () => docEl };
  const addMsg = (who, text) => said.push(text);
  const nvSay = (text) => said.push(text);
  const setTimeout = () => 0;
  const alivePaint = () => 0;
  let aliveTg = ${tgOn};
  ${parts.join('\n')}
  return { toggleAliveTg, exactPaint, exactAsk, aliveTgOn };
`)(sandbox.calls, sandbox.said, docEl);

/* 1) التفعيل بيعدّي على الاختيار المنفصل، ومابيشغّلش البوت بنفسه */
{
  sandbox.calls.length = 0; sandbox.said.length = 0;
  const p = run('granted', false, { textContent: '', style: {} });
  if (p.aliveTgOn() !== false) { bad('الاختيار ظاهر شغال وهو مقفول'); } else { ok('الاختيار المنفصل بيقرا مقفول افتراضيًا'); }
  p.toggleAliveTg();
  const set = sandbox.calls.filter((c) => c[0] === 'aliveTgSet');
  if (set.length !== 1 || set[0][1] !== true) { bad('الضغط مابعتش اختيار واحد صريح: ' + JSON.stringify(sandbox.calls)); }
  else { ok('الضغط بيبعت اختيار واحد صريح (true)'); }
  if (sandbox.calls.some((c) => c[0] === 'start')) { bad('الصفحة بتشغّل البوت بنفسها'); } else { ok('الصفحة مابتدأش البوت بنفسها'); }
}

/* 2) إذن المنبه الدقيق: الحالة بتتقال، ومفيش وعد لما يكون مقفول */
{
  const sandbox2 = { textContent: '', style: {} };
  const p = run('denied', false, sandbox2);
  p.exactPaint();
  if (!/ممكن تتأخر/.test(sandbox2.textContent)) { bad('حالة الإذن المقفول مش بتقول إن المنبه ممكن يتأخر: ' + sandbox2.textContent); }
  else { ok('الإذن المقفول بيتقال صريح مع التحذير'); }
  if (!/ممكن تتأخر/.test(page.slice(page.indexOf('function exactPaint'), page.indexOf('function exactPaint') + 700))) {
    bad('نص التحذير مش جوه exactPaint');
  }
  sandbox.said.length = 0;
  p.exactAsk();
  if (!sandbox.said.some((t) => /مش هوعدك بميعاد مضمون/.test(t))) { bad('exactAsk مابيوعدش صراحة إنه مش هيضمن الميعاد'); }
  else { ok('الطلب بيقول صريح إن الميعاد مش مضمون'); }
  if (!sandbox.calls.some((c) => c[0] === 'exactAlarmAsk')) { bad('exactAsk مابيفتحش شاشة النظام'); }
  else { ok('exactAsk بيفتح شاشة إذن النظام'); }
}

/* 3) الخدمة: البوت بيقوم بالاختيار بس، مش بالتوكن */
{
  const callLines = service.split('\n').filter((l) => l.includes('startPolling()'));
  const unguarded = callLines.filter((l) => !l.includes('tgWanted(this)'));
  if (!callLines.length) { bad('الخدمة مابتدأش البوت خالص'); }
  else if (unguarded.length) { bad('الخدمة بتشغّل البوت من غير الاختيار: ' + unguarded.join(' | ')); }
  else { ok('الخدمة بتشغّل البوت بالاختيار بس (' + callLines.length + ' موضع)'); }
  if (!/getBoolean\("tg", false\)/.test(service)) { bad('الاختيار مش مقفول افتراضيًا'); } else { ok('الاختيار مقفول افتراضيًا في الطبقة الأصلية'); }
  if (!/stopPolling\(\)/.test(service)) { bad('مفيش وقف للبوت لما الاختيار يتقفل'); } else { ok('قفل الاختيار بيوقف البوت'); }
  if (!/public void stopPolling\(\)/.test(tg)) { bad('NovaTelegram مافيهاش وقف من الطبقة الأصلية'); } else { ok('فيه وقف من الطبقة الأصلية مش محتاج بوابة الصفحة'); }
}

/* 3ب) مصدر واحد للحقيقة: فتح التطبيق والخدمة بيسألوا نفس الاختيار، والتوكن لوحده مش إذن */
{
  if (!/if \(NovaAliveService\.tgWanted\(MainActivity\.this\)\) \{ tg\.startPolling\(\); \}/.test(main)) {
    bad('فتح التطبيق لسه بيقوم البوت من غير الاختيار');
  } else { ok('فتح التطبيق بيسأل نفس الاختيار'); }
  if (/tg_set/.test(service)) { bad('لسه فيه ترقية بتفتح الاختيار من التوكن'); }
  else { ok('مفيش ترقية: الاختيار مقفول افتراضيًا حتى مع توكن محفوظ'); }
  if (/getString\("token"[^)]*\)\.trim\(\)\.length\(\)\s*>\s*0/.test(service)) { bad('التوكن لسه بيفتح الاختيار'); }
  else { ok('التوكن مش بيفتح الاختيار'); }
  if (!/putString\("token"/.test(tg) || /remove\("token"\)/.test(service + tg)) { bad('التوكن بيتشال أو مش محفوظ'); }
  else { ok('التوكن بيفضل محفوظ ومش بيتمسح'); }
  if (!/Android\.aliveTgSet\(true\)/.test(page) || !/Android\.aliveTgSet\(false\)/.test(page)) {
    bad('بدء/وقف البوت من إعداداته مش مسجلين كاختيار');
  } else { ok('بدء/وقف البوت من إعداداته بيسجلوا الاختيار'); }
}

/* 4) الجسر: الحالتين معروضين للصفحة */
{
  const need = ['aliveTgGet', 'aliveTgSet', 'exactAlarmState', 'exactAlarmAsk'];
  const missing = need.filter((n) => !new RegExp('@JavascriptInterface public [\\w\\.\\[\\]<>]+ ' + n + '\\s*\\(').test(main));
  if (missing.length) { bad('جسر ناقص: ' + missing.join(', ')); } else { ok('كل دوال البوابة على الجسر'); }
  if (!/canScheduleExactAlarms\(\)/.test(main)) { bad('الحالة مش بتتقرا من النظام'); } else { ok('الحالة بتتقرا من AlarmManager نفسه'); }
  if (!/SDK_INT < 31[\s\S]{0,120}return "granted"/.test(main)) { bad('الأجهزة القديمة مش متحسبالة'); } else { ok('الأجهزة اللي قبل 31 بتتحسب مسموحة'); }
}

if (failures) { console.log('---'); console.log(failures + ' فشل'); process.exit(1); }
console.log('---');
console.log('كل تستات البوابة نجحت');
