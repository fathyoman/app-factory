/* حارس الكود — منطق الفحص. صفر اعتماديات، بيشتغل بـ node بس.
 *
 * المبدأ: الأسطح المحمية ومحتواها المتوقع متسجّلين في registry.json، وبصمة كل ملف
 * متسجّلة في seal.json. أي فرق بين الملف اللي على القرص والبصمة = مخالفة،
 * إلا لو فيه إذن مكتوب ومحدد بالمدة وبيغطي السطح والملف بالاسم.
 *
 * الحد الحقيقي: ده حارس محلي، مش بوابة إصدار. اللي بيشغّله هو اللي بياخد الفايدة،
 * ومفيش حاجة بتمنع حد من إنه يعدّل seal.json بنفسه. عشان كده seal.json نفسه متبصّم
 * (self_pin) وأي تعديل فيه بيطلع مخالفة. القرار النهائي لسه للمراجعة والـ git.
 */
import { createHash } from 'node:crypto';
import { execFileSync } from 'node:child_process';
import { readFileSync, writeFileSync, existsSync, readdirSync, statSync, lstatSync, mkdirSync } from 'node:fs';
import { join, dirname, relative, sep, posix } from 'node:path';

export const EXIT_OK = 0;
export const EXIT_VIOLATION = 2;
export const EXIT_FAILCLOSED = 3;

export const GUARDIAN_DIR = 'tools/code-guardian';
export const REGISTRY_FILE = 'tools/code-guardian/registry.json';
export const SEAL_FILE = 'tools/code-guardian/seal.json';
export const AUTH_DIR = 'tools/code-guardian/authorizations';
export const RECORD_DIR = 'tools/code-guardian/records';

const SKIP_DIRS = new Set(['.git', 'node_modules', 'build', '.gradle', '.idea']);

export class FailClosed extends Error {
  constructor(message) {
    super(message);
    this.name = 'FailClosed';
  }
}

export function sha256(buf) {
  return createHash('sha256').update(buf).digest('hex');
}

export function toPosix(p) {
  return p.split(sep).join('/');
}

/** كل ملفات الشغل تحت الجذر، بمسارات POSIX نسبية، من غير .git وbuild. */
export function walk(root) {
  const out = [];
  const stack = [''];
  while (stack.length) {
    const rel = stack.pop();
    const abs = rel ? join(root, rel) : root;
    let entries;
    try {
      entries = readdirSync(abs, { withFileTypes: true });
    } catch {
      continue;
    }
    for (const entry of entries) {
      const childRel = rel ? posix.join(toPosix(rel), entry.name) : entry.name;
      if (entry.isDirectory()) {
        if (SKIP_DIRS.has(entry.name)) continue;
        stack.push(childRel);
      } else if (entry.isSymbolicLink()) {
        out.push({ path: childRel, symlink: true });
      } else if (entry.isFile()) {
        out.push({ path: childRel, symlink: false });
      }
    }
  }
  out.sort((a, b) => (a.path < b.path ? -1 : a.path > b.path ? 1 : 0));
  return out;
}

export function globToRegex(pattern) {
  let re = '';
  for (let i = 0; i < pattern.length; i++) {
    const c = pattern[i];
    if (c === '*') {
      if (pattern[i + 1] === '*') {
        const slashAfter = pattern[i + 2] === '/';
        re += slashAfter ? '(?:.*/)?' : '.*';
        i += slashAfter ? 2 : 1;
      } else {
        re += '[^/]*';
      }
    } else if ('\\^$.|?+()[]{}'.includes(c)) {
      re += '\\' + c;
    } else {
      re += c;
    }
  }
  return new RegExp('^' + re + '$');
}

/** يوسّع أنماط السطح على ملفات موجودة فعلًا. بيفشل لو نمط مالوش أي ملف (fail closed). */
export function expandPatterns(root, patterns) {
  const files = walk(root).filter((f) => !f.symlink).map((f) => f.path);
  const picked = new Set();
  for (const pattern of patterns) {
    if (!pattern.includes('*')) {
      if (files.includes(pattern)) picked.add(pattern);
      else throw new FailClosed(`نمط السطح مالوش أي ملف موجود: ${pattern}`);
      continue;
    }
    const re = globToRegex(pattern);
    const hits = files.filter((f) => re.test(f));
    if (hits.length === 0) throw new FailClosed(`نمط السطح مالوش أي ملف موجود: ${pattern}`);
    for (const h of hits) picked.add(h);
  }
  return [...picked].sort();
}

