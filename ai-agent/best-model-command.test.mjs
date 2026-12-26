/* Test: أمر «افحص إمكانات التليفون ونزّل أحسن موديل» — القرار من أرقام الجهاز، والحجب بالعتبة.
 *
 * القاعدة (فتحي، ٢٤ ديسمبر): فوق ١٠٠ ميجا على الداتا = واي فاي بس؛ لحد العتبة = الداتا مسموحة.
 * ونوع الشبكة «مش معروف» مش إذن: ماننزّلش.
 *
 * Run: node --test ai-agent/best-model-command.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const html = readFileSync(join(here, 'index.html'), 'utf8');

function fn(name) {
  const re = new RegExp('(?:^|\\n)function ' + name + '\\s*\\(', 'g');
  const m = re.exec(html);
  if (!m) { throw new Error('not found: ' + name); }
  let i = html.indexOf('{', m.index + m[0].length - 1);
  let depth = 0;
  for (; i < html.length; i++) {
    if (html[i] === '{') { depth++; } else if (html[i] === '}') { depth--; if (depth === 0) { i++; break; } }
  }
  return html.slice(m.index, i);
}
const plan = new Function('var NV_MOBILE_LIMIT=100*1024*1024;' + fn('nvBestModelPlan') + '\nreturn nvBestModelPlan;')();

const SMALL = 40 * 1024 * 1024;
const BIG = 900 * 1024 * 1024;
const tiers = [
  { tier: 'small', label: 'الأصغر', model: 'Qwen3-0.6B', sizeLabel: '327 ميجا', bytes: SMALL, ramFits: true, diskFits: true, installed: false },
  { tier: 'big', label: 'الأقوى', model: 'Qwen3-1.7B', sizeLabel: '932 ميجا', bytes: BIG, ramFits: true, diskFits: true, installed: false },
  { tier: 'huge', label: 'أقوى من الجهاز', model: 'Gemma 4 E2B', sizeLabel: '2.3 جيجا', bytes: 2400000000, ramFits: false, diskFits: true, installed: false }
];
const base = { model: 'Helio G81', availRamMb: 1800, totalMemMb: 4000, freeDiskMb: 20000, tiers };

test('بيختار أقوى موديل بيدخل في رام ومساحة الجهاز', () => {
  const r = plan(Object.assign({}, base, { netKind: 'wifi' }));
  assert.equal(r.ok, true);
  assert.equal(r.best.tier, 'big', 'اختار موديل مش داخل في الرام أو ساب الأقوى اللي ينفع');
});

test('فوق ١٠٠ ميجا على الداتا: «مستني الواي فاي» ومايبدأش', () => {
  const r = plan(Object.assign({}, base, { netKind: 'mobile', allowMobile: false }));
  assert.equal(r.ok, false);
  assert.match(r.blocked, /مستني الواي فاي/);
  assert.match(r.lines.join('\n'), /مش هبدأ على بياناتك/);
});

test('لحد ١٠٠ ميجا على الداتا: ينزل عادي', () => {
  const small = base.tiers.map((t) => Object.assign({}, t, { bytes: 40 * 1024 * 1024 }));
  const r = plan(Object.assign({}, base, { tiers: small, netKind: 'mobile', allowMobile: false }));
  assert.equal(r.ok, true);
  assert.match(r.lines.join('\n'), /بيانات الموبايل/);
});

test('الواي فاي بيمرّر أي حجم', () => {
  const r = plan(Object.assign({}, base, { netKind: 'wifi', allowMobile: false }));
  assert.equal(r.ok, true);
  assert.match(r.lines.join('\n'), /الواي فاي/);
});

test('نوع الشبكة مش معروف: ماننزّلش', () => {
  const r = plan(Object.assign({}, base, { netKind: 'unknown' }));
  assert.equal(r.ok, false);
  assert.match(r.blocked, /مش عارف/);
});

test('مفيش شبكة: بيقول مفيش شبكة', () => {
  const r = plan(Object.assign({}, base, { netKind: 'none' }));
  assert.equal(r.ok, false);
  assert.match(r.blocked, /مفيش شبكة/);
});

test('الموديل نازل خلاص: مفيش تنزيل تاني', () => {
  const t = base.tiers.map((x) => Object.assign({}, x, { installed: x.tier === 'big' }));
  const r = plan(Object.assign({}, base, { tiers: t, netKind: 'wifi' }));
  assert.equal(r.ok, true);
  assert.match(r.lines.join('\n'), /نازل خلاص/);
});

test('مفيش موديل داخل في الجهاز: بيقول كده بدل ما ينزّل حاجة هتفشل', () => {
  const t = base.tiers.map((x) => Object.assign({}, x, { ramFits: false }));
  const r = plan(Object.assign({}, base, { tiers: t, netKind: 'wifi' }));
  assert.equal(r.ok, false);
  assert.match(r.blocked, /مفيش موديل ينفع/);
});

test('الأمر موصول في nvModelCmd وبيبدأ التنزيل بس لما يكون مسموح', () => {
  const i = html.indexOf('function nvModelCmd(');
  const body = html.slice(i, i + 1400);
  assert.match(body, /nvBestModelPlan\(/, 'الأمر مش موصول بالتخطيط');
  assert.match(body, /_bb\.download\(\)/, 'مفيش تنزيل لما يكون مسموح');
});

test('تحميل الموديل بيحصل قبل السؤال المحلي لما يكون منزّل ومش محمّل', () => {
  const i = html.indexOf('بحمّل الموديل…');
  assert.ok(i > 0, 'مفيش تحميل عند الطلب');
  const j = html.indexOf("offlineJob('ask',_lsys,text,localBudget())");
  assert.ok(i < j, 'التحميل لازم يكون قبل السؤال');
});
