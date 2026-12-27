/*
 * بوابة النسخة الكاملة قبل التطبيق — تستات الحقيقة.
 *
 * اللي بيتقاس هنا:
 *  ١) النسخة المنشورة (v58) ونسخة مبنية من الشجرة الحالية بيعدّوا الفحص الساكن — يعني البوابة
 *     ما بترفضش الشغل السليم.
 *  ٢) كل نوع كسر بيترفض فعلًا: شاشة اتشالت، زرار اتشال، زرار بينادي دالة مش موجودة، id الكود
 *     بيقراه واتشال، ملف مساعد ناقص.
 *  ٣) الشيل الصامت مرفوض، والشيل المُعلن في NOVA-OTA بيعدّي.
 *  ٤) الفحص نفسه لو وقع = رفض (مش تعدية)، والربط بيحصل قبل أي تخزين.
 *  ٥) التشغيل الفعلي في إطار معزول: بيتنفذ في Chrome لو موجود (وبيتخطى بصراحة لو مش موجود).
 *
 *   node --test ai-agent/nova-fullgate.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, writeFileSync, existsSync, mkdtempSync, rmSync } from 'node:fs';
import { spawn, execFileSync } from 'node:child_process';
import { createServer } from 'node:http';
import { tmpdir } from 'node:os';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';
import vm from 'node:vm';
import zlib from 'node:zlib';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');

/* الدوال الحقيقية من الصفحة: من قايمة الرموز الأساسية لحد نداء التنزيل. */
const start = page.indexOf('var NV_REQUIRED_SYMBOLS=[');
const end = page.lastIndexOf('async function nvOtaDownload(info){');
assert.ok(start > 0 && end > start, 'مقدرتش ألاقي بلوك البوابة في الصفحة');
const src = page.slice(start, end);
assert.ok(!src.includes('</script'), 'بلوك البوابة لازم ما يحتويش قافل سكربت');

const ctx = vm.createContext({ console, JSON, String, RegExp, Function, Object, Math, Array, Error, Promise, Number, Boolean, TextDecoder });
vm.runInContext(src, ctx);
const G = ctx;

/* أول ملف جوه zip (نفس اللي التطبيق بيفكّه) — من غير أي مكتبة. */
function firstZipEntry(buf) {
  let e = -1;
  for (let i = buf.length - 22; i >= Math.max(0, buf.length - 70000); i--) {
    if (buf.readUInt32LE(i) === 0x06054b50) { e = i; break; }
  }
  assert.ok(e >= 0, 'الملف مش zip');
  const cd = buf.readUInt32LE(e + 16);
  assert.equal(buf.readUInt32LE(cd), 0x02014b50, 'zip تالف');
  const method = buf.readUInt16LE(cd + 10);
  const csize = buf.readUInt32LE(cd + 20);
  const nl = buf.readUInt16LE(cd + 28);
  const loff = buf.readUInt32LE(cd + 42);
  const name = buf.subarray(cd + 46, cd + 46 + nl).toString('utf8');
  const ln = buf.readUInt16LE(loff + 26), le = buf.readUInt16LE(loff + 28);
  const data = buf.subarray(loff + 30 + ln + le, loff + 30 + ln + le + csize);
  const bytes = method === 0 ? data : zlib.inflateRawSync(data);
  return { name, text: bytes.toString('utf8') };
}

const shipped = firstZipEntry(readFileSync(join(here, '..', 'ota', 'bundles', 'Nova-web-v58-b1324.zip'))).text;

/* نسخة مبنية من الشجرة الحالية بنفس سكربت البناء (ضم السكربتات الجانبية). */
function buildCurrent() {
  const out = join(mkdtempSync(join(tmpdir(), 'nvfg-')), 'nova-web.html');
  execFileSync('node', [join(here, '..', 'scripts', 'inline-js.mjs'), join(here, 'index.html'), out], { stdio: 'ignore' });
  return readFileSync(out, 'utf8');
}
const built = buildCurrent();

const badText = (r) => (r.bad || []).join(' | ');

