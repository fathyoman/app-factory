#!/usr/bin/env node
/* حارس الكود — واجهة الأوامر.
 *
 *   node tools/code-guardian/guardian.mjs check           فحص الشغل الحالي
 *   node tools/code-guardian/guardian.mjs check --json    نفس الفحص بصيغة للبرامج
 *   node tools/code-guardian/guardian.mjs gate            بوابة CI: الجديدة بس هي اللي بتفشل
 *   node tools/code-guardian/guardian.mjs status          ملخص سريع
 *   node tools/code-guardian/guardian.mjs record ...      يسجّل تغيير بسبب ونطاق ومخاطر
 *   node tools/code-guardian/guardian.mjs registry build  يبني السجل والبصمة من جديد
 *
 * رموز الخروج: 0 سليم، 2 فيه مخالفة، 3 مش قادر يفحص (مش «سليم»).
 */
import { execFileSync } from 'node:child_process';
import { readFileSync, writeFileSync, existsSync } from 'node:fs';
import { join, dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import {
  runCheck, loadJson, recordChange, buildRegistry, sealSelfPin, sha256, gate, fileEntry,
  isGuardPath, authorizationCovers, loadAuthorizations, artifactProblem, resealBaselineEntry, globToRegex,
  FailClosed, EXIT_FAILCLOSED, EXIT_VIOLATION, REGISTRY_FILE, SEAL_FILE, GUARDIAN_DIR
} from './lib/guard.mjs';
import { SURFACES } from './surfaces.mjs';

const here = dirname(fileURLToPath(import.meta.url));

function parseArgs(argv) {
  const args = { _: [] };
  for (let i = 0; i < argv.length; i++) {
    const token = argv[i];
    if (token.startsWith('--')) {
      const key = token.slice(2);
      const next = argv[i + 1];
      if (next === undefined || next.startsWith('--')) args[key] = true;
      else {
        args[key] = next;
        i++;
      }
    } else args._.push(token);
  }
  return args;
}

function findRoot(explicit) {
  if (explicit) return resolve(explicit);
  try {
    return execFileSync('git', ['rev-parse', '--show-toplevel'], { encoding: 'utf8' }).trim();
  } catch {
    return resolve(here, '../..');
  }
}

function gitShow(root, ref, path) {
  try {
    return execFileSync('git', ['-C', root, 'show', `${ref}:${path}`], { encoding: 'buffer', maxBuffer: 64 * 1024 * 1024 });
  } catch {
    return null;
  }
}

function guardSources(root) {
  return [
    `${GUARDIAN_DIR}/guardian.mjs`,
    `${GUARDIAN_DIR}/lib/guard.mjs`,
    `${GUARDIAN_DIR}/surfaces.mjs`
  ].filter((p) => existsSync(join(root, p)));
}

function commandCheck(args) {
  const root = findRoot(args.root);
  const registry = loadJson(root, REGISTRY_FILE);
  const seal = loadJson(root, SEAL_FILE);

  let strictGit = null;
  if (args.baseline && args.baseline !== true) {
    const ref = String(args.baseline);
    try {
      execFileSync('git', ['-C', root, 'rev-parse', '--verify', `${ref}^{commit}`], { stdio: 'pipe' });
    } catch {
      throw new FailClosed(`المرجع ${ref} مش موجود في git، فمش قادر أقارن بيه`);
    }
    const map = new Map();
    for (const file of [REGISTRY_FILE, SEAL_FILE]) {
      const buf = gitShow(root, ref, file);
      map.set(file, buf ? sha256(buf) : null);
    }
    map.ref = ref;
    strictGit = map;
  }

  const result = runCheck({ root, registry, seal, strictGit });
  if (args.json) {
    process.stdout.write(JSON.stringify(result, null, 2) + '\n');
  } else {
    printHuman(result);
  }
  return result.exit_code;
}

function printHuman(result) {
  const lines = [];
  lines.push(`حارس الكود — ${result.ok ? 'سليم' : 'فيه مخالفة'}`);
  lines.push(`أسطح: ${result.surfaces} · ملفات محمية: ${result.protected_files} · أساس المنتج: ${result.product_baseline || 'غير محدد'}`);
  if (result.violations.length) {
    lines.push('');
    lines.push(`مخالفات (${result.violations.length}):`);
    for (const v of result.violations) {
      const where = v.to ? `${v.path} → ${v.to}` : v.path;
      const surfaces = v.surfaces && v.surfaces.length ? ` [${v.surfaces.join(', ')}]` : '';
      const hub = v.hub ? ' (ملف مشترك)' : '';
      lines.push(`  ✗ ${v.code} ${where}${surfaces}${hub}`);
      lines.push(`     ${v.detail}`);
    }
  }
  if (result.authorized.length) {
    lines.push('');
    lines.push(`بتغييرات مسموحة بإذن (${result.authorized.length}):`);
    for (const a of result.authorized) lines.push(`  ✓ ${a.code} ${a.path} — إذن ${a.authorization}`);
  }
  if (result.advisories.length) {
    lines.push('');
    lines.push(`تنبيهات مش حاجبة (${result.advisories.length}):`);
    for (const a of result.advisories) lines.push(`  ! ${a.code} ${a.path} — ${a.detail}`);
  }
  if (result.invalid_authorizations && result.invalid_authorizations.length) {
    lines.push('');
    lines.push(`أذونات مرفوضة الشكل (${result.invalid_authorizations.length}) — مش بتفتح أي حاجة:`);
    for (const a of result.invalid_authorizations) lines.push(`  ✗ ${a.file} — ${a.problem}`);
  }
  if (!result.ok) {
    lines.push('');
    lines.push('الطريق المسموح: ترجّع الملف زي ما كان، أو تسجّل تغيير بإذن مكتوب في tools/code-guardian/authorizations/.');
  }
  lines.push('');
  lines.push('حدود الحارس:');
  for (const limit of result.limits) lines.push(`  - ${limit}`);
  process.stdout.write(lines.join('\n') + '\n');
}

function commandStatus(args) {
  const root = findRoot(args.root);
  const registry = loadJson(root, REGISTRY_FILE);
  const seal = loadJson(root, SEAL_FILE);
  const rows = registry.surfaces.map((s) => ({
    id: s.id,
    risk: s.risk,
    files: s.files.length,
    title: s.title
  }));
  const payload = {
    product_baseline: registry.product_baseline,
    guardian_version: registry.guardian_version,
    seal_self_pin: seal.self_pin.slice(0, 12),
    surfaces: rows,
    hub_files: registry.hub_files
  };
  if (args.json) process.stdout.write(JSON.stringify(payload, null, 2) + '\n');
  else {
    const lines = [`حارس الكود ${registry.guardian_version} — أساس ${registry.product_baseline || 'غير محدد'}`];
    for (const row of rows) lines.push(`  ${row.risk.padEnd(8)} ${row.id.padEnd(20)} ${String(row.files).padStart(3)} ملف  ${row.title}`);
    lines.push(`  ملفات مشتركة: ${registry.hub_files.length ? registry.hub_files.join(', ') : 'مفيش'}`);
    process.stdout.write(lines.join('\n') + '\n');
  }
  return 0;
}

/* ota/ مخرجات بناء، مش سطح كود: الحارس مابيحميهاش. الفحص ده هو اللي بيتأكد إن المانيفست
   بيشاور على حزمة موجودة، ببصمتها وحجمها، وإن الكوميت اللي كتبها كوميت بناء الحزمة نفسه
   (كاتبه الوركفلو). بيتشغّل في ci-test، فالتعديل بالإيد بيتقفل من مكانه الصح. */
function commandOtaCheck(args) {
  const root = findRoot(args.root);
  const problem = artifactProblem(root, 'ota/ota.json');
  if (problem) {
    process.stderr.write('FATAL: ' + problem + '\n');
    return EXIT_VIOLATION;
  }
  const o = loadJson(root, 'ota/ota.json');
  process.stdout.write('ota: ' + o.bundle.path + ' · ' + o.bundle.size + ' بايت · بصمة مطابقة · كوميت بناء\n');
  return 0;
}

function commandRecord(args) {
  const root = findRoot(args.root);
  const files = typeof args.files === 'string' ? args.files.split(',').map((f) => f.trim()).filter(Boolean) : [];
  const dependencies = typeof args.dependencies === 'string' ? args.dependencies.split(',').map((f) => f.trim()).filter(Boolean) : [];
  const { path, record } = recordChange(root, {
    id: typeof args.id === 'string' ? args.id : undefined,
    purpose: args.purpose,
    reason: args.reason,
    scope: args.scope,
    files,
    dependencies,
    risk: args.risk,
    verification: args.verification
  });
  process.stdout.write(`اتسجل التغيير: ${path}\n`);
  return 0;
}

function commandBuildRegistry(args) {
  const root = findRoot(args.root);
  const ref = typeof args.ref === 'string' ? args.ref : null;
  let baselineFiles = null;
  if (ref) {
    baselineFiles = new Map();
    for (const surface of SURFACES) {
      for (const pattern of surface.patterns) {
        if (pattern.includes('*')) continue;
        const buf = gitShow(root, ref, pattern);
        if (buf) baselineFiles.set(pattern, buf);
      }
    }
  }
  const { registry, seal } = buildRegistry(root, {
    surfaces: SURFACES,
    productBaseline: ref || 'working-tree',
    guardFiles: guardSources(root)
  });
  const registryBytes = Buffer.from(JSON.stringify(registry, null, 2) + '\n', 'utf8');
  seal.registry_sha256 = sha256(registryBytes);
  seal.self_pin = sealSelfPin(seal);
  process.stdout.write(JSON.stringify({ registry, seal }, null, 2) + '\n');
  return 0;
}

/* البوابة: نفس الفحص، وقرار مختلف. مخالفة مسجّلة في baseline.json بتعدّي، والجديدة بتفشل. */
/* سطح في الكود اتغيّر والـregistry ما اتزامنش = gate وreseal بيقروا قايمتين مختلفتين.
   (٣٠ ديسمبر: بيان شاف gate يعدّي وreseal يرفض — السبب إن gate بيقرا registry.json المكوميت،
   وreseal بيبني من surfaces.mjs.) بنرفض الحالة دي بدل ما نسيبها تبان كتناقض. */
function assertRegistryMatchesCode(root, registry) {
  const fromCode = SURFACES
    .map((s) => s.id + ':' + [...s.patterns].sort().join(','))
    .sort()
    .join('|');
  const fromRegistry = (registry.surfaces || [])
    .map((s) => s.id + ':' + [...(s.patterns || [])].sort().join(','))
    .sort()
    .join('|');
  if (fromCode !== fromRegistry) {
    throw new FailClosed('registry.json مش متزامن مع surfaces.mjs — القايمتين مختلفتين، '
      + 'فالفحص والترقية بيقروا حاجتين. شغّل: node tools/code-guardian/guardian.mjs reseal');
  }
}

/* السجل والبصمة بيتغيّروا في كوميت من غير إذن guard:true = تعديل ملف محمي مع تعديل السجل معاه،
   والبوابة بتعدّيه لأن البصمة متسقة. (٣٠ ديسمبر: ده حصل فعلًا على كوميت `aedcb2e6`.)
   كوميت الوركفلو (`Nova release`) مستثنى — هو اللي بيعمل reseal. */
function sealRegistryGuard(root) {
  const files = [SEAL_FILE, REGISTRY_FILE];
  let changed;
  try {
    changed = execFileSync('git', ['-C', root, 'diff', '--name-only', 'HEAD~1', 'HEAD', '--', ...files],
      { encoding: 'utf8' }).split('\n').map((x) => x.trim()).filter(Boolean);
  } catch {
    throw new FailClosed('مش قادر أقارن بـHEAD~1 (أول كوميت أو نسخة shallow) — فمش قادر أتأكد إن '
      + 'seal.json/registry.json اتغيّروا بإذن. الفشل مغلق مش مفتوح.');
  }
  if (!changed.length) return [];
  let author = '';
  try {
    author = execFileSync('git', ['-C', root, 'log', '-1', '--format=%an', 'HEAD'], { encoding: 'utf8' }).trim();
  } catch {
    author = '';
  }
  if (author === 'Nova release') return [];
  const auths = loadAuthorizations(root);
  const problems = [];
  for (const path of changed) {
    const abs = join(root, path);
    const actual = existsSync(abs) ? sha256(readFileSync(abs)) : null;
    const ok = auths.some((a) => {
      try {
        return authorizationCovers(a, { surfaceIds: ['code-guardian'], path, now: Date.now(), actualSha: actual });
      } catch {
        return false;
      }
    });
    if (!ok) problems.push(path);
  }
  return problems;
}

function commandGate(args) {
  const root = findRoot(args.root);
  const registry = loadJson(root, REGISTRY_FILE);
  assertRegistryMatchesCode(root, registry);
  const sealedChanges = sealRegistryGuard(root);
  const seal = loadJson(root, SEAL_FILE);
  const result = runCheck({ root, registry, seal });
  const baselinePath = join(GUARDIAN_DIR, 'baseline.json');
  if (!existsSync(join(root, baselinePath))) {
    throw new FailClosed('مفيش ' + baselinePath + '، فمش قادر أفرّق بين مخالفة قديمة وجديدة');
  }
  const baseline = loadJson(root, baselinePath);
  const verdict = gate(result.violations || [], baseline);
  for (const u of verdict.unknown) {
    process.stderr.write('مخالفة جديدة مش مسجّلة: ' + u.code + ' ' + u.path + (u.detail ? ' — ' + u.detail : '') + '\n');
  }
  for (const st of verdict.stale) {
    process.stdout.write('مسجّلة وبقت مش موجودة (امسحها من baseline.json): ' + st.code + ' ' + st.path + '\n');
  }
  // ملفات الحارس نفسه (قايمة الحماية، كود الفحص، البصمة) مش بتعدّي بالـbaseline:
  // تعديل قايمة الحماية قرار، ومحتاج إذن فيه guard:true مكتوب. تسجيل في baseline.json
  // مش إذن، فمينفعش يبقى طريق يفتح البوابة على الأسطح اللي بتعرّف نفسها.
  const auths = loadAuthorizations(root);
  const unsealed = (result.violations || [])
    .filter((v) => isGuardPath(v.path))
    .filter((v) => !auths.some((a) => {
      try {
        return authorizationCovers(a, { surfaceIds: ['code-guardian'], path: v.path, now: Date.now() });
      } catch {
        return false;
      }
    }));
  for (const v of unsealed) {
    process.stderr.write('كود الحارس نفسه اتغيّر من غير إذن guard:true: ' + v.code + ' ' + v.path + '\n');
  }
  for (const path of sealedChanges) {
    process.stderr.write('السجل اتغيّر في كوميت من غير إذن guard:true (البصمة متسقة، بس مفيش إذن): ' + path + '\n');
  }
  process.stdout.write(
    'الحارس: ' + (result.violations || []).length + ' مخالفة، منها ' + verdict.unknown.length + ' جديدة، ' +
    verdict.stale.length + ' مسجّلة واتصلحت، ' + unsealed.length + ' على كود الحارس نفسه من غير إذن.\n'
  );
  return verdict.ok && unsealed.length === 0 && sealedChanges.length === 0 ? 0 : 2;
}

/* الترقية مابتقبلش أي مخالفة. ota/ مش سطح محمي خلاص (مخرجات بناء)، فمفيش استثناء هنا:
   التحقق من المانيفست والحزمة مكانه `ota-check` في الـCI، والحارس بيسأل عن الكود بس. */

/* الترقية الأوتوماتيكية: بتعيد بصم الشجرة المتتبَّعة، وبتسجّل في baseline.json إن الترقية دي
   جه من فين وبأي كوميت — عشان ما تبقاش ترقية صامتة بتمسح أثر التغيير.
   مش إذن: مابتفتحش أي حاجة؛ اللي بيفتح هو ملف إذن في authorizations/.
   ومابتشتغلش على مخالفة: أي تعديل على ملف محمي مش مغطّى بإذن ولا بسطر مسجّل بيوقفها،
   لأن بصمة جديدة على تعديل مش مسموح معناها إن الحارس غطّى التعديل بدل ما يمنعه. */
function commandReseal(args) {
  const root = findRoot(args.root);
  const by = typeof args.by === 'string' ? args.by : 'manual';
  const baselineRel = GUARDIAN_DIR + '/baseline.json';
  const baselinePath = join(root, baselineRel);

  // قبل أي بصمة: هل فيه مخالفة مش مغطاة؟ الترقية مش إذن.
  // reseal هو اللي بيزامن الاتنين، فمابيسألش عن التزامن (لو سأل، يبقى مسدود على نفسه).
  const result = runCheck({
    root,
    registry: loadJson(root, REGISTRY_FILE),
    seal: loadJson(root, SEAL_FILE)
  });
  const baseline = existsSync(baselinePath) ? loadJson(root, baselineRel) : { entries: [] };
  const verdict = gate(result.violations || [], baseline);

  // أي مخالفة على مسار **خرج من الأسطح** مش تغطية لتعديل — دي بصمة بتتشال.
  // (٣٠ ديسمبر: ota/ خرج من الأسطح، والـseal لسه فيه ١٨٣ ملف منه.) بنطابق المسار على الأنماط
  // الحالية، مش بنوسّع الشجرة كلها — عشان الترقية ما تفشلش على شجرة ناقصة قبل ما تقرر.
  const patterns = SURFACES.flatMap((x) => (x.patterns || []).map((pat) => globToRegex(pat)));
  const guardSet = new Set(guardSources(root));
  const stillProtected = (p) => guardSet.has(p) || patterns.some((re) => re.test(p));
  const retiring = verdict.unknown.filter((v) => !stillProtected(v.path) && !isGuardPath(v.path));
  for (const v of retiring) {
    process.stdout.write('خرج من الحماية (البصمة بتتشال): ' + v.path + '\n');
  }
  const blocking = verdict.unknown.filter((v) => !retiring.includes(v));
  if (blocking.length) {
    process.stderr.write('reseal مرفوض: ' + blocking.length + ' مخالفة مش مغطاة بإذن ولا بخط أساس.\n');
    for (const v of blocking) {
      process.stderr.write('  ✗ ' + v.code + ' ' + v.path + ' — ' + (v.detail || '') + '\n');
    }
    process.stderr.write('البصمة الجديدة مش إذن: رجّع الملف زي ما كان، أو سجّل إذن في tools/code-guardian/authorizations/.\n');
    return EXIT_VIOLATION;
  }
  for (const a of result.authorized || []) {
    process.stdout.write('مسموح بإذن ' + a.authorization + ': ' + a.code + ' ' + a.path + '\n');
  }

  const sealPath = join(root, SEAL_FILE);
  const before = existsSync(sealPath) ? readFileSync(sealPath) : null;

  const { registry, seal } = buildRegistry(root, {
    surfaces: SURFACES,
    productBaseline: 'HEAD',
    guardFiles: guardSources(root)
  });
  // البصمة على الملفات المتتبَّعة بس: مخرجات البناء المحلية (زي الـ.so) مش في git،
  // فلو دخلت البصمة الـCI بيشوفها محذوفة والبوابة بتبقى حمرا وهو محلي أخضر.
  let tracked = null;
  try {
    tracked = new Set(
      execFileSync('git', ['-C', root, 'ls-files'], { encoding: 'utf8', maxBuffer: 64 * 1024 * 1024 })
        .split('\n')
        .filter(Boolean)
    );
  } catch {
    tracked = null;
  }
  if (tracked) {
    for (const surface of registry.surfaces || []) {
      surface.files = (surface.files || []).filter((f) => tracked.has(f));
    }
    seal.files = (seal.files || []).filter((f) => tracked.has(typeof f === 'string' ? f : f.path));
  }
  const registryBytes = Buffer.from(JSON.stringify(registry, null, 2) + '\n', 'utf8');
  seal.registry_sha256 = sha256(registryBytes);
  seal.self_pin = sealSelfPin(seal);
  const sealBytes = Buffer.from(JSON.stringify(seal, null, 2) + '\n', 'utf8');

  const changed = !before || !before.equals(sealBytes);
  writeFileSync(join(root, REGISTRY_FILE), registryBytes);
  writeFileSync(sealPath, sealBytes);

  let head = '';
  try {
    head = execFileSync('git', ['-C', root, 'rev-parse', '--short', 'HEAD'], { encoding: 'utf8' }).trim();
  } catch {
    head = 'unknown';
  }
  if (!changed) {
    // سطر ترقية من غير ترقية كان بيحرّك main بعد كل إصدار من غير سبب (٣٠ ديسمبر).
    process.stdout.write('البصمة زي ما هي — مفيش سطر ترقية جديد (' + seal.files.length + ' ملف)\n');
    return 0;
  }
  const nextBaseline = resealBaselineEntry(baseline, { changed: true, by, head });
  writeFileSync(baselinePath, Buffer.from(JSON.stringify(nextBaseline, null, 2) + '\n', 'utf8'));
  process.stdout.write('resealed by ' + by + ' at ' + head + ' (' + seal.files.length + ' files)\n');
  return 0;
}

function main() {
  const argv = process.argv.slice(2);
  const args = parseArgs(argv);
  const command = args._[0] || 'check';
  try {
    if (command === 'check') return commandCheck(args);
    if (command === 'gate') return commandGate(args);
    if (command === 'status') return commandStatus(args);
    if (command === 'record') return commandRecord(args);
    if (command === 'reseal') return commandReseal(args);
    if (command === 'ota-check') return commandOtaCheck(args);
    if (command === 'registry' && args._[1] === 'build') return commandBuildRegistry(args);
    process.stderr.write(`أمر مش معروف: ${command}\n`);
    return EXIT_FAILCLOSED;
  } catch (error) {
    if (error instanceof FailClosed) {
      process.stderr.write(`مش قادر يفحص (fail closed): ${error.message}\n`);
      return EXIT_FAILCLOSED;
    }
    process.stderr.write(`خطأ: ${error.message}\n`);
    return EXIT_FAILCLOSED;
  }
}

process.exit(main());
