/* السكربت الأساسي في الصفحة لازم يتقرأ (يتحلّل) فعلًا.
 *
 * السبب: من v36 كان فيه `return await phoneConnectFromChat()` جوه دالة مش async،
 * ودي خطأ صياغة بيوقف السكربت كله — يعني الصفحة ما بتفتحش أصلًا، وأي حاجة بتنزل بعدها
 * مش بتشتغل. التست ده بيمنع تكرارها.
 *
 *   node ai-agent/page-syntax.test.mjs
 */
import { readFileSync } from 'node:fs';
import { execFileSync } from 'node:child_process';
import { writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
let failed = 0;
const check = (c, m) => { if (c) { console.log('PASS: ' + m); } else { failed++; console.log('FAIL: ' + m); } };

/* نفس تقسيم المتصفح: السكربت من <script> لـ</script> */
const parts = page.split(/(<script[^>]*>|<\/script>)/);
const blocks = [];
let cur = null;
for (const p of parts) {
  if (p.startsWith('<script')) { cur = p.includes('src=') ? null : ''; }
  else if (p === '</script>') { if (cur !== null) { blocks.push(cur); } cur = null; }
  else if (cur !== null) { cur += p; }
}

const app = blocks.find(b => b.includes('async function send(source)'));
check(!!app, 'السكربت الأساسي موجود');
if (app) {
  const f = join(tmpdir(), 'nova-app-block.js');
  writeFileSync(f, app);
  let ok = true, err = '';
  try { execFileSync(process.execPath, ['--check', f], { stdio: 'pipe' }); }
  catch (e) { ok = false; err = String(e.stderr || e.message).split('\n').slice(0, 3).join(' | '); }
  check(ok, 'والسكربت الأساسي بيتحلّل من غير خطأ صياغة' + (ok ? '' : ' — ' + err));
}

/* وحاجات محددة كانت بتتكسر */
check(!/function novaX\([^)]*\)\{[\s\S]{0,9000}?return await /.test(page.slice(page.indexOf('function novaX('), page.indexOf('function novaX(') + 12000)),
  'مفيش await جوه novaX (دالة مش async)');

console.log(failed ? 'FAILURES: ' + failed : 'كل التستات نجحت');
process.exit(failed ? 1 : 0);