/* ---------- ١) الشغل السليم بيعدّي ---------- */

test('النسخة المنشورة v58 بتعدّي الفحص الساكن', () => {
  const r = G.nvFullStatic(shipped, shipped);
  assert.equal(r.ok, true, badText(r));
  assert.ok(r.counts.screens >= 15, 'شاشات: ' + r.counts.screens);
  assert.ok(r.counts.buttons >= 170, 'أزرار: ' + r.counts.buttons);
  assert.ok(r.counts.ids >= 240, 'ids: ' + r.counts.ids);
});

test('نسخة مبنية من الشجرة الحالية بتعدّي مقابل v58 (مفيش رفض للشغل السليم)', () => {
  const r = G.nvFullStatic(built, shipped);
  assert.equal(r.ok, true, badText(r));
  assert.equal(r.gone.screens.length, 0, 'شاشات اتشالت: ' + r.gone.screens.join(', '));
  assert.equal(r.gone.buttons.length, 0, 'أزرار اتشالت: ' + r.gone.buttons.join(', '));
});

/* ---------- ٢) كل نوع كسر بيترفض ---------- */

test('شاشة اتشالت من النسخة = رفض', () => {
  /* الشاشات اللي في الماركب الساكن (مش اللي بتتعمل بالكود وقت التشغيل). */
  const screen = G.nvFullScreens(G.nvFullMarkup(shipped))[0];
  assert.ok(screen, 'مفيش شاشة ساكنة في النسخة');
  const r = G.nvFullStatic(shipped.split('id="' + screen.id + '"').join('id="' + screen.id + 'Gone"'), shipped);
  assert.equal(r.ok, false);
  assert.match(badText(r), /شاشات اختفت/);
  assert.match(badText(r), new RegExp(screen.id));
});

test('عناصر بتتعمل بالكود مش بتتحسب انحدار (مفيش رفض لحزمة سليمة)', () => {
  /* النسخة الشغالة بتتقري من DOM بعد التشغيل، ففيها أزرار وشاشات اتعملت بالكود. لو اتحسبت
     انحدار كانت هترفض كل حزمة. */
  const dom = shipped.replace('</body>', '<div id="runtimeOnlyPanel"></div><button id="runtimeOnlyBtn" onclick="nvOtaShow()">x</button></body>');
  const r = G.nvFullStatic(shipped, dom);
  assert.equal(r.ok, true, badText(r));
});

test('زرار اتشال من النسخة = رفض', () => {
  const id = G.nvFullButtons(shipped).find((b) => b.id && /^[A-Za-z][\w-]*$/.test(b.id));
  assert.ok(id, 'مفيش زرار بـid في النسخة');
  const r = G.nvFullStatic(shipped.replace('id="' + id.id + '"', 'id="' + id.id + 'Gone"'), shipped);
  assert.equal(r.ok, false);
  assert.match(badText(r), /أزرار اختفت/);
});

test('زرار بينادي دالة مش موجودة في النسخة = رفض', () => {
  /* دالة بيتنده عليها من onclick في الماركب بتاع الصفحة (مش زرار بيتعمل بالكود). */
  const handlers = Object.keys(G.nvFullHandlers(shipped));
  const fn = handlers.find((h) => shipped.includes('function ' + h + '(') && !['if', 'for', 'while', 'return', 'typeof'].includes(h));
  assert.ok(fn, 'مفيش معالج على دالة معروفة في النسخة');
  const r = G.nvFullStatic(shipped.split('function ' + fn + '(').join('function ' + fn + 'Gone('), shipped);
  assert.equal(r.ok, false, 'الدالة ' + fn + ' اتشالت والنسخة عدّت');
  assert.match(badText(r), /دوال مش موجودة/);
});

test('id الكود بيقراه واتشال = رفض', () => {
  const reads = Object.keys(G.nvFullIdReads(shipped)).filter((k) => shipped.includes('id="' + k + '"'));
  assert.ok(reads.length > 0, 'مفيش id مقروء وموجود');
  const r = G.nvFullStatic(shipped.split('id="' + reads[0] + '"').join('id="' + reads[0] + 'Gone"'), shipped);
  assert.equal(r.ok, false);
  assert.match(badText(r), /ids الكود بيقراها/);
});