export function fileEntry(root, path) {
  const abs = join(root, path);
  const st = lstatSync(abs);
  const buf = readFileSync(abs);
  return {
    path,
    sha256: sha256(buf),
    bytes: st.size,
    lines: buf.toString('utf8').split('\n').length - 1
  };
}

/** بصمة seal.json على نفسها: بنحسب البصمة والشخصية self_pin فاضية. */
export function sealSelfPin(seal) {
  const copy = { ...seal, self_pin: '' };
  return sha256(Buffer.from(JSON.stringify(copy), 'utf8'));
}

export function buildRegistry(root, { surfaces, productBaseline = null, guardFiles = [] }) {
  const files = new Map();
  const membership = new Map();
  const surfaceOut = [];
  for (const surface of surfaces) {
    const paths = expandPatterns(root, surface.patterns);
    for (const p of paths) {
      if (!files.has(p)) files.set(p, fileEntry(root, p));
      if (!membership.has(p)) membership.set(p, []);
      membership.get(p).push(surface.id);
    }
    surfaceOut.push({
      id: surface.id,
      title: surface.title,
      risk: surface.risk,
      why: surface.why,
      symbols: surface.symbols || [],
      patterns: surface.patterns,
      files: paths
    });
  }
  const registry = {
    schema: 1,
    guardian_version: '1.0.0',
    product_baseline: productBaseline,
    // مفيش وقت توليد هنا عن قصد (٣٠ ديسمبر): السجل بيدخل في seal.registry_sha256، فلو فيه وقت
    // إعادة ختم نفس الشجرة بتطلّع بصمة مختلفة وسطر RESEAL بيتكتب كل مرة — وpublish-release
    // كان بيدفع كوميت على main بعد كل إصدار من غير تغيير حقيقي.
    surfaces: surfaceOut,
    // ملفات مشتركة: بتتحسب من العضوية الحقيقية، مش من قايمة يدوية.
    hub_files: [...membership.entries()].filter(([, ids]) => ids.length > 1).map(([p]) => p).sort(),
    hub_membership: Object.fromEntries([...membership.entries()].filter(([, ids]) => ids.length > 1).sort())
  };
  const seal = {
    schema: 1,
    product_baseline: productBaseline,
    self_pin: '',
    files: [...files.values()].sort((a, b) => (a.path < b.path ? -1 : 1)),
    guard_files: guardFiles.map((p) => ({ path: p, sha256: sha256(readFileSync(join(root, p))) }))
  };
  seal.self_pin = sealSelfPin(seal);
  return { registry, seal };
}

function requireObject(value, what) {
  if (!value || typeof value !== 'object' || Array.isArray(value)) throw new FailClosed(`${what} مش JSON صالح`);
  return value;
}

export function validateRegistry(registry) {
  const reg = requireObject(registry, 'registry.json');
  if (reg.schema !== 1) throw new FailClosed(`نسخة registry مش معروفة: ${reg.schema}`);
  if (!Array.isArray(reg.surfaces) || reg.surfaces.length === 0) throw new FailClosed('registry.json مفيهوش أي سطح محمي');
  const ids = new Set();
  const paths = new Set();
  for (const surface of reg.surfaces) {
    if (!surface || typeof surface.id !== 'string' || !surface.id) throw new FailClosed('سطح من غير id');
    if (ids.has(surface.id)) throw new FailClosed(`سطح مكرر: ${surface.id}`);
    ids.add(surface.id);
    if (!Array.isArray(surface.files) || surface.files.length === 0) throw new FailClosed(`السطح ${surface.id} مفيهوش أي ملف`);
    for (const f of surface.files) {
      if (typeof f !== 'string' || f.startsWith('/') || f.includes('..')) throw new FailClosed(`مسار غريب في ${surface.id}: ${f}`);
      paths.add(f);
    }
  }
  return reg;
}

