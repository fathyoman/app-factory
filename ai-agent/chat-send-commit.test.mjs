import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const lines = page.split('\n');

/* عيب فتحي (٢٥ ديسمبر ٩:٤٧ص): رسالة كبيرة بتختفي في صمت لما يدوس سهم الإرسال.
   السبب المقاس: مسار الإصلاح الذاتي كان بيفضّي المربع من غير ما يضيف فقاعة الرسالة،
   وحارس التكرار كان بيرمي الفقاعة المكررة في صمت. التست ده بيحرس الأربعة. */

function sendRange() {
  const start = lines.findIndex(l => l.startsWith('async function send(source){'));
  assert.ok(start >= 0, 'send() مش موجودة');
  let depth = 0, inStr = null, esc = false, inComment = null, end = -1;
  for (let i = start; i < lines.length && end < 0; i++) {
    const l = lines[i];
    for (let c = 0; c < l.length; c++) {
      const ch = l[c];
      if (inComment === 'line') break;
      if (inComment === 'block') {
        if (ch === '*' && l[c + 1] === '/') { inComment = null; c++; }
        continue;
      }
      if (inStr) {
        if (esc) esc = false;
        else if (ch === '\\') esc = true;
        else if (ch === inStr) inStr = null;
        continue;
      }
      if (ch === '"' || ch === "'") { inStr = ch; continue; }
      if (ch === '`') { inStr = '`'; continue; }
      if (ch === '/' && l[c + 1] === '/') { inComment = 'line'; break; }
      if (ch === '/' && l[c + 1] === '*') { inComment = 'block'; c++; continue; }
      if (ch === '{') depth++;
      else if (ch === '}') {
        depth--;
        if (depth === 0) { end = i; break; }
      }
    }
    if (inComment === 'line') inComment = null;
  }
  assert.ok(end > start, 'نهاية send() مش متحددة');
  return { start, end };
}

const isNoise = s => !s || s.startsWith('//') || s.startsWith('/*') || s.startsWith('*');

function walk(ln, step, limit, start, end) {
  const out = [];
  for (let j = ln + step; j >= start && j <= end && out.length < limit; j += step) {
    const s = lines[j].trim();
    if (!isNoise(s)) out.push(s);
  }
  return out;
}

test('every box clear inside send() sits next to the user bubble', () => {
  const { start, end } = sendRange();
  const offenders = [];
  let sites = 0;
  for (let ln = start; ln <= end; ln++) {
    /* ٢٦ ديسمبر: التفريغ بقى بنداء nvBoxClear() (شرط المسودة) بدل الكتابة المباشرة. */
    /* سطر تعريف الدالة نفسه مش موضع تفريغ. */
    if (/var\s+nvBoxClear\s*=/.test(lines[ln])) continue;
    if (!/\.value\s*=\s*''/.test(lines[ln]) && !/nvBoxClear\(\)/.test(lines[ln])) continue;
    sites++;
    const here = lines[ln].trim();
    const before = walk(ln, -1, 3, start, end);
    const after = walk(ln, +1, 2, start, end);
    const ok = here.includes("addMsg('me'") ||
      before.some(c => c.includes("addMsg('me'")) ||
      after.some(c => c.includes("addMsg('me'"));
    if (!ok) offenders.push(`${ln + 1}: ${here.slice(0, 90)}`);
  }
  assert.ok(sites >= 15, `عدد مواضع تفريغ المربع قل بشكل غريب: ${sites}`);
  assert.deepEqual(offenders, [], 'المربع بيفضى من غير ما الرسالة تدخل الشات:\n' + offenders.join('\n'));
});

test('the self-repair path shows the message before it clears the box', () => {
  const i = page.indexOf('if(_t&&nvRepairIntent(_t)){');
  assert.ok(i > 0, 'مسار الإصلاح الذاتي مش موجود');
  const branch = page.slice(i, page.indexOf('return;', i));
  const add = branch.indexOf("addMsg('me',_t)");
  const clear = branch.indexOf('nvBoxClear()');
  assert.ok(add >= 0, 'مسار الإصلاح الذاتي مابيضيفش فقاعة الرسالة');
  assert.ok(clear >= 0, 'مسار الإصلاح الذاتي مش بيفضّي المربع (اتغيّر الشكل)');
  assert.ok(add < clear, 'المربع بيفضى قبل ما الرسالة تدخل الشات');
});

function loadRepairIntent() {
  const normStart = page.indexOf('function nvArNorm(t){');
  const normEnd = page.indexOf('\n}', normStart) + 2;
  const constStart = page.indexOf('var NV_REPAIR_MAX_CHARS=');
  assert.ok(constStart > 0, 'سقف طول أمر الإصلاح مش موجود');
  const fnStart = page.indexOf('function nvRepairIntent(txt){', constStart);
  const fnEnd = page.indexOf('\n}', fnStart) + 2;
  assert.ok(normStart > 0 && fnStart > 0, 'دوال الإصلاح مش موجودة');
  const src = page.slice(normStart, normEnd) + '\n' + page.slice(constStart, fnStart) + page.slice(fnStart, fnEnd) + '\nreturn nvRepairIntent;';
  return new Function(src)();
}

test('a normal long message is never taken as a repair command', () => {
  const intent = loadRepairIntent();
  const long = 'ابحث لي عن افضل طريقة لتنظيم وقتي في الشغل والمذاكرة والرياضة. '.repeat(30);
  assert.equal(intent(long + ' المربع مايصلحش كده في نوفا'), false,
    'رسالة طويلة فيها «صلح» و«نوفا» اتمسكت كأمر إصلاح — دي اللي كانت بتختفي');
  assert.equal(intent(long + ' الرسالة بتختفي في نوفا، صلح المشكلة'), false);
  assert.equal(intent('عايزك تصلح الرسايل في التطبيق ده وتبان كاملة'), false);
});

test('a short explicit repair command still works', () => {
  const intent = loadRepairIntent();
  assert.equal(intent('صلح نفسك'), true);
  assert.equal(intent('فيه حاجه باظت'), true);
  assert.equal(intent('فيه عطل'), true);
  assert.equal(intent('صلح التطبيق ده'), true);
});

test('the duplicate guard never hides a bubble and never drops the user message', () => {
  const i = page.indexOf('function addMsg(cls,text,opts){');
  const fn = page.slice(i, page.indexOf('\n}', page.indexOf('return d;', i)) + 2);
  assert.ok(!/return\s+null/.test(fn), 'addMsg لسه بترجّع null وتسكت');
  const guard = fn.slice(fn.indexOf("var _k=cls+"), fn.indexOf('_lastMsg={t:_k,at:_now};'));
  assert.ok(guard.includes("cls!=='me'"), 'حارس التكرار لسه بيطبق على رسالة المستخدم');
  assert.ok(guard.includes('_lastMsg.el.parentNode'), 'الحارس بيرمي فقاعة لسه مش موجودة على الشاشة');
  assert.ok(guard.includes('nvLog(') || guard.includes('DG.add('), 'التكرار بيحصل من غير أي أثر في التشخيص');
  assert.ok(fn.includes('_lastMsg.el=d'), 'الفقاعة مش بتتسجل عشان الحارس يعرف إنها لسه ظاهرة');
});