test('ملف مساعد متبقّي في النسخة = رفض (الحزمة ملف واحد)', () => {
  const r = G.nvFullStatic(shipped.replace('</body>', '<script src="nova-extra.js"></script></body>'), shipped);
  assert.equal(r.ok, false);
  assert.match(badText(r), /ملفات مش في الحزمة/);
});

/* ---------- ٣) الشيل الصامت مرفوض والمُعلن بيعدّي ---------- */

test('شيل غير معلن = رفض، ونفس الشيل وهو معلن في NOVA-OTA = تعدية', () => {
  /* زرار مش مقروء من الكود: شيله بيلمس فحص الأزرار بس. */
  const reads = G.nvFullIdReads(shipped);
  const btn = G.nvFullButtons(shipped).find((b) => b.id && !reads[b.id]);
  assert.ok(btn, 'مفيش زرار بـid ومش مقروء أختبره');
  const gone = shipped.replace('id="' + btn.id + '"', 'id="' + btn.id + 'Gone"');
  const undeclared = G.nvFullStatic(gone, shipped);
  assert.equal(undeclared.ok, false);
  assert.match(badText(undeclared), /أزرار اختفت/);
  const declared = gone.replace(/<!--NOVA-OTA (\{[^}]*\})-->/, (m, j) => {
    const meta = JSON.parse(j);
    meta.removed = [btn.id];
    return '<!--NOVA-OTA ' + JSON.stringify(meta) + '-->';
  });
  assert.notEqual(declared, gone, 'مفيش ختم NOVA-OTA في النسخة أعدّله');
  const r = G.nvFullStatic(declared, shipped);
  assert.equal(r.ok, true, badText(r));
});

/* ---------- ٤) الفحص اللي بيوقع = رفض، والربط قبل التخزين ---------- */

test('الفحص نفسه لو وقع بيرجع رفض مش تعدية', async () => {
  const poisoned = { toString() { throw new Error('boom'); } };
  const r = await G.nvFullCheck(poisoned, shipped);
  assert.equal(r.ok, false);
  assert.match(badText(r), /الفحص نفسه وقع/);
});

test('النسخة الفاضية بتترفض', async () => {
  const r = await G.nvFullCheck('<html></html>', shipped);
  assert.equal(r.ok, false);
});

