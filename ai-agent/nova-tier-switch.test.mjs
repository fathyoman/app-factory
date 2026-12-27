/* The model switch that turned itself off. Fathy, 22 Dec, on 1312.7 (v18):
 * «بدوس عليه فيولّع، وبعدين يرجع مطفي على طول» و«لما أفتح الشاشة بيرجع مقفول».
 *
 * Cause, from the code: syncSw() ran over every `#settings .sw` and set its state from the
 * `data-for` attribute. The tier rows' switch has no `data-for`, and swOn(null) returns false, so
 * syncSw removed `on` from it. syncSw runs when settings opens and again on a 600 ms interval, so
 * the switch could not stay on for even one second while the row kept its blue border and the line
 * under it kept saying «مختار» — two parts of one screen contradicting each other.
 *
 * The tests below drive the real functions out of the page: syncSw over a fake DOM, brainPick with
 * a bridge that rejects, and the row renderer.
 *
 *   node ai-agent/nova-tier-switch.test.mjs
 */
import { readFileSync } from 'node:fs';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';
import vm from 'node:vm';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');

let failures = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failures++; console.log('FAIL: ' + m); };
const check = (c, m) => (c ? ok(m) : bad(m));

/* Every top-level function in the page ends with "}" on its own line at column 0. */
function fnSource(name) {
  let at = page.indexOf('async function ' + name + '(');
  if (at < 0) { at = page.indexOf('function ' + name + '('); }
  if (at < 0) { throw new Error('no function ' + name); }
  /* One-line functions (brainTierSet) close on their own start line. */
  const lineEnd = page.indexOf('\n', at);
  if (page.slice(at, lineEnd).trim().endsWith('}')) { return page.slice(at, lineEnd + 1); }
  const end = page.indexOf('\n}\n', at);
  if (end < 0) { throw new Error('no end for ' + name); }
  return page.slice(at, end + 2);
}

/* ---- 1) syncSw must not touch a switch it does not own ----------------------------------- */
{
  const mk = (dataFor, on) => {
    const el = {
      cls: new Set(on ? ['sw', 'on'] : ['sw']),
      getAttribute: (a) => (a === 'data-for' ? dataFor : null),
    };
    el.classList = {
      toggle: (c, want) => { if (want) { el.cls.add(c); } else { el.cls.delete(c); } },
    };
    return el;
  };
  const owned = mk('aliveBtn', true);
  const tier = mk(null, true);
  const ctx = {
    document: { querySelectorAll: () => [owned, tier] },
    swOn: (id) => id === 'aliveBtn' ? false : false,
    console,
  };
  vm.createContext(ctx);
  vm.runInContext(fnSource('syncSw') + '\n;globalThis.__sync=syncSw;', ctx);
  ctx.__sync();
  check(tier.cls.has('on'), 'سويتش الموديل (من غير data-for) بيفضل مولّع بعد syncSw');
  check(!owned.cls.has('on'), 'سويتش الإعدادات اللي ليه data-for بيتزامن عادي (اتقفل لأن حالته false)');
}

/* ---- 2) the tier row draws the saved choice as a lit switch ------------------------------- */
{
  const ctx = { console, window: {}, Math, String, Number };
  vm.createContext(ctx);
  vm.runInContext(
    fnSource('brainSelTier') + '\n' + fnSource('brainOrder') + '\n' + fnSource('brainTierRow') +
    '\n;globalThis.sel=brainSelTier;globalThis.row=brainTierRow;', ctx);

  const tiers = [
    { tier: '0.6b', label: 'خفيف', model: 'Qwen3-0.6B', ramVerdict: 'fits', diskFits: true, installed: true, sizeLabel: 'س', ramLabel: 'ر', diskLabel: 'د' },
    { tier: '1.7b', label: 'متوسط', model: 'Qwen3-1.7B', ramVerdict: 'fits', diskFits: true, installed: false, sizeLabel: 'س', ramLabel: 'ر', diskLabel: 'د' },
  ];
  ctx.localStorage = { getItem: () => '1.7b' };
  const sel = ctx.sel({ tiers });
  check(sel === '1.7b', 'brainSelTier بيرجّع الاختيار المحفوظ مش الحجم اللي شغال');
  const rowChosen = ctx.row(tiers[1], sel, '0.6b');
  const rowOther = ctx.row(tiers[0], sel, '0.6b');
  check(/class="sw on"/.test(rowChosen), 'صف الموديل المختار بيرسم السويتش مولّع');
  check(!/class="sw on"/.test(rowOther), 'الصف التاني السويتش بتاعه مقفول');
  check(!/data-for/.test(rowChosen), 'سويتش الموديل مالوش data-for، فمش من سويتشات syncSw');
}

