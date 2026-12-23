/* اختبار tiny-voca بيعتمد على تنزيل. لو التنزيل فشل بسبب الشبكة أو 429، بيتخطى بصراحة —
 * مش بيفشّل البيلد. لكن 404 (رابط/إصدار اتشال) لازم يفضل يفشّل.
 * السبب: run 51337176601 وقع على 429 من Maven، والموديل نفسه كان سليم من الكاش.
 *
 *   node ai-agent/tiny-voca-skip.test.mjs
 */
import { readFileSync } from 'node:fs';
import { execFileSync } from 'node:child_process';
import { writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const sh = readFileSync(new URL('../qa/tiny-voca/run.sh', import.meta.url), 'utf8');
let failed = 0;
const check = (c, m) => { if (c) { console.log('PASS: ' + m); } else { failed++; console.log('FAIL: ' + m); } };

const fn = sh.slice(sh.indexOf('skip_or_fail() {'), sh.indexOf('\n}\n', sh.indexOf('skip_or_fail() {')) + 2);
const script = join(tmpdir(), 'skip-or-fail.sh');
writeFileSync(script, fn + '\nskip_or_fail "$1" "$2"\n');

/* مفيش شبكة / مضيف مش موجود => تخطي صريح وكود خروج 0 */
let out = '', code = 0;
try {
  out = execFileSync('bash', [script, 'onnxruntime', 'https://no-such-host-abcxyz.invalid/a.jar'], { encoding: 'utf8', stdio: 'pipe' });
} catch (e) { code = e.status; out = String(e.stdout || ''); }
check(code === 0, 'مفيش اتصال => مابيفشّلش البيلد');
check(/SKIP: .*could not be downloaded/.test(out), 'وبيقول SKIP صريح');
check(/not a pass/.test(out), 'وبيوضّح إن ده مش نجاح');

/* 404 لسه فشل حقيقي */
check(sh.includes('FAIL: could not fetch $what (HTTP $code)'), '404 بيرجع FAIL مش SKIP');
check(/case "\$code" in\n\s*429\|5\?\?\|000\)/.test(sh), 'التصنيف: 429 و5xx ومفيش اتصال بس');

/* والمسارين بيستخدموه */
check(sh.includes('|| skip_or_fail "onnxruntime"'), 'onnxruntime بيمر على التصنيف');
check(sh.includes('|| skip_or_fail "the model"'), 'والموديل كمان');

console.log(failed ? 'FAILURES: ' + failed : 'كل التستات نجحت');
process.exit(failed ? 1 : 0);