export function validateSeal(seal) {
  const s = requireObject(seal, 'seal.json');
  if (s.schema !== 1) throw new FailClosed(`نسخة seal مش معروفة: ${s.schema}`);
  if (!Array.isArray(s.files) || s.files.length === 0) throw new FailClosed('seal.json مفيهوش أي بصمة ملف');
  const seen = new Set();
  for (const f of s.files) {
    if (!f || typeof f.path !== 'string' || typeof f.sha256 !== 'string' || !/^[0-9a-f]{64}$/.test(f.sha256)) {
      throw new FailClosed(`بصمة غلط في seal.json: ${JSON.stringify(f)}`);
    }
    const bad = f.path.startsWith('/') || f.path.includes('\\') || f.path.startsWith('./') ||
      f.path.split('/').some((part) => part === '..' || part === '' || part === '.');
    if (bad) throw new FailClosed(`مسار غريب في seal.json: ${f.path}`);
    if (seen.has(f.path)) throw new FailClosed(`مسار مكرر في seal.json: ${f.path}`);
    seen.add(f.path);
  }
  return s;
}

export function surfaceIndex(registry) {
  const byPath = new Map();
  for (const surface of registry.surfaces) {
    for (const p of surface.files) {
      if (!byPath.has(p)) byPath.set(p, []);
      byPath.get(p).push(surface.id);
    }
  }
  return byPath;
}

export function isGuardPath(path) {
  return path === REGISTRY_FILE || path === SEAL_FILE || path.startsWith(GUARDIAN_DIR + '/');
}

function inWindow(auth, now) {
  const approved = Date.parse(auth.approved_at);
  const expires = Date.parse(auth.expires_at);
  if (!Number.isFinite(approved) || !Number.isFinite(expires)) return false;
  return now >= approved && now <= expires;
}

/** إذن بيغطي ملف بالاسم؟ لازم: السطح موجود في الإذن، الملف مذكور أو '*',
 *  الوقت جوه المدة، وللملفات بتاعة الحارس لازم guard:true صريح. */
export function authorizationCovers(auth, { surfaceIds, path, now, actualSha = null }) {
  if (!auth || typeof auth !== 'object' || Array.isArray(auth)) return false;
  if (!Array.isArray(auth.surfaces) || !Array.isArray(auth.files)) return false;
  if (auth.surfaces.length === 0 || auth.files.length === 0) return false;
  if (!auth.surfaces.every((s) => typeof s === 'string' && s.length > 0)) return false;
  // مفيش موافقة بالجملة: كل ملف لازم يكون مذكور بالمسار، و* مرفوض.
  if (!auth.files.every((f) => typeof f === 'string' && f.length > 0 && !f.includes('*'))) return false;
  if (typeof auth.reason !== 'string' || auth.reason.trim().length < 10) return false;
  if (typeof auth.approved_by !== 'string' || auth.approved_by.trim().length === 0) return false;
  if (!inWindow(auth, now)) return false;
  if (!surfaceIds.every((id) => auth.surfaces.includes(id))) return false;
  if (!auth.files.includes(path)) return false;
  if (isGuardPath(path) && auth.guard !== true) return false;
  // accept لو موجود لازم يكون سليم وبيغطي الملف ده بالبصمة. حقل غلط = الإذن كله مرفوض،
  // مش بيتجاهل، عشان ما يبقاش فيه طريق يفتح البوابة بحقل تالف.
  if (Object.prototype.hasOwnProperty.call(auth, 'accept')) {
    if (!auth.accept || typeof auth.accept !== 'object' || Array.isArray(auth.accept)) return false;
    const expected = auth.accept[path];
    if (typeof expected !== 'string' || !/^[0-9a-f]{64}$/.test(expected)) return false;
    if (actualSha === null || actualSha !== expected) return false;
  }
  return true;
}

