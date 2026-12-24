#!/usr/bin/env node
/* تصنيف التغيير: ويب بس ولا فيه native؟ (٢٤ ديسمبر)
 *
 * السبب: فتحي زهق من إن كل تغيير صغير في الصفحة يطلع نسخة APK كاملة. القاعدة اللي اتقررت:
 *   - التغيير اللي كله في طبقة الويب → حزمة OTA بس، ومفيش بناء APK.
 *   - الـAPK مسموح بس لما يكون فيه تغيير Kotlin/Java/res/native حقيقي، والملفات دي بتتطبع.
 *
 * السكربت ده هو الحارس: بيشتغل من الـworkflow قبل بناء الـAPK، وبيشتغل في التستات كمان.
 * المنطق هنا مكتوب مرة واحدة عشان الـworkflow والتست ميختلفوش.
 *
 * الاستخدام:
 *   node scripts/release-kind.mjs --from nova-1337 --to HEAD
 *   node scripts/release-kind.mjs --from nova-1337 --to HEAD --require-native
 *   node scripts/release-kind.mjs --files a.js,b.kt
 */
import { execFileSync } from 'node:child_process';

/* الملفات اللي بتتغير جوه التطبيق نفسه على الموبايل، واللي الحزمة بتوصلها. */
export const WEB_DIRS = ['ai-agent/', 'assets/www/', 'out/'];
/* الملفات اللي معناها «الكود الأصلي اتغيّر، محتاج APK». */
export const NATIVE_RE = /\.(kt|java|so|cpp|cc|c|h|hpp)$/i;
export const NATIVE_DIRS = ['app/src/main/res/', 'app/src/main/jniLibs/', 'native-tts/', 'app/src/main/assets/'];
/* ملفات بناء أندرويد: تغييرها ممكن يغيّر الـAPK نفسه. */
export const BUILD_RE = /(^|\/)(build\.gradle(\.kts)?|settings\.gradle(\.kts)?|gradle\.properties|AndroidManifest\.xml)$/;

export function isNative(file) {
  const f = String(file || '').trim();
  if (!f) { return false; }
  if (NATIVE_RE.test(f)) { return true; }
  if (NATIVE_DIRS.some((d) => f.startsWith(d))) { return true; }
  return BUILD_RE.test(f);
}

export function isWeb(file) {
  const f = String(file || '').trim();
  return WEB_DIRS.some((d) => f.startsWith(d));
}

/* بيرجّع {kind, native, web, neutral}. kind='native' لو فيه أي ملف native، وإلا 'web'. */
export function classify(files) {
  const list = (Array.isArray(files) ? files : String(files || '').split(',')).map((x) => String(x).trim()).filter(Boolean);
  const native = list.filter(isNative);
  const web = list.filter((f) => !isNative(f) && isWeb(f));
  const neutral = list.filter((f) => !isNative(f) && !isWeb(f));
  return { kind: native.length ? 'native' : 'web', native, web, neutral, total: list.length };
}

/* الحارس اللي الـworkflow بينادي عليه. ok=false معناها: ارفض بناء الـAPK. */
export function requireNative(files) {
  const r = classify(files);
  if (r.kind === 'native') {
    return { ok: true, kind: r.kind, message: 'فيه تغيير أصلي، فالـAPK مسموح: ' + r.native.join(', '), ...r };
  }
  if (!r.total) {
    return { ok: false, kind: r.kind, message: 'مفيش أي ملف متغيّر بين المرجعين — مش هبني APK من غير تغيير معروف.', ...r };
  }
  return {
    ok: false,
    kind: r.kind,
    message: 'مرفوض: التغيير ده كله في طبقة الويب (' + r.total + ' ملف: ' + r.web.concat(r.neutral).join(', ') + '). '
      + 'مفيش أي ملف Kotlin/Java/res/native، فمفيش داعي لبناء APK — اللي يتنشر حزمة OTA على أساس آخر نسخة على الجهاز. '
      + 'لو فيه تغيير أصلي فعلًا، اعمله في كوميت منفصل والملفات هتتطبع هنا.',
    ...r
  };
}

function changedFiles(from, to) {
  const out = execFileSync('git', ['diff', '--name-only', from + '..' + to], { encoding: 'utf8' });
  return out.split('\n').map((s) => s.trim()).filter(Boolean);
}

function main(argv) {
  const arg = (name, def) => {
    const i = argv.indexOf('--' + name);
    return i >= 0 && argv[i + 1] && !argv[i + 1].startsWith('--') ? argv[i + 1] : def;
  };
  const filesArg = arg('files', '');
  const from = arg('from', '');
  const to = arg('to', 'HEAD');
  let files;
  if (filesArg) {
    files = filesArg.split(',');
  } else if (from) {
    files = changedFiles(from, to);
  } else {
    process.stderr.write('محتاج --from <ref> أو --files a,b,c\n');
    return 2;
  }
  const res = requireNative(files);
  if (argv.includes('--json')) {
    process.stdout.write(JSON.stringify({ from, to, ...res }, null, 2) + '\n');
  } else {
    process.stdout.write(res.message + '\n');
    if (res.native.length) { process.stdout.write('ملفات أصلية: ' + res.native.join('\n  ') + '\n'); }
  }
  if (argv.includes('--require-native')) { return res.ok ? 0 : 1; }
  return 0;
}

const isMain = process.argv[1] && process.argv[1].endsWith('release-kind.mjs');
if (isMain) { process.exit(main(process.argv.slice(2))); }
