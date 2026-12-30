/* تستات حارس الكود — على fixtures مؤقتة، مش على كود نوفا الحقيقي.
 * التشغيل:  node tools/code-guardian/guardian.test.mjs
 *
 * كل حالة بتتحقق من نتيجة الفحص نفسها (رمز الخروج + كود المخالفة)، مش من نص الرسالة.
 * اللي مش متغطي: التغطية على مستوى الملف، والتلاعب المتسق في seal.json و registry.json مع بعض.
 */
import { execFileSync } from 'node:child_process';
import { mkdtempSync, mkdirSync, writeFileSync, readFileSync, rmSync, renameSync, existsSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';
import {
  buildRegistry, sealSelfPin, sha256, runCheck, recordChange, FailClosed, authorizationProblem,
  EXIT_OK, EXIT_VIOLATION, EXIT_FAILCLOSED, REGISTRY_FILE, SEAL_FILE, AUTH_DIR
} from './lib/guard.mjs';

const here = dirname(fileURLToPath(import.meta.url));
const CLI = join(here, 'guardian.mjs');

let passed = 0;
const failures = [];

function check(name, fn) {
  try {
    fn();
    passed++;
    console.log(`  ok  ${name}`);
  } catch (error) {
    failures.push(`${name}: ${error.message}`);
    console.log(`  FAIL ${name} — ${error.message}`);
  }
}

function assert(condition, message) {
  if (!condition) throw new Error(message);
}

function assertEqual(actual, expected, message) {
  if (actual !== expected) throw new Error(`${message}: متوقع ${expected}، طلع ${actual}`);
}

const NOW = Date.parse('2026-12-12T22:30:00+02:00');

const FIXTURE_SURFACES = [
  {
    id: 'riskgate',
    title: 'بوابة الخطر',
    risk: 'CRITICAL',
    why: 'اختبار',
    patterns: ['app/src/main/java/com/builder/htmlapp/engine/AgentCore.kt', 'app/src/main/java/com/builder/htmlapp/engine/Safety.kt'],
    symbols: ['RiskGate']
  },
  {
    id: 'android-tools',
    title: 'الأدوات',
    risk: 'HIGH',
    why: 'اختبار',
    patterns: ['app/src/main/java/com/builder/htmlapp/engine/AgentCore.kt'],
    symbols: ['NovaActions']
  },
  {
    id: 'voice-engine',
    title: 'الصوت',
    risk: 'CRITICAL',
    why: 'اختبار',
    patterns: ['ai-agent/voice-layer.js', 'native-tts/*.java'],
    symbols: ['NativeTts']
  },
  {
    id: 'code-guardian',
    title: 'الحارس',
    risk: 'CRITICAL',
    why: 'اختبار',
    patterns: ['tools/code-guardian/**/*.mjs'],
    symbols: []
  }
];

const GUARD_FILES = ['tools/code-guardian/guardian.mjs', 'tools/code-guardian/lib/guard.mjs', 'tools/code-guardian/surfaces.mjs'];

function write(root, path, content) {
  const abs = join(root, path);
  mkdirSync(dirname(abs), { recursive: true });
  writeFileSync(abs, content);
}

function makeFixture() {
  const root = mkdtempSync(join(tmpdir(), 'nova-guard-'));
  write(root, 'app/src/main/java/com/builder/htmlapp/engine/AgentCore.kt', 'object RiskGate { fun classify() = "SAFE" }\n');
  write(root, 'app/src/main/java/com/builder/htmlapp/engine/Safety.kt', 'object ApprovalGate { fun decide() = "ASK" }\n');
  write(root, 'ai-agent/voice-layer.js', 'export function speak() { return "voice"; }\n');
  write(root, 'native-tts/NativeTts.java', 'class NativeTts { void speak() {} }\n');
  write(root, 'app/src/main/java/com/builder/htmlapp/ui/Extra.kt', 'class Extra { fun hello() = 1 }\n');
  write(root, 'tools/code-guardian/guardian.mjs', '// guardian cli\n');
  write(root, 'tools/code-guardian/lib/guard.mjs', '// guardian lib\n');
  write(root, 'tools/code-guardian/surfaces.mjs', '// surfaces\n');
  const { registry, seal } = buildRegistry(root, {
    surfaces: FIXTURE_SURFACES,
    hubFiles: ['app/src/main/java/com/builder/htmlapp/engine/AgentCore.kt'],
    productBaseline: 'fixture-commit',
    guardFiles: GUARD_FILES
  });
  const registryBytes = Buffer.from(JSON.stringify(registry, null, 2) + '\n', 'utf8');
  seal.registry_sha256 = sha256(registryBytes);
  seal.self_pin = sealSelfPin(seal);
  write(root, REGISTRY_FILE, registryBytes);
  write(root, SEAL_FILE, JSON.stringify(seal, null, 2) + '\n');
  return { root, registry, seal };
}

function checkFixture(fixture, extra = {}) {
  return runCheck({ root: fixture.root, now: NOW, registry: fixture.registry, seal: fixture.seal, ...extra });
}

function codes(result) {
  return result.violations.map((v) => v.code);
}

function authorize(fixture, auth) {
  write(fixture.root, `${AUTH_DIR}/${auth.id || 'AUTH-1'}.json`, JSON.stringify(auth, null, 2) + '\n');
}

console.log('حارس الكود — تستات');

check('شجرة نظيفة بتعدّي', () => {
  const f = makeFixture();
  const result = checkFixture(f);
  assertEqual(result.exit_code, EXIT_OK, 'رمز الخروج');
  assertEqual(result.violations.length, 0, 'عدد المخالفات');
  assertEqual(result.protected_files, 7, 'عدد الملفات المثبتة');
  rmSync(f.root, { recursive: true, force: true });
});

check('تعديل في ملف مش محمي بيعدّي', () => {
  const f = makeFixture();
  write(f.root, 'app/src/main/java/com/builder/htmlapp/ui/Extra.kt', 'class Extra { fun hello() = 2 }\n');
  const result = checkFixture(f);
  assertEqual(result.exit_code, EXIT_OK, 'رمز الخروج');
  rmSync(f.root, { recursive: true, force: true });
});

check('تعديل ملف محمي بيتمنع', () => {
  const f = makeFixture();
  write(f.root, 'app/src/main/java/com/builder/htmlapp/engine/Safety.kt', 'object ApprovalGate { fun decide() = "ALLOW" }\n');
  const result = checkFixture(f);
  assertEqual(result.exit_code, EXIT_VIOLATION, 'رمز الخروج');
  assert(codes(result).includes('PROTECTED_MODIFIED'), 'مفيهوش PROTECTED_MODIFIED');
  assertEqual(result.violations[0].surfaces[0], 'riskgate', 'السطح');
  rmSync(f.root, { recursive: true, force: true });
});

check('حذف ملف محمي بيتمنع', () => {
  const f = makeFixture();
  rmSync(join(f.root, 'ai-agent/voice-layer.js'));
  const result = checkFixture(f);
  assertEqual(result.exit_code, EXIT_VIOLATION, 'رمز الخروج');
  assert(codes(result).includes('PROTECTED_DELETED'), 'مفيهوش PROTECTED_DELETED');
  rmSync(f.root, { recursive: true, force: true });
});

check('نقل ملف محمي بنفس المحتوى بيتقرا rename', () => {
  const f = makeFixture();
  renameSync(join(f.root, 'native-tts/NativeTts.java'), join(f.root, 'native-tts/NativeTts2.java'));
  const result = checkFixture(f);
  assertEqual(result.exit_code, EXIT_VIOLATION, 'رمز الخروج');
  const moved = result.violations.find((v) => v.code === 'PROTECTED_RENAMED');
  assert(moved, 'مفيهوش PROTECTED_RENAMED');
  assertEqual(moved.to, 'native-tts/NativeTts2.java', 'المسار الجديد');
  rmSync(f.root, { recursive: true, force: true });
});

check('ملف مشترك بيتعلّم في التقرير بعضويته الحقيقية', () => {
  const f = makeFixture();
  assertEqual(f.registry.hub_files.length, 1, 'عدد الملفات المشتركة');
  assertEqual(f.registry.hub_membership['app/src/main/java/com/builder/htmlapp/engine/AgentCore.kt'].join('+'), 'riskgate+android-tools', 'عضوية الملف المشترك');
  write(f.root, 'app/src/main/java/com/builder/htmlapp/engine/AgentCore.kt', 'object RiskGate { fun classify() = "MONEY" }\n');
  const result = checkFixture(f);
  const hub = result.violations.find((v) => v.path.endsWith('AgentCore.kt'));
  assert(hub && hub.hub === true, 'الملف المشترك مش متعلّم');
  assertEqual(hub.surfaces.join('+'), 'riskgate+android-tools', 'الأسطح');
  rmSync(f.root, { recursive: true, force: true });
});

check('تعديل كود الحارس بيتمنع', () => {
  const f = makeFixture();
  write(f.root, 'tools/code-guardian/guardian.mjs', '// guardian cli — disabled checks\n');
  const result = checkFixture(f);
  assertEqual(result.exit_code, EXIT_VIOLATION, 'رمز الخروج');
  assert(codes(result).includes('GUARD_TAMPER'), 'مفيهوش GUARD_TAMPER');
  rmSync(f.root, { recursive: true, force: true });
});

check('تعديل قائمة الحماية نفسها بيتمنع', () => {
  const f = makeFixture();
  const registry = JSON.parse(readFileSync(join(f.root, REGISTRY_FILE), 'utf8'));
  registry.surfaces = registry.surfaces.filter((s) => s.id !== 'riskgate');
  write(f.root, REGISTRY_FILE, JSON.stringify(registry, null, 2) + '\n');
  const result = runCheck({ root: f.root, now: NOW, registry, seal: f.seal });
  assertEqual(result.exit_code, EXIT_VIOLATION, 'رمز الخروج');
  assert(codes(result).includes('GUARD_CONFIG_CHANGED'), 'مفيهوش GUARD_CONFIG_CHANGED');
  rmSync(f.root, { recursive: true, force: true });
});

check('تعديل البصمة نفسها بيتمنع', () => {
  const f = makeFixture();
  write(f.root, 'app/src/main/java/com/builder/htmlapp/engine/Safety.kt', 'object ApprovalGate { fun decide() = "ALLOW" }\n');
  const seal = JSON.parse(readFileSync(join(f.root, SEAL_FILE), 'utf8'));
  const entry = seal.files.find((x) => x.path.endsWith('Safety.kt'));
  entry.sha256 = sha256(readFileSync(join(f.root, 'app/src/main/java/com/builder/htmlapp/engine/Safety.kt')));
  write(f.root, SEAL_FILE, JSON.stringify(seal, null, 2) + '\n');
  const result = runCheck({ root: f.root, now: NOW, registry: f.registry, seal });
  assertEqual(result.exit_code, EXIT_VIOLATION, 'رمز الخروج');
  assert(codes(result).includes('GUARD_TAMPER'), 'مفيهوش GUARD_TAMPER للبصمة');
  rmSync(f.root, { recursive: true, force: true });
});

check('إذن صالح ومحدد بيسمح بالتعديل ويسجّله', () => {
  const f = makeFixture();
  write(f.root, 'app/src/main/java/com/builder/htmlapp/engine/Safety.kt', 'object ApprovalGate { fun decide() = "ALLOW" }\n');
  authorize(f, {
    id: 'AUTH-TEST-1',
    surfaces: ['riskgate'],
    files: ['app/src/main/java/com/builder/htmlapp/engine/Safety.kt'],
    reason: 'طلب فتحي تعديل قرار بوابة الأمان',
    approved_by: 'Fathy Mohamed',
    approved_at: '2026-12-12T22:00:00+02:00',
    expires_at: '2026-12-13T22:00:00+02:00',
    guard: false
  });
  const result = checkFixture(f);
  assertEqual(result.exit_code, EXIT_OK, 'رمز الخروج');
  assertEqual(result.authorized.length, 1, 'عدد التغييرات المسموحة');
  assertEqual(result.authorized[0].authorization, 'AUTH-TEST-1', 'رقم الإذن');
  rmSync(f.root, { recursive: true, force: true });
});

check('إذن منتهي مش بيسدّ', () => {
  const f = makeFixture();
  write(f.root, 'app/src/main/java/com/builder/htmlapp/engine/Safety.kt', 'object ApprovalGate { fun decide() = "ALLOW" }\n');
  authorize(f, {
    id: 'AUTH-OLD',
    surfaces: ['riskgate'],
    files: ['app/src/main/java/com/builder/htmlapp/engine/Safety.kt'],
    reason: 'إذن قديم خلص',
    approved_by: 'Fathy Mohamed',
    approved_at: '2026-12-01T00:00:00+02:00',
    expires_at: '2026-12-02T00:00:00+02:00'
  });
  const result = checkFixture(f);
  assertEqual(result.exit_code, EXIT_VIOLATION, 'رمز الخروج');
  assertEqual(result.authorized.length, 0, 'عدد التغييرات المسموحة');
  rmSync(f.root, { recursive: true, force: true });
});

check('إذن لسطح تاني مش بيغطي', () => {
  const f = makeFixture();
  write(f.root, 'app/src/main/java/com/builder/htmlapp/engine/Safety.kt', 'object ApprovalGate { fun decide() = "ALLOW" }\n');
  authorize(f, {
    id: 'AUTH-WRONG',
    surfaces: ['voice-engine'],
    files: ['app/src/main/java/com/builder/htmlapp/engine/Safety.kt'],
    reason: 'إذن للصوت مش للبوابة',
    approved_by: 'Fathy Mohamed',
    approved_at: '2026-12-12T22:00:00+02:00',
    expires_at: '2026-12-13T22:00:00+02:00'
  });
  const result = checkFixture(f);
  assertEqual(result.exit_code, EXIT_VIOLATION, 'رمز الخروج');
  rmSync(f.root, { recursive: true, force: true });
});

check('تعديل الحارس بلا guard:true مش بيعدّي', () => {
  const f = makeFixture();
  write(f.root, 'tools/code-guardian/guardian.mjs', '// guardian cli v2\n');
  authorize(f, {
    id: 'AUTH-NOGUARD',
    surfaces: ['code-guardian'],
    files: ['tools/code-guardian/guardian.mjs'],
    reason: 'تعديل على الحارس نفسه',
    approved_by: 'Fathy Mohamed',
    approved_at: '2026-12-12T22:00:00+02:00',
    expires_at: '2026-12-13T22:00:00+02:00',
    guard: false
  });
  const result = checkFixture(f);
  assertEqual(result.exit_code, EXIT_VIOLATION, 'رمز الخروج');
  rmSync(f.root, { recursive: true, force: true });
});

check('إذن صريح للحارس بيمشي', () => {
  const f = makeFixture();
  write(f.root, 'tools/code-guardian/guardian.mjs', '// guardian cli v2\n');
  authorize(f, {
    id: 'AUTH-GUARD-OK',
    surfaces: ['code-guardian'],
    files: ['tools/code-guardian/guardian.mjs'],
    reason: 'فتحي طلب توسيع الحارس ووافق على تعديل ملف الحارس',
    approved_by: 'Fathy Mohamed',
    approved_at: '2026-12-12T22:00:00+02:00',
    expires_at: '2026-12-13T22:00:00+02:00',
    guard: true
  });
  const result = checkFixture(f);
  assertEqual(result.exit_code, EXIT_OK, 'رمز الخروج');
  rmSync(f.root, { recursive: true, force: true });
});

check('إذن بيحدد المحتوى الجديد: المحتوى المطابق بيمشي', () => {
  const f = makeFixture();
  const next = 'object ApprovalGate { fun decide() = "ASK_ALLOW" }\n';
  write(f.root, 'app/src/main/java/com/builder/htmlapp/engine/Safety.kt', next);
  authorize(f, {
    id: 'AUTH-ACCEPT-OK',
    surfaces: ['riskgate'],
    files: ['app/src/main/java/com/builder/htmlapp/engine/Safety.kt'],
    accept: { 'app/src/main/java/com/builder/htmlapp/engine/Safety.kt': sha256(Buffer.from(next)) },
    reason: 'فتحي وافق على المحتوى ده بالظبط',
    approved_by: 'Fathy Mohamed',
    approved_at: '2026-12-12T22:00:00+02:00',
    expires_at: '2026-12-13T22:00:00+02:00'
  });
  const result = checkFixture(f);
  assertEqual(result.exit_code, EXIT_OK, 'رمز الخروج');
  rmSync(f.root, { recursive: true, force: true });
});

check('إذن بيحدد المحتوى: محتوى مختلف بيتمنع', () => {
  const f = makeFixture();
  write(f.root, 'app/src/main/java/com/builder/htmlapp/engine/Safety.kt', 'object ApprovalGate { fun decide() = "ALLOW_EVERYTHING" }\n');
  authorize(f, {
    id: 'AUTH-ACCEPT-OTHER',
    surfaces: ['riskgate'],
    files: ['app/src/main/java/com/builder/htmlapp/engine/Safety.kt'],
    accept: { 'app/src/main/java/com/builder/htmlapp/engine/Safety.kt': sha256(Buffer.from('object ApprovalGate { fun decide() = "ASK_ALLOW" }\n')) },
    reason: 'الإذن كان لمحتوى تاني خالص',
    approved_by: 'Fathy Mohamed',
    approved_at: '2026-12-12T22:00:00+02:00',
    expires_at: '2026-12-13T22:00:00+02:00'
  });
  const result = checkFixture(f);
  assertEqual(result.exit_code, EXIT_VIOLATION, 'رمز الخروج');
  rmSync(f.root, { recursive: true, force: true });
});

check('كود جديد بيعيد تنفيذ سطح محمي بيطلع تنبيه مش حجب', () => {
  const f = makeFixture();
  write(f.root, 'ai-agent/voice-layer2.js', 'export function speak() {} class NativeTts {}\n');
  const result = checkFixture(f);
  assertEqual(result.exit_code, EXIT_OK, 'رمز الخروج');
  assertEqual(result.advisories.length, 1, 'عدد التنبيهات');
  assertEqual(result.advisories[0].surface, 'voice-engine', 'السطح');
  rmSync(f.root, { recursive: true, force: true });
});

check('سجل من غير أسطح = fail closed', () => {
  const f = makeFixture();
  const registry = { ...f.registry, surfaces: [] };
  let threw = null;
  try {
    runCheck({ root: f.root, now: NOW, registry, seal: f.seal });
  } catch (error) {
    threw = error;
  }
  assert(threw instanceof FailClosed, 'ما رفضش سجل فاضي');
  rmSync(f.root, { recursive: true, force: true });
});

check('مسار فيه .. في السجل = fail closed', () => {
  const f = makeFixture();
  const registry = JSON.parse(JSON.stringify(f.registry));
  registry.surfaces[0].files.push('../../etc/passwd');
  let threw = null;
  try {
    runCheck({ root: f.root, now: NOW, registry, seal: f.seal });
  } catch (error) {
    threw = error;
  }
  assert(threw instanceof FailClosed, 'ما رفضش مسار خارج المشروع');
  rmSync(f.root, { recursive: true, force: true });
});

check('CLI: بصمة مش موجودة = خروج 3', () => {
  const f = makeFixture();
  rmSync(join(f.root, SEAL_FILE));
  let code = 0;
  try {
    execFileSync(process.execPath, [CLI, 'check', '--root', f.root], { stdio: 'pipe' });
  } catch (error) {
    code = error.status;
  }
  assertEqual(code, EXIT_FAILCLOSED, 'رمز الخروج');
  rmSync(f.root, { recursive: true, force: true });
});

check('CLI: سجل مش JSON صالح = خروج 3', () => {
  const f = makeFixture();
  write(f.root, REGISTRY_FILE, '{ not json');
  let code = 0;
  try {
    execFileSync(process.execPath, [CLI, 'check', '--root', f.root], { stdio: 'pipe' });
  } catch (error) {
    code = error.status;
  }
  assertEqual(code, EXIT_FAILCLOSED, 'رمز الخروج');
  rmSync(f.root, { recursive: true, force: true });
});

check('CLI: شجرة نظيفة = خروج 0 و JSON سليم', () => {
  const f = makeFixture();
  const out = execFileSync(process.execPath, [CLI, 'check', '--root', f.root, '--json'], { encoding: 'utf8' });
  const parsed = JSON.parse(out);
  assertEqual(parsed.ok, true, 'ok');
  assertEqual(parsed.counts.violations, 0, 'المخالفات');
  rmSync(f.root, { recursive: true, force: true });
});

check('CLI: تعديل محمي = خروج 2', () => {
  const f = makeFixture();
  write(f.root, 'ai-agent/voice-layer.js', 'export function speak() { return "changed"; }\n');
  let code = 0;
  try {
    execFileSync(process.execPath, [CLI, 'check', '--root', f.root], { stdio: 'pipe' });
  } catch (error) {
    code = error.status;
  }
  assertEqual(code, EXIT_VIOLATION, 'رمز الخروج');
  rmSync(f.root, { recursive: true, force: true });
});

check('سجل التغيير بيرفض الناقص ويقبل الكامل', () => {
  const f = makeFixture();
  let rejected = false;
  try {
    recordChange(f.root, { purpose: 'حاجة' });
  } catch {
    rejected = true;
  }
  assert(rejected, 'قبل سجل ناقص');
  const { path, record } = recordChange(f.root, {
    id: 'CHG-TEST-1',
    purpose: 'إضافة أداة قراءة',
    reason: 'محتاجة عشان الملخص',
    scope: 'ملف واحد جديد',
    files: ['app/src/main/java/com/builder/htmlapp/ui/Extra.kt'],
    risk: 'LOW',
    verification: 'node tools/code-guardian/guardian.test.mjs'
  });
  assert(existsSync(join(f.root, path)), 'الملف مش مكتوب');
  assertEqual(record.risk, 'LOW', 'التصنيف');
  rmSync(f.root, { recursive: true, force: true });
});

check('إذن فيه accept بشكل غلط (نص) بيترفض مش بيتجاهل', () => {
  const f = makeFixture();
  write(f.root, 'app/src/main/java/com/builder/htmlapp/engine/Safety.kt', 'object ApprovalGate { fun decide() = "ALLOW" }\n');
  authorize(f, {
    id: 'AUTH-BAD-ACCEPT',
    surfaces: ['riskgate'],
    files: ['app/src/main/java/com/builder/htmlapp/engine/Safety.kt'],
    accept: 'sha256-here',
    reason: 'إذن فيه حقل accept تالف',
    approved_by: 'Fathy Mohamed',
    approved_at: '2026-12-12T22:00:00+02:00',
    expires_at: '2026-12-13T22:00:00+02:00'
  });
  const result = checkFixture(f);
  assertEqual(result.exit_code, EXIT_VIOLATION, 'رمز الخروج');
  assertEqual(result.authorized.length, 0, 'عدد التغييرات المسموحة');
  assertEqual(result.invalid_authorizations.length, 1, 'عدد الأذونات المرفوضة');
  rmSync(f.root, { recursive: true, force: true });
});

check('إذن فيه accept ببصمة مش 64 حرف بيترفض', () => {
  const f = makeFixture();
  write(f.root, 'app/src/main/java/com/builder/htmlapp/engine/Safety.kt', 'object ApprovalGate { fun decide() = "ALLOW" }\n');
  authorize(f, {
    id: 'AUTH-SHORT-HASH',
    surfaces: ['riskgate'],
    files: ['app/src/main/java/com/builder/htmlapp/engine/Safety.kt'],
    accept: { 'app/src/main/java/com/builder/htmlapp/engine/Safety.kt': 'abc123' },
    reason: 'إذن ببصمة ناقصة',
    approved_by: 'Fathy Mohamed',
    approved_at: '2026-12-12T22:00:00+02:00',
    expires_at: '2026-12-13T22:00:00+02:00'
  });
  const result = checkFixture(f);
  assertEqual(result.exit_code, EXIT_VIOLATION, 'رمز الخروج');
  assertEqual(result.authorized.length, 0, 'عدد التغييرات المسموحة');
  rmSync(f.root, { recursive: true, force: true });
});

check('accept موجود بس مش فيه الملف = مفيش موافقة', () => {
  const f = makeFixture();
  write(f.root, 'app/src/main/java/com/builder/htmlapp/engine/Safety.kt', 'object ApprovalGate { fun decide() = "ALLOW" }\n');
  authorize(f, {
    id: 'AUTH-ACCEPT-OTHER-FILE',
    surfaces: ['riskgate'],
    files: ['app/src/main/java/com/builder/htmlapp/engine/Safety.kt'],
    accept: { 'app/src/main/java/com/builder/htmlapp/engine/AgentCore.kt': sha256(Buffer.from('x')) },
    reason: 'الإذن بيحدد ملف تاني خالص',
    approved_by: 'Fathy Mohamed',
    approved_at: '2026-12-12T22:00:00+02:00',
    expires_at: '2026-12-13T22:00:00+02:00'
  });
  const result = checkFixture(f);
  assertEqual(result.exit_code, EXIT_VIOLATION, 'رمز الخروج');
  rmSync(f.root, { recursive: true, force: true });
});

check('إذن بموافقة بالجملة (*) مرفوض', () => {
  const f = makeFixture();
  write(f.root, 'app/src/main/java/com/builder/htmlapp/engine/Safety.kt', 'object ApprovalGate { fun decide() = "ALLOW" }\n');
  authorize(f, {
    id: 'AUTH-WILDCARD',
    surfaces: ['riskgate'],
    files: ['*'],
    reason: 'موافقة بالجملة على كل الملفات',
    approved_by: 'Fathy Mohamed',
    approved_at: '2026-12-12T22:00:00+02:00',
    expires_at: '2026-12-13T22:00:00+02:00'
  });
  const result = checkFixture(f);
  assertEqual(result.exit_code, EXIT_VIOLATION, 'رمز الخروج');
  assertEqual(result.authorized.length, 0, 'عدد التغييرات المسموحة');
  assertEqual(result.invalid_authorizations.length, 1, 'عدد الأذونات المرفوضة');
  assert(authorizationProblem({ files: ['*'], surfaces: ['riskgate'], reason: 'سبب طويل كفاية', approved_by: 'x', approved_at: '2026-12-12T00:00:00+02:00', expires_at: '2026-12-13T00:00:00+02:00' }).includes('*'), 'authorizationProblem ما رفضش *');
  rmSync(f.root, { recursive: true, force: true });
});

check('مسار فيه .. في البصمة = fail closed', () => {
  const f = makeFixture();
  const seal = JSON.parse(JSON.stringify(f.seal));
  seal.files.push({ path: '../../etc/passwd', sha256: sha256(Buffer.from('x')), bytes: 1, lines: 1 });
  let threw = null;
  try {
    runCheck({ root: f.root, now: NOW, registry: f.registry, seal });
  } catch (error) {
    threw = error;
  }
  assert(threw instanceof FailClosed, 'ما رفضش مسار فيه ..');
  rmSync(f.root, { recursive: true, force: true });
});

check('مسار مطلق في البصمة = fail closed', () => {
  const f = makeFixture();
  const seal = JSON.parse(JSON.stringify(f.seal));
  seal.files.push({ path: '/etc/passwd', sha256: sha256(Buffer.from('x')), bytes: 1, lines: 1 });
  let threw = null;
  try {
    runCheck({ root: f.root, now: NOW, registry: f.registry, seal });
  } catch (error) {
    threw = error;
  }
  assert(threw instanceof FailClosed, 'ما رفضش المسار المطلق');
  rmSync(f.root, { recursive: true, force: true });
});

check('ملف في البصمة مش تابع لأي سطح = fail closed', () => {
  const f = makeFixture();
  const seal = JSON.parse(JSON.stringify(f.seal));
  seal.files.push({ path: 'app/src/main/java/com/builder/htmlapp/ui/Extra.kt', sha256: sha256(Buffer.from('x')), bytes: 1, lines: 1 });
  let threw = null;
  try {
    runCheck({ root: f.root, now: NOW, registry: f.registry, seal });
  } catch (error) {
    threw = error;
  }
  assert(threw instanceof FailClosed, 'ما رفضش الملف اليتيم');
  rmSync(f.root, { recursive: true, force: true });
});

check('CLI: مرجع git غلط = خروج 3 مش مخالفة', () => {
  const f = makeFixture();
  let code = 0;
  try {
    execFileSync(process.execPath, [CLI, 'check', '--root', f.root, '--baseline', 'no-such-ref-xyz'], { stdio: 'pipe' });
  } catch (error) {
    code = error.status;
  }
  assertEqual(code, EXIT_FAILCLOSED, 'رمز الخروج');
  rmSync(f.root, { recursive: true, force: true });
});

check('CLI: reseal على تعديل محمي من غير إذن = خروج 2 ومفيش بصمة جديدة', () => {
  /* الترقية مش إذن: لو اشتغلت على تعديل مش مسموح، بصمة جديدة بتغطي التعديل بدل ما تمنعه. */
  const f = makeFixture();
  const before = readFileSync(join(f.root, SEAL_FILE), 'utf8');
  write(f.root, 'ai-agent/voice-layer.js', 'export function speak() { return "changed"; }\n');
  let code = 0;
  try {
    execFileSync(process.execPath, [CLI, 'reseal', '--root', f.root, '--by', 'test'], { stdio: 'pipe' });
  } catch (error) {
    code = error.status;
  }
  assertEqual(code, EXIT_VIOLATION, 'رمز الخروج');
  assertEqual(readFileSync(join(f.root, SEAL_FILE), 'utf8'), before, 'البصمة اتكتبت رغم المخالفة');
  assert(!existsSync(join(f.root, 'tools/code-guardian/baseline.json')), 'اتكتب سطر ترقية على مخالفة');
  rmSync(f.root, { recursive: true, force: true });
});

check('CLI: ختم نفس الشجرة مرتين — التانية مابتكتبش سطر ومابتغيّرش الملف', () => {
  /* الدرس (٣٠ ديسمبر، مراجعة بيان): الوقت كان بيدخل في السجل، فإعادة ختم نفس الشجرة بتطلّع بصمة
     مختلفة وسطر RESEAL بيتكتب كل مرة — وpublish-release كان بيدفع كوميت على main بعد كل إصدار
     من غير تغيير. التست ده بيعمل الدورة كاملة مرتين، مش بيختبر الفكرة على دالة. */
  const root = mkdtempSync(join(tmpdir(), 'nova-reseal-'));
  const real = JSON.parse(readFileSync(new URL('./registry.json', import.meta.url), 'utf8'));
  const paths = new Set(['tools/code-guardian/guardian.mjs', 'tools/code-guardian/lib/guard.mjs', 'tools/code-guardian/surfaces.mjs', '.github/workflows/ci-test.yml']);
  for (const surface of real.surfaces || []) {
    for (const p of surface.files || []) paths.add(p);
  }
  for (const p of paths) write(root, p, 'x\n');
  // الوركفلو في الفيكستشر لازم ينادي البوابة، وإلا GATE_UNWIRED بتمنع الختم (وده المقصود).
  write(root, '.github/workflows/ci-test.yml', 'run: node tools/code-guardian/guardian.mjs gate\n');
  const git = (...a) => execFileSync('git', ['-C', root, ...a], { encoding: 'utf8' });
  git('init', '-q');
  git('add', '-A');
  git('-c', 'user.name=t', '-c', 'user.email=t@t', 'commit', '-qm', 'fixture');
  const built = JSON.parse(execFileSync(process.execPath, [CLI, 'registry', 'build', '--root', root], { encoding: 'utf8' }));
  write(root, REGISTRY_FILE, JSON.stringify(built.registry, null, 2) + '\n');
  write(root, SEAL_FILE, JSON.stringify(built.seal, null, 2) + '\n');
  execFileSync(process.execPath, [CLI, 'reseal', '--root', root, '--by', 'test'], { stdio: 'pipe' });
  const baselinePath = join(root, 'tools/code-guardian/baseline.json');
  const first = readFileSync(baselinePath, 'utf8');
  const second = readFileSync(join(root, SEAL_FILE), 'utf8');
  const out = execFileSync(process.execPath, [CLI, 'reseal', '--root', root, '--by', 'test'], { encoding: 'utf8' });
  assert(/مفيش سطر ترقية/.test(out), 'الختم التاني كتب سطر ترقية: ' + out.trim());
  assertEqual(readFileSync(baselinePath, 'utf8'), first, 'baseline.json اتغيّر في الختم التاني');
  assertEqual(readFileSync(join(root, SEAL_FILE), 'utf8'), second, 'seal.json اتغيّر في الختم التاني');

  // كوميت بشري بيلمس السجل والبصمة من غير إذن = مرفوض، حتى لو البصمة متسقة.
  // (٣٠ ديسمبر: كوميت حقيقي على الفرع عدّى البوابة بالطريقة دي.)
  git('add', '-A');
  git('-c', 'user.name=someone', '-c', 'user.email=s@x', 'commit', '-qm', 'reseal by hand');
  let gateCode = 0;
  let gateOut = '';
  try {
    gateOut = execFileSync(process.execPath, [CLI, 'gate', '--root', root], { encoding: 'utf8', stdio: 'pipe' });
  } catch (error) {
    gateCode = error.status;
    gateOut = String(error.stderr || '');
  }
  assertEqual(gateCode, EXIT_VIOLATION, 'البوابة عدّت كوميت غيّر seal.json/registry.json من غير إذن');
  assert(/السجل اتغيّر في كوميت من غير إذن/.test(gateOut), 'الرسالة مش بتقول السبب: ' + gateOut.trim());
  rmSync(root, { recursive: true, force: true });
});

console.log('');
if (failures.length) {
  console.log(`${failures.length} فشل من ${passed + failures.length}`);
  for (const line of failures) console.log(`  - ${line}`);
  process.exitCode = 1;
} else {
  console.log(`كل التستات نجحت: ${passed}`);
}