/** الإذن شكله سليم؟ بيرجع سبب الرفض أو null. */
export function authorizationProblem(auth) {
  if (!auth || typeof auth !== 'object' || Array.isArray(auth)) return 'مش كائن JSON';
  if (!Array.isArray(auth.surfaces) || auth.surfaces.length === 0) return 'مفيش أسطح';
  if (!Array.isArray(auth.files) || auth.files.length === 0) return 'مفيش ملفات';
  if (!auth.files.every((f) => typeof f === 'string' && f.length > 0 && !f.includes('*'))) return 'فيه * أو مسار غلط في files';
  if (typeof auth.reason !== 'string' || auth.reason.trim().length < 10) return 'السبب قصير أو ناقص';
  if (typeof auth.approved_by !== 'string' || auth.approved_by.trim().length === 0) return 'مفيش approved_by';
  if (!Number.isFinite(Date.parse(auth.approved_at)) || !Number.isFinite(Date.parse(auth.expires_at))) return 'تواريخ غلط';
  if (Object.prototype.hasOwnProperty.call(auth, 'accept')) {
    if (!auth.accept || typeof auth.accept !== 'object' || Array.isArray(auth.accept)) return 'accept مش كائن';
    for (const [key, value] of Object.entries(auth.accept)) {
      if (typeof value !== 'string' || !/^[0-9a-f]{64}$/.test(value)) return `بصمة غلط في accept: ${key}`;
    }
  }
  return null;
}

export function loadAuthorizations(root) {
  const dir = join(root, AUTH_DIR);
  if (!existsSync(dir)) return [];
  const out = [];
  for (const name of readdirSync(dir)) {
    if (!name.endsWith('.json')) continue;
    const raw = readFileSync(join(dir, name), 'utf8');
    let parsed;
    try {
      parsed = JSON.parse(raw);
    } catch {
      throw new FailClosed(`إذن مش JSON صالح: ${AUTH_DIR}/${name}`);
    }
    out.push({ ...parsed, _file: `${AUTH_DIR}/${name}` });
  }
  return out;
}