/* ---- 3) the bridge rejecting the run keeps the user's choice and says why ---------------- */
{
  const store = {};
  const msgs = [];
  let refreshes = 0;
  const ctx = {
    console, Math, String, Number,
    localStorage: {
      getItem: (k) => (k in store ? store[k] : null),
      setItem: (k, v) => { store[k] = String(v); },
      removeItem: (k) => { delete store[k]; },
    },
    document: { getElementById: () => ({}) },
    setTimeout: (fn) => { fn(); return 0; },
    brainB: () => ({ setTier: () => { throw new Error('الرام مش كفاية'); } }),
    brainTierInfo: () => ({ tier: '1.7b', installed: false }),
    brainSmallestFit: () => ({ label: 'خفيف', model: 'Qwen3-0.6B' }),
    brainRefresh: () => { refreshes++; },
    nvSay: (t) => { msgs.push(String(t)); },
    brainLast: { tier: '0.6b', runTier: '0.6b' },
  };
  vm.createContext(ctx);
  /* ٢٧ ديسمبر: القاعدة اتغيّرت بعد سكرين شوت المفتاحين — الجسر لما يرفض التشغيل، الاختيار
     بيرجع للحالة اللي قبله، والرسالة بتقول السبب. مفيش مفتاح ON على حاجة ماشتغلتش. */
  vm.runInContext(['nvBrainSel', 'nvBrainSetSel', 'nvBrainRevert', 'nvBrainSelName', 'nvCatSelName']
    .map((f) => fnSource(f)).join('\n') + '\n' + fnSource('brainPick') + '\n;globalThis.__pick=brainPick;', ctx);
  ctx.__pick('1.7b');
  check(store.aiBrainTier !== '1.7b', 'الجسر رفض ← المفتاح لسه على الحجم اللي ماشتغلتش');
  check(refreshes >= 1, 'الجسر رفض ← الشاشة اتعاد رسمها عشان المفتاح يرجع');
  const said = msgs.join(' | ');
  check(/رجعت لـ/.test(said), 'الجسر رفض ← الرسالة مابتقولش رجع لإيه');
  check(/الرام مش كفاية/.test(said), 'الجسر رفض ← الرسالة بتقول السبب اللي رجع من الجسر');
}

/* ---- 4) the dead select path cannot clobber the choice ----------------------------------- */
{
  const store = { aiBrainTier: '1.7b' };
  const ctx = {
    console, String, Number,
    localStorage: {
      getItem: (k) => (k in store ? store[k] : null),
      setItem: (k, v) => { store[k] = String(v); },
      removeItem: (k) => { delete store[k]; },
    },
    document: { getElementById: () => null },
    setTimeout: () => 0,
    brainB: () => null,
    brainRefresh: () => {},
  };
  vm.createContext(ctx);
  vm.runInContext(fnSource('brainTierSet') + '\n;globalThis.__set=brainTierSet;', ctx);
  ctx.__set();
  check(store.aiBrainTier === '1.7b', 'brainTierSet من غير <select> مابيكتبش aiBrainTier (مابقاش يرجّعها auto)');
  check(!/id="brainTier"/.test(page), 'الصفحة مافيهاش <select id="brainTier"> خالص، فمسار الحفظ القديم مابيلمسش الاختيار');
}

/* ---- 5) the three writers of aiBrainTier are the ones we expect -------------------------- */
{
  const writers = page.split('\n')
    .map((l, i) => ({ n: i + 1, l }))
    .filter((x) => /setItem\('aiBrainTier'/.test(x.l))
    .map((x) => x.n);
  /* ٢٧ ديسمبر: الكتابة بقت من مكان واحد (nvBrainSetSel) + رجوع الحالة (nvBrainRevert)،
     فصف الكتالوج والمستوى بيكتبوا من نفس المصدر وبنفس القيمة الواحدة. */
  check(writers.length === 4, 'عدد كتاب aiBrainTier اتغيّر من غير ما حد يقول (لقينا ' + writers.length + ')');
  check(page.split('\n').some((l) => /localStorage\.setItem\('aiBrainTier',sel\)/.test(l)), 'كاتب المصدر الواحد مش موجود');
  check(/nvBrainSetSel\('cat:'\+id\)/.test(page), 'صف الكتالوج مش بيكتب من المصدر الواحد');
  const pickAt = page.indexOf('function brainPick(');
  check(writers.some((n) => page.slice(0, page.indexOf('\n', page.split('\n').slice(0, n).join('\n').length)).length > pickAt),
    'brainPick واحد من الكتاب (اختيار المستخدم نفسه)');
  const syncAt = page.indexOf('function syncSw(');
  const syncBody = page.slice(syncAt, page.indexOf('\n}\n', syncAt));
  check(/if\(!k\)\{continue;\}/.test(syncBody), 'syncSw بيتخطى السويتشات اللي من غير data-for');
  check(/#settings \.sw/.test(syncBody), 'syncSw لسه بيشتغل على سويتشات الإعدادات بس');
}

console.log('');
console.log(failures === 0 ? 'ALL OK' : failures + ' FAILURES');
process.exit(failures === 0 ? 0 : 1);