test('البوابة مربوطة قبل أي تخزين، وفشلها بيرجع قبل التطبيق', () => {
  const gateAt = page.indexOf('await nvFullCheck(html,_curHtml)');
  const putAt = page.indexOf('nvIdbPut(html,async function(ok){');
  assert.ok(gateAt > 0, 'مفيش نداء للبوابة الكاملة');
  assert.ok(putAt > gateAt, 'البوابة لازم تكون قبل التخزين');
  const between = page.slice(gateAt, putAt);
  assert.match(between, /if\(!_full\.ok\)\{/, 'مفيش فرع رفض');
  assert.match(between, /return;/, 'الرفض لازم يرجع قبل التخزين');
  assert.match(page.slice(gateAt - 400, gateAt), /try\{/, 'النداء لازم يكون جوه try');
  assert.match(page, /nvRejectChoice\('النسخة مرفوضة'/, 'مفيش شاشة رفض بالعربي');
});

test('فحص التشغيل بيتحط قبل سكربتات النسخة وبيرجّع نتيجة', () => {
  const plan = G.nvFullPlan(shipped);
  assert.ok(plan.screens.length >= 5, 'شاشات الخطة: ' + plan.screens.length);
  assert.equal(plan.screens.filter((s) => !s.opener).length, 0, 'الخطة فيها شاشة بلا دالة فتح');
  const injected = G.nvFullProbeHtml(shipped, plan);
  const probeAt = injected.indexOf('data-nvfg="1"');
  assert.ok(probeAt > 0, 'الفحص مش متحقن');
  assert.equal(injected.search(/<script/i), injected.indexOf('<script data-nvfg'), 'الفحص لازم يكون أول سكربت في الصفحة');
  assert.equal((injected.match(/data-nvfg="1"/g) || []).length, 1, 'الفحص اتحقن أكتر من مرة');
  const probe = G.nvFullProbeSource(plan);
  for (const marker of ['__nvBooted', 'localStorage', 'indexedDB', 'XMLHttpRequest', 'postMessage', 'getElementById']) {
    assert.ok(probe.includes(marker), 'الفحص ناقص: ' + marker);
  }
});

/* ---------- ٥) التشغيل الفعلي في إطار معزول (Chrome) ----------
 * من غير أي مكتبة ومن غير WebSocket (مش موجود في Node 20 اللي بيشغّل الـCI): سيرفر محلي صغير
 * بيقدّم صفحة الفحص، والصفحة بترجّع نتيجة التشغيل بـPOST. */

function findChrome() {
  const want = process.env.CHROME;
  for (const c of [want, '/usr/bin/google-chrome', '/usr/bin/google-chrome-stable', '/usr/bin/chromium', '/usr/bin/chromium-browser']) {
    if (c && existsSync(c)) return c;
  }
  return null;
}

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

function harnessPage(candidate, i, gateMode) {
  const payload = JSON.stringify(candidate).replace(/</g, '\\u003c');
  /* وضعان على نفس الهيكل: الفحص الخام (nvFullProbe) للتستات اللي بتقيس الشاشات، والقرار
     الحقيقي (nvFullCheck) للتستات اللي بتقيس APPLY/REJECT. الهيكل واحد عشان ما يبقاش
     فيه نسختين من نفس السطور تتحرك لوحدها. */
  const body = gateMode
    ? 'nvFullCheck(cand,null).then(function(rep){back({ok:rep.ok,bad:rep.bad,warn:rep.warn,errors:(rep.probe&&rep.probe.errors)||[]});})'
    : 'var plan=nvFullPlan(cand);plan.wait=2000;'
      + 'nvFullProbe(cand,plan).then(back).catch(function(e){back({ran:false,ok:false,bad:["الفحص وقع: "+String(e&&e.message||e)],errors:[],screens:[]});});';
  return '<!DOCTYPE html><html><head><meta charset="utf-8"></head><body>'
    + '<script>' + src + '</script>'
    + '<script type="application/json" id="cand">' + payload + '</script>'
    + '<script>'
    + 'var cand=JSON.parse(document.getElementById("cand").textContent);'
    + 'function back(o){try{fetch("/r?i=' + i + '",{method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify(o)});}catch(e){}}'
    + 'try{' + body + '}'
    + 'catch(e){back({ran:false,ok:false,bad:["الفحص وقع: "+String(e&&e.message||e)],errors:[],screens:[]});}'
    + '</script></body></html>';
}

/* نسخة واحدة من Chrome لكل حالة، بالترتيب: التابات المتعددة في headless ما كانتش بتحمّل
   كل الصفحات، والتحميل المتوازي كان بيأثر على تستات تانية. بيرجّع null لو مفيش Chrome. */
async function probeOne(candidate, gateMode) {
  const bin = findChrome();
  if (!bin) return null;
  const html = harnessPage(candidate, 0, gateMode);
  let deliver = null;
  const got = new Promise((res) => { deliver = res; });
  const server = createServer((req, res) => {
    if (req.method === 'POST') {
      let body = '';
      req.on('data', (c) => { body += c; });
      req.on('end', () => {
        res.end('ok');
        try { deliver(JSON.parse(body)); }
        catch (e) { deliver({ ran: false, ok: false, bad: ['نتيجة مش مفهومة: ' + body.slice(0, 100)] }); }
      });
      return;
    }
    res.setHeader('Content-Type', 'text/html; charset=utf-8');
    res.end(html);
  });
  await new Promise((res) => server.listen(0, '127.0.0.1', res));
  const port = server.address().port;
  const profile = mkdtempSync(join(tmpdir(), 'nvfg-chrome-'));
  const child = spawn(bin, ['--headless=new', '--disable-gpu', '--no-sandbox', '--hide-scrollbars',
    '--no-first-run', '--no-default-browser-check', '--enable-unsafe-swiftshader', '--window-size=390,844',
    `--user-data-dir=${profile}`, `http://127.0.0.1:${port}/h`], { stdio: 'ignore' });
  try {
    return await Promise.race([got, sleep(60000).then(() => null)]);
  } finally {
    try { child.kill('SIGKILL'); } catch (e) {}
    try { server.close(); } catch (e) {}
    try { rmSync(profile, { recursive: true, force: true }); } catch (e) {}
  }
}

async function probeCases(cases) {
  const out = {};
  for (const name of Object.keys(cases)) {
    out[name] = await probeOne(cases[name]);
    if (out[name] === null) return null;
  }
  return out;
}

const BROKEN_SCREEN = shipped.replace('id="settings"', 'id="settingsGone"');
const BROKEN_BOOT = shipped.split('window.__nvBooted=1;').join('window.__nvBootedGone=1;');
let chromeRun = null;
const probes = () => (chromeRun = chromeRun || probeCases({ good: shipped, screenGone: BROKEN_SCREEN, noBoot: BROKEN_BOOT }));

test('التشغيل الفعلي: النسخة المنشورة بتقلع وكل شاشة بتفتح', async (t) => {
  const all = await probes();
  if (!all) { t.skip('مفيش Chrome على الجهاز — التشغيل الفعلي اتخطى'); return; }
  const r = all.good;
  assert.ok(r, 'النسخة السليمة ما رجّعتش نتيجة');
  assert.equal(r.ran, true, 'الفحص ما اشتغلش: ' + badText(r));
  assert.equal(r.ok, true, badText(r));
  assert.ok(r.screens.length >= 5, 'شاشات اتفحصت: ' + r.screens.length);
  assert.equal(r.screens.filter((s) => !s.ok).length, 0, JSON.stringify(r.screens.filter((s) => !s.ok)));
});

test('التشغيل الفعلي: شاشة مش موجودة بترفض النسخة', async (t) => {
  const all = await probes();
  if (!all) { t.skip('مفيش Chrome على الجهاز'); return; }
  const r = all.screenGone;
  assert.ok(r, 'ما رجّعتش نتيجة');
  assert.equal(r.ok, false, 'النسخة المكسورة عدّت التشغيل');
  assert.match(badText(r), /settings/);
});

test('التشغيل الفعلي: نسخة ما بتقلعش بترفض', async (t) => {
  assert.notEqual(BROKEN_BOOT, shipped, 'مفيش علامة إقلاع أعدّلها');
  const all = await probes();
  if (!all) { t.skip('مفيش Chrome على الجهاز'); return; }
  const r = all.noBoot;
  assert.ok(r, 'ما رجّعتش نتيجة');
  assert.equal(r.ok, false, 'نسخة ما بتقلعش عدّت التشغيل');
  assert.match(badText(r), /قلعتش|شاشات مش بتفتح/);
});

/* ---------- ٤ب) خطأ JavaScript وقت التشغيل = رفض، والمعروف بس هو اللي بيعدّي ----------
 * عيب ٢٧ ديسمبر (v156): حزمة فيها throw بعد <head> اترفضت في التقرير واتطبقت في الواقع.
 * اللي بيتقاس هنا بالظبط:
 *  (١) throw في أول سكربت → رفض · (٢) throw في سكربت تاني (غير متزامن) → رفض
 *  (٣) حزمة سليمة → تطبيق · (٤) persist لوحده (خطأ الساندبوكس المعروف) → مش رفض
 *  (٥) خطأ حقيقي ورا ٤ تكرارات لـpersist → رفض (التكرار ما بيزوّقش اللي وراه)
 * المسطرة والأرقام: /workspace/nova-qa/measure-gate.mjs (قياس على v179 وv183 في Chrome). */

const PERSIST_MSG = "promise: Failed to execute 'persist' on 'StorageManager': The operation is not supported in this context.";
const THROW_FIRST = shipped.replace(/<head[^>]*>/i, (m) => m + '<script>throw new Error("boom-first");</script>');
/* بعد آخر سكربت في الصفحة: الصفحة مابتقفلش سكربتها عند </body>، فالحقن هناك بيكسر سكربت
   قايم (اتقاس: SyntaxError بدل الخطأ المقصود). الإلحاق في آخر الملف بيدخل كسكربت لوحده. */
const THROW_LATER = shipped + '<script>setTimeout(function(){throw new Error("boom-later");},50);</script>';
const PERSIST_ONLY = shipped.replace(/<head[^>]*>/i, (m) => m + '<script>try{navigator.storage.persist();}catch(e){}</script>');

/* الحكم من دالة الصفحة نفسها، بفحص تشغيل مُحاكى — عشان يبقى مقاسًا من غير Chrome. */
async function decideWith(errors, bad) {
  const saved = G.nvFullProbe;
  G.nvFullProbe = async () => ({ ran: true, ok: true, bad: bad || [], errors, screens: [{ id: 'settings', ok: true }] });
  try { return await G.nvFullCheck(shipped, shipped); }
  finally { G.nvFullProbe = saved; }
}

test('خطأ الساندبوكس المعروف لوحده مش رفض', async () => {
  const r = await decideWith([PERSIST_MSG]);
  assert.equal(r.ok, true, 'persist لوحده رفض الحزمة: ' + badText(r));
  assert.ok(r.warn.some((w) => /معروف/.test(w)), 'المعروف ما اتسجلش في الـwarn');
});

test('خطأ حقيقي ورا ٤ تكرارات لـpersist = رفض (التكرار ما بيزوّقش اللي وراه)', async () => {
  const r = await decideWith([PERSIST_MSG, PERSIST_MSG, PERSIST_MSG, PERSIST_MSG, 'error: Uncaught Error: boom-hidden']);
  assert.equal(r.ok, false, 'الخطأ الحقيقي اتخبّى ورا المعروف');
  assert.match(badText(r), /boom-hidden/);
});

test('التشغيل الفعلي: throw في أول سكربت بترفض الحزمة', async (t) => {
  assert.notEqual(THROW_FIRST, shipped, 'مفيش <head> أعدّل بعده');
  const r = await probeOne(THROW_FIRST, true);
  if (!r) { t.skip('مفيش Chrome على الجهاز'); return; }
  assert.equal(r.ok, false, 'حزمة فيها throw في أول سكربت عدّت');
  assert.match(JSON.stringify(r.errors), /boom-first/, 'الخطأ ما اتجمعش: ' + JSON.stringify(r.errors));
});

test('التشغيل الفعلي: throw في سكربت تاني بترفض الحزمة', async (t) => {
  assert.notEqual(THROW_LATER, shipped, 'مفيش </body> أعدّل عنده');
  const r = await probeOne(THROW_LATER, true);
  if (!r) { t.skip('مفيش Chrome على الجهاز'); return; }
  assert.equal(r.ok, false, 'حزمة فيها throw متأخر عدّت');
  assert.match(JSON.stringify(r.errors), /boom-later/, 'الخطأ ما اتجمعش: ' + JSON.stringify(r.errors));
});

test('التشغيل الفعلي: الحزمة السليمة بتتطبق، وأخطاؤها كلها معروفة', async (t) => {
  const r = await probeOne(shipped, true);
  if (!r) { t.skip('مفيش Chrome على الجهاز'); return; }
  assert.equal(r.ok, true, 'الحزمة السليمة اترفضت: ' + JSON.stringify(r.bad || r.errors));
  const unknown = (r.errors || []).filter((e) => !G.nvProbeErrKnown(String(e)));
  assert.deepEqual(unknown, [], 'خطأ مش معروف في حزمة سليمة (كان هيرفضها): ' + JSON.stringify(unknown));
});

test('التشغيل الفعلي: persist لوحده مش رفض', async (t) => {
  const r = await probeOne(PERSIST_ONLY, true);
  if (!r) { t.skip('مفيش Chrome على الجهاز'); return; }
  assert.equal(r.ok, true, 'persist لوحده رفض الحزمة');
});

/* ---------- ٥) البوابة بتقارن بمصدر مشحون، وعناصر وقت التشغيل مش «اتشالت» ---------- */

test('المقارنة بمصدر مشحون: مفيش outerHTML في مسار البوابة', () => {
  assert.ok(page.includes('await nvOtaBaseSource()'), 'البوابة لسه بتاخد الـDOM الحيّ');
  assert.ok(!page.includes("_curHtml=document.documentElement.outerHTML"), 'لسه فيه مسار outerHTML');
  const body = page.slice(page.indexOf('async function nvOtaBaseSource'), page.indexOf('async function nvFullCheck'));
  assert.match(body, /nvIdbGetKey\('html'/, 'المصدر المشحون لازم يتقرا من التخزين');
  assert.match(body, /localStorage\.getItem\('nvOtaArt'\)/, 'لازم يتأكد إن فيه حزمة مطبَّقة');
});

test('عنصر بيتعمله الكود وقت التشغيل: موجود في الشغالة ومش في الحزمة → بيعدّي', async () => {
  assert.ok(shipped.includes("id='nvSearchBox'"), 'الحزمة لازم تكون بتعمل nvSearchBox وقت التشغيل');
  assert.ok(shipped.includes("id='nvBargeBtn'"), 'الحزمة لازم تكون بتعمل nvBargeBtn وقت التشغيل');
  const running = shipped.replace('<body',
    '<div id="nvSearchBox"></div><button id="nvBargeBtn" onclick="zzRuntimeOnly()">بارج</button><body');
  const r = await G.nvFullCheck(shipped, running);
  assert.ok(!r.gone.screens.includes('nvSearchBox'), 'شاشة وقت التشغيل اتحسبت اتشالت: ' + badText(r));
  assert.ok(!r.gone.buttons.includes('#nvBargeBtn'), 'زرار وقت التشغيل اتحسب اتشال: ' + badText(r));
});

test('عنصر ثابت اتشال فعلًا من الحزمة → بيترفض', async () => {
  const running = shipped.replace('<body',
    '<div id="zzSettingsBox"></div><button id="zzOnlyBtn" onclick="zzOnlyHandler()">زرار</button><body');
  const r = await G.nvFullCheck(shipped, running);
  assert.equal(r.ok, false, 'شاشة وزرار اتشالوا والبواية عدّتهم');
  assert.ok(r.gone.screens.includes('zzSettingsBox'), 'الشاشة الثابتة ما اتحسبتش: ' + badText(r));
  /* الرفض بقى بيكتب الاسم الظاهر جنب الـid: «#zzOnlyBtn «زرار»». */
  assert.ok(r.gone.buttons.some((x) => String(x).indexOf('#zzOnlyBtn') === 0), 'الزرار الثابت ما اتحسبش: ' + badText(r));
  assert.ok(r.gone.buttons.some((x) => String(x).indexOf('زرار') > 0), 'الرفض ما سمّاش الزرار باسمه: ' + badText(r));
});

/* ---------- ٦) الزرار التالت في شاشة الرفض: «ثبّت على كل حال» ---------- */

test('«ثبّت على كل حال» بيثبّت فعلًا رغم رفض الفحص', () => {
  let deleted = 0;
  const r = G.nvRejectResolve('force', { del: () => { deleted += 1; } });
  assert.equal(r.install, true, 'التثبيت بالقوة مش بيثبّت');
  assert.equal(r.deleted, false);
  assert.equal(deleted, 0, 'التثبيت بالقوة مسح الحزمة');
});

test('«سيبها» مش بتثبّت ومش بتحذف', () => {
  let deleted = 0;
  const r = G.nvRejectResolve('keep', { del: () => { deleted += 1; } });
  assert.equal(r.install, false, '«سيبها» ثبّتت');
  assert.equal(r.deleted, false);
  assert.equal(deleted, 0);
});

test('«احذف» بتحذف ومش بتثبّت', () => {
  let deleted = 0;
  const r = G.nvRejectResolve('delete', { del: () => { deleted += 1; } });
  assert.equal(r.install, false);
  assert.equal(r.deleted, true);
  assert.equal(deleted, 1);
});

test('شاشة الرفض فيها تلات أزرار، والتالت مش الافتراضي', () => {
  assert.match(page, /ثبّت على كل حال/, 'مفيش زرار تالت');
  const body = page.slice(page.indexOf('function nvRejectChoice'), page.indexOf('async function nvOtaDownload'));
  assert.match(body, /res\('keep'\)/, 'مفيش مسار «سيبها»');
  assert.match(body, /res\('force'\)/, 'مفيش مسار «ثبّت على كل حال»');
  assert.ok(!/Promise\.resolve\('force'\)/.test(body), '«ثبّت على كل حال» اتحوّل لافتراضي');
  assert.ok(!/confirmCard\('النسخة مرفوضة'/.test(page), 'لسه شاشة الرفض بزرين (الكاملة)');
  assert.ok(!/confirmCard\('الحزمة مرفوضة'/.test(page), 'لسه شاشة الرفض بزرين (الخفيفة)');
});

test('«ثبّت على كل حال» بيكمّل على مسار التخزين بدل ما يرجع', () => {
  const i = page.indexOf('_fact.install');
  assert.ok(i > 0, 'مفيش مسار تثبيت لقرار الرفض الكامل');
  assert.match(page.slice(i, i + 600), /_fforce=true/, 'التثبيت مش بيتسجّل');
  const guard = page.indexOf('if(!_fforce){ return; }');
  assert.ok(guard > i, 'الرجوع مش مشروط بقرار المستخدم');
  const store = page.indexOf('nvIdbPut(html,async function(ok){');
  assert.ok(store > guard, 'التخزين لازم يجي بعد قرار التثبيت، مش قبل الفحص');
  const li = page.indexOf('_lact.install');
  assert.ok(li > 0, 'مفيش مسار تثبيت لقرار الرفض الخفيف');
  assert.ok(page.indexOf('if(!_lforce){ return; }') > li, 'الخفيف ما بيمشيش على التخزين');
});

/* ---------- ٧) نجاح الفحص = تطبيق أوتوماتيك ---------- */

test('الفحص نجح → تطبيق أوتوماتيك؛ فشل → قرار المستخدم بس', () => {
  assert.equal(G.nvOtaAfterGate(true), 'auto', 'نجاح الفحص مش تطبيق أوتوماتيك');
  assert.equal(G.nvOtaAfterGate(false), 'manual', 'الفشل بقى تطبيق أوتوماتيك');
});

test('مسار النجاح بيطبّق من غير أي دوسة، والمسار القديم بزراير اتشال', () => {
  assert.ok(!/confirmCard\('تحديث جاهز'/.test(page), 'لسه فيه شاشة «تحديث جاهز» بدوسة');
  const i = page.indexOf("if(nvOtaAfterGate(true)==='auto')");
  assert.ok(i > 0, 'مفيش فرع التطبيق الأوتوماتيك');
  const after = page.slice(i, i + 700);
  assert.match(after, /nvOtaApply\(\)/, 'الأوتوماتيك مش بينادي التطبيق');
  assert.ok(!/await confirmCard/.test(after), 'الأوتوماتيك مستني دوسة');
  assert.ok(!/_go/.test(after), 'لسه فيه قرار يدوي في مسار النجاح');
});

test('الفشل مش بيكتب ولا بيطبّق لوحده', () => {
  const i = page.indexOf("if(!_fforce){ return; }");
  const j = page.indexOf("if(!_lforce){ return; }");
  assert.ok(i > 0 && j > 0, 'الرجوع عند الفشل مش موجود');
  const store = page.indexOf('nvIdbPut(html,async function(ok){');
  assert.ok(store > i && store > j, 'الفشل بيوصل للتخزين');
});