/** الفحص الكامل. بيرجع نتيجة، ومش بيرمي إلا لو مش قادر يفحص أصلًا (fail closed). */
export function runCheck({ root, now = Date.now(), registry, seal, strictGit = null }) {
  const reg = validateRegistry(registry);
  const s = validateSeal(seal);
  const violations = [];
  const authorized = [];
  const advisories = [];

  if (s.self_pin !== sealSelfPin(s)) {
    violations.push({ code: 'GUARD_TAMPER', severity: 'CRITICAL', path: SEAL_FILE, surfaces: ['code-guardian'], detail: 'seal.json اتعدّل: البصمة الذاتية مش مطابقة' });
  }

  const byPath = surfaceIndex(reg);
  const sealed = new Map(s.files.map((f) => [f.path, f]));
  // سجل مش مطابق لبصمته = تلاعب في قائمة الحماية، وده مخالفة مش «مش قادر أفحص».
  // إنما سجل مطابق للبصمة وفيه ملف يتيم = تناقض حقيقي، وده fail closed.
  const registryMatchesSeal = (() => {
    const abs = join(root, REGISTRY_FILE);
    if (!existsSync(abs) || !s.registry_sha256) return true;
    return sha256(readFileSync(abs)) === s.registry_sha256;
  })();
  if (registryMatchesSeal) {
    for (const entry of s.files) {
      if (!byPath.has(entry.path)) {
        throw new FailClosed(`ملف في seal.json مش تابع لأي سطح: ${entry.path}`);
      }
    }
  }
  const allAuths = loadAuthorizations(root);
  const invalidAuthorizations = [];
  const auths = [];
  for (const auth of allAuths) {
    const problem = authorizationProblem(auth);
    if (problem) invalidAuthorizations.push({ file: auth._file, id: auth.id || null, problem });
    else auths.push(auth);
  }

  // 1) الحارس نفسه: بصمة ملفات الكود بتاعته.
  for (const guard of s.guard_files || []) {
    const abs = join(root, guard.path);
    if (!existsSync(abs)) {
      violations.push({ code: 'GUARD_FILE_MISSING', severity: 'CRITICAL', path: guard.path, surfaces: ['code-guardian'], detail: 'ملف من كود الحارس نفسه مش موجود' });
      continue;
    }
    const actual = sha256(readFileSync(abs));
    if (actual !== guard.sha256) {
      const ids = byPath.get(guard.path) || ['code-guardian'];
      violations.push({ code: 'GUARD_TAMPER', severity: 'CRITICAL', path: guard.path, surfaces: ids, actual_sha256: actual, detail: 'كود الحارس اتغيّر بعد ما اتبصم' });
    }
  }

  // 2) السجل والإذن: هل registry.json نفسه زي ما اتبصم؟
  if (existsSync(join(root, REGISTRY_FILE))) {
    const registryHash = sha256(readFileSync(join(root, REGISTRY_FILE)));
    if (s.registry_sha256 && registryHash !== s.registry_sha256) {
      violations.push({ code: 'GUARD_CONFIG_CHANGED', severity: 'CRITICAL', path: REGISTRY_FILE, surfaces: ['code-guardian'], detail: 'registry.json اتغيّر بعد ما اتبصم — قائمة الحماية نفسها اتلمست' });
    }
  } else {
    violations.push({ code: 'GUARD_CONFIG_MISSING', severity: 'CRITICAL', path: REGISTRY_FILE, surfaces: ['code-guardian'], detail: 'registry.json مش موجود' });
  }

  // 3) الملفات المحمية.
  const present = new Map(walk(root).filter((f) => !f.symlink).map((f) => [f.path, f]));
  const missing = [];
  for (const entry of s.files) {
    const ids = byPath.get(entry.path) || [];
    const abs = join(root, entry.path);
    if (!existsSync(abs)) {
      missing.push(entry);
      continue;
    }
    const st = lstatSync(abs);
    if (st.isSymbolicLink()) {
      violations.push({ code: 'PROTECTED_MODE', severity: 'CRITICAL', path: entry.path, surfaces: ids, detail: 'الملف بقى symlink' });
      continue;
    }
    const actual = sha256(readFileSync(abs));
    if (actual !== entry.sha256) {
      violations.push({
        code: 'PROTECTED_MODIFIED',
        severity: 'CRITICAL',
        path: entry.path,
        surfaces: ids,
        hub: reg.hub_files.includes(entry.path),
        actual_sha256: actual,
        detail: 'محتوى ملف محمي اتغيّر'
      });
    }
  }

  // 4) الحذف وإعادة التسمية: لو البصمة القديمة موجودة في مسار تاني يبقى rename.
  const hashToPath = new Map();
  for (const [path, meta] of present) {
    if (!sealed.has(path)) hashToPath.set(sha256(readFileSync(join(root, path))), path);
  }
  for (const entry of missing) {
    const ids = byPath.get(entry.path) || [];
    const movedTo = hashToPath.get(entry.sha256);
    if (movedTo) {
      violations.push({ code: 'PROTECTED_RENAMED', severity: 'CRITICAL', path: entry.path, to: movedTo, surfaces: ids, detail: 'ملف محمي اتنقل بنفس المحتوى' });
    } else {
      violations.push({ code: 'PROTECTED_DELETED', severity: 'CRITICAL', path: entry.path, surfaces: ids, detail: 'ملف محمي اتمسح أو اتمسح محتواه' });
    }
  }

  // 4b) الحارس مش موصول بأي وركفلو = حماية على الورق. مش تنبيه: المخالفة دي بتفشل البوابة.
  // (٣٠ ديسمبر: README كان بيقول مربوط بالـCI، والوركفلوات الثمانية مفيهاش ولا نداء لـgate.)
  const wiring = gateWiring(root);
  if (wiring.scanned && wiring.wired.length === 0) {
    violations.push({
      code: 'GATE_UNWIRED',
      severity: 'CRITICAL',
      path: '.github/workflows',
      surfaces: ['code-guardian'],
      detail: 'مفيش ولا وركفلو بينادي guardian.mjs gate — الحارس بيحمي لما حد يشغّله بس، ومحدش بيشغّله'
    });
  }

  // 5) الإذن: أي مخالفة بتتشال بس لو إذن صالح بيغطيها بالاسم.
  const remaining = [];
  for (const v of violations) {
    const surfaceIds = v.surfaces && v.surfaces.length ? v.surfaces : ['unregistered'];
    const auth = auths.find((a) => authorizationCovers(a, { surfaceIds, path: v.path, now, actualSha: v.actual_sha256 || null }));
    if (auth) authorized.push({ ...v, authorization: auth.id || auth._file });
    else remaining.push(v);
  }

  // 6) تنبيه (مش حجب): كود جديد بيعيد تنفيذ سطح محمي برّه مكانه.
  const protectedPaths = new Set(s.files.map((f) => f.path));
  const symbols = new Map();
  for (const surface of reg.surfaces) {
    for (const symbol of surface.symbols || []) {
      if (!symbols.has(symbol)) symbols.set(symbol, surface.id);
    }
  }
  for (const [path] of present) {
    if (protectedPaths.has(path)) continue;
    if (path.startsWith(GUARDIAN_DIR + '/')) continue;
    if (!/\.(kt|java|js|mjs|html|aidl)$/.test(path)) continue;
    let text;
    try {
      text = readFileSync(join(root, path), 'utf8');
    } catch {
      continue;
    }
    for (const [symbol, surfaceId] of symbols) {
      if (new RegExp(`(object|class|function|const|let|var|interface)\\s+${symbol}\\b`).test(text)) {
        advisories.push({ code: 'DUPLICATE_IMPLEMENTATION_SUSPECT', surface: surfaceId, path, detail: `ملف برّه السطح بيعرّف ${symbol}` });
      }
    }
  }

  if (strictGit) {
    for (const file of [REGISTRY_FILE, SEAL_FILE]) {
      const abs = join(root, file);
      const actual = existsSync(abs) ? sha256(readFileSync(abs)) : null;
      const fromGit = strictGit.get(file);
      if (actual !== fromGit) {
        remaining.push({ code: 'GUARD_CONFIG_DRIFT', severity: 'CRITICAL', path: file, surfaces: ['code-guardian'], detail: `الملف مختلف عن نسخته في ${strictGit.ref}` });
      }
    }
  }

  const ok = remaining.length === 0;
  return {
    ok,
    exit_code: ok ? EXIT_OK : EXIT_VIOLATION,
    root,
    checked_at: new Date(now).toISOString(),
    product_baseline: reg.product_baseline,
    surfaces: reg.surfaces.length,
    protected_files: s.files.length,
    seal_verified: true,
    counts: {
      violations: remaining.length,
      authorized: authorized.length,
      advisories: advisories.length,
      invalid_authorizations: invalidAuthorizations.length
    },
    violations: remaining,
    authorized,
    advisories,
    invalid_authorizations: invalidAuthorizations,
    limits: [
      wiringLimit(root),
      'التغطية على مستوى الملف: بيقول إن الملف اتغيّر، مش أي دالة جوه الملف.',
      'الإذن سجل مش إثبات: الحارس بيتأكد من شكل الإذن ومدته، مش من إن فتحي وافق بنفسه.',
      'لو حد عدّل seal.json و registry.json مع بعض بمسار متسق، الأثر يبان في git diff بس.'
    ]
  };
}

/**
 * البوابة موصولة بالـCI فعلًا؟ الحارس بيقرا الوركفلوات وبيقوله في تقريره، بدل ما يكون الوصف
 * مكتوب بالإيد وبيكدب لما الخطوة تتشال. الدرس (٣٠ ديسمبر): `README` كان بيقول «مربوط بالـCI
 * كبوابة» و`grep` على الوركفلوات مالقاش ولا نداء لـ`gate`، فالحماية كانت ورق.
 */
export function gateWiring(root) {
  const dir = join(root, '.github/workflows');
  let names;
  try {
    names = readdirSync(dir);
  } catch {
    return { scanned: false, wired: [] };
  }
  const wired = [];
  for (const name of names) {
    if (!/\.ya?ml$/.test(name)) continue;
    let text = '';
    try {
      text = readFileSync(join(dir, name), 'utf8');
    } catch {
      continue;
    }
    if (/guardian\.mjs['"]?\s+gate\b/.test(text)) wired.push(name);
  }
  return { scanned: true, wired: wired.sort() };
}

function wiringLimit(root) {
  const w = gateWiring(root);
  if (!w.scanned) {
    return 'البوابة: مش قادر أقرا .github/workflows، فمش عارف إذا كانت موصولة بالـCI ولا لأ.';
  }
  if (w.wired.length) {
    return 'البوابة موصولة بالـCI في ' + w.wired.join(', ') + ' — المخالفة غير المغطاة بتفشل الخطوة.';
  }
  return 'البوابة مش موصولة بأي وركفلو: المخالفة بتظهر في الفحص بس، ومفيش خطوة بتمنعها.';
}

/**
 * المخالفة دي على إخراج بناء معتمد؟ الترقية بتقبل الماتيفست والحزمة اللي **هو** بيشاور عليها بس،
 * وبشرط إن البصمة والحجم في الماتيفست يطابقوا البايتات اللي على القرص. مطابقة البصمة بتبني سلامة
 * البايتات، مش إذن: الملف لازم يكون هو نفسه اللي الماتيفست بيشاور عليه، مش أي ملف في ota/.
 *
 * بيرجع null لو مسموح، أو سبب الرفض.
 */
export function artifactProblem(root, path) {
  const p = String(path || '');
  if (p !== 'ota/ota.json' && !p.startsWith('ota/bundles/')) {
    return 'مش من إخراج البناء (مش ota/ota.json ولا حزمة)';
  }
  let o;
  try {
    o = JSON.parse(readFileSync(join(root, 'ota/ota.json'), 'utf8'));
  } catch (error) {
    return 'ota/ota.json مش مقروء: ' + error.message;
  }
  const b = o && o.bundle;
  if (!b || typeof b.path !== 'string' || typeof b.sha256 !== 'string' || !Number.isFinite(Number(b.size))) {
    return 'الماتيفست مش فيه bundle.path/sha256/size';
  }
  if (!b.path.startsWith('ota/bundles/')) {
    return 'مسار الحزمة في الماتيفست برّه ota/bundles: ' + b.path;
  }
  let raw;
  try {
    raw = readFileSync(join(root, b.path));
  } catch {
    return 'الحزمة اللي الماتيفست بيشاور عليها مش موجودة: ' + b.path;
  }
  const sha = sha256(raw);
  if (sha !== b.sha256) {
    return 'بصمة الحزمة مش مطابقة للماتيفست (' + sha.slice(0, 12) + ' ≠ ' + String(b.sha256).slice(0, 12) + ')';
  }
  if (Number(b.size) !== raw.length) {
    return 'حجم الحزمة مش مطابق للماتيفست (' + raw.length + ' ≠ ' + b.size + ')';
  }
  if (p !== 'ota/ota.json' && p !== b.path) {
    return 'الملف مش الحزمة اللي الماتيفست بيشاور عليها (' + b.path + ')';
  }
  // المنشأ: الحزمة والماتيفست لازم يكونوا جايين من كوميت الوركفلو نفسه — مش مكتوبين بالإيد.
  // مطابقة البصمة بتثبت إن البايتات هي اللي الماتيفست بيقولها، مش إن حد اعتمد إصدارها.
  const subject = gitLine(root, ['log', '-1', '--format=%s', '--', 'ota/ota.json']);
  const author = gitLine(root, ['log', '-1', '--format=%an', '--', 'ota/ota.json']);
  if (!subject) {
    return 'ota/ota.json مش في تاريخ git، فمش عارف مصدره';
  }
  if (!/^OTA: bundle Nova-web-v\d+-b\d+-m\d+/.test(subject)) {
    return 'آخر كوميت على ota/ota.json مش كوميت بناء حزمة: ' + subject;
  }
  if (author !== 'Nova release') {
    return 'كاتب الكوميت مش الوركفلو (Nova release): ' + author;
  }
  const bundleSubject = gitLine(root, ['log', '-1', '--format=%s', '--', b.path]);
  if (bundleSubject !== subject) {
    return 'الحزمة والماتيفست مش من نفس كوميت البناء';
  }
  return null;
}

function gitLine(root, args) {
  try {
    return execFileSync('git', ['-C', root, ...args], { encoding: 'utf8', maxBuffer: 8 * 1024 * 1024 }).trim();
  } catch {
    return null;
  }
}

/**
 * سطر الترقية في baseline.json — بيتكتب بس لما البصمة تتغيّر فعلًا.
 * بيرجع null لما مفيش تغيير، ومعناها: مفيش كتابة خالص (مش «اكتب نفس الحاجة»).
 */
export function resealBaselineEntry(baseline, { changed, by, head, at = new Date().toISOString() }) {
  if (!changed) return null;
  const entries = ((baseline && baseline.entries) || []).filter((e) => e.code !== 'RESEAL');
  entries.push({ code: 'RESEAL', path: SEAL_FILE, since: head, by, at });
  return { ...(baseline || {}), entries };
}

/**
 * المقارنة اللي البوابة بتستخدمها: كل مخالفة موجودة في القاعدة مسجّلة، وكل مخالفة جديدة تفشل.
 *
 * الملف ده مش إذن ولا بصمة بتتخطى الفحص: الفحص لسه بيطلع كل حاجة، والملفات المسجّلة بتفضل ظاهرة
 * في `check` لفتحي. اللي بيتغيّر هو قرار الـCI: كان بيقبل أي حالة، وبقى بيفشل على الجديد بس.
 * المدخلات صافية (مفيش ملفات ولا شبكة) عشان تتختبر لوحدها.
 */
export function gate(violations, baseline) {
  const known = new Set((baseline && baseline.entries ? baseline.entries : [])
    .map((e) => String(e.code) + '\u0000' + String(e.path)));
  const unknown = [];
  const seen = new Set();
  for (const v of violations || []) {
    const key = String(v.code) + '\u0000' + String(v.path);
    seen.add(key);
    if (!known.has(key)) unknown.push({ code: v.code, path: v.path, detail: v.detail || '' });
  }
  const stale = [];
  for (const e of (baseline && baseline.entries) || []) {
    const key = String(e.code) + '\u0000' + String(e.path);
    if (!seen.has(key)) stale.push({ code: e.code, path: e.path });
  }
  return { ok: unknown.length === 0, unknown, stale };
}

export function recordChange(root, input) {
  const required = ['purpose', 'reason', 'scope', 'risk', 'verification'];
  const missing = required.filter((k) => typeof input[k] !== 'string' || input[k].trim().length === 0);
  if (missing.length) throw new Error(`سجل التغيير ناقص: ${missing.join(', ')}`);
  if (!['LOW', 'MEDIUM', 'HIGH', 'CRITICAL'].includes(input.risk)) throw new Error('risk لازم يكون LOW/MEDIUM/HIGH/CRITICAL');
  const files = Array.isArray(input.files) ? input.files : [];
  const record = {
    schema: 1,
    id: input.id || `CHG-${new Date().toISOString().replace(/[-:T.Z]/g, '').slice(0, 14)}`,
    purpose: input.purpose,
    reason: input.reason,
    scope: input.scope,
    files,
    dependencies: Array.isArray(input.dependencies) ? input.dependencies : [],
    risk: input.risk,
    verification: input.verification,
    created_at: new Date().toISOString()
  };
  const dir = join(root, RECORD_DIR);
  mkdirSync(dir, { recursive: true });
  const target = join(dir, `${record.id}.json`);
  writeFileSync(target, JSON.stringify(record, null, 2) + '\n');
  return { path: `${RECORD_DIR}/${record.id}.json`, record };
}

export function loadJson(root, rel) {
  const abs = join(root, rel);
  if (!existsSync(abs)) throw new FailClosed(`${rel} مش موجود`);
  try {
    return JSON.parse(readFileSync(abs, 'utf8'));
  } catch (error) {
    throw new FailClosed(`${rel} مش JSON صالح: ${error.message}`);
  }
}
