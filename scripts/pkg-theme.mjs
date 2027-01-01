#!/usr/bin/env node
/* بناء حزمة ثيم: من ملف JSON واحد لحزمة موقّعة، من غير APK.
 *
 * السبب: الثيمات كانت مكتوبة Java جوّه NovaThemes.java، فأي ثيم جديد كان محتاج نسخة تطبيق
 * كاملة. هنا الثيم ملف JSON، والحزمة بيان موقّع ببصمة الملف — والتطبيق بيقراها من
 * packs/<id>/current/theme.json.
 *
 * الاستخدام:
 *   node scripts/pkg-theme.mjs build <theme.json> --id design.orbit_night --version 1 \
 *        --min-platform 1400 --key keys/pkg-signing.pem --out out/pkg/design.orbit_night
 *
 * اللي بيقيسه قبل ما يكتب أي حاجة: مفاتيح الـtokens بتتقرا من **الثيم المبني** في NovaThemes.java
 * (مش قايمة مكتوبة هنا)، فأي مفتاح ناقص بيوقف البناء بالاسم. يعني الحزمة اللي بتطلع مش ناقصة
 * token هتطلع فاضية على الشاشة.
 *
 * اللي ما بيعملهوش: ما بيرفعش حزمة، وما بيلمسش أي حاجة على الجهاز. بيكتب مجلد حزمة محلي بس.
 */
import { createSign } from 'node:crypto';
import { mkdirSync, readFileSync, writeFileSync, existsSync } from 'node:fs';
import { createHash } from 'node:crypto';
import { basename, join } from 'node:path';

const args = process.argv.slice(2);
const cmd = args[0] || '';

function flag(name, fallback) {
    const i = args.indexOf('--' + name);
    return i >= 0 && args[i + 1] ? args[i + 1] : fallback;
}

function requiredTokens() {
    const src = readFileSync('app/src/main/java/com/builder/htmlapp/theme/NovaThemes.java', 'utf8');
    const m = src.match(/theme\("classic"[\s\S]*?t\(([\s\S]*?)\)\);/);
    if (!m) throw new Error('مش لاقي ثيم classic في NovaThemes.java');
    const keys = [...m[1].matchAll(/"([a-z0-9-]+)",\s*"/g)].map((x) => x[1]);
    if (keys.length < 20) throw new Error('مفاتيح الثيم اتقرت ناقصة: ' + keys.length);
    return keys;
}

if (cmd !== 'build') {
    console.error('الاستخدام: node scripts/pkg-theme.mjs build <theme.json> --id design.x --version 1 --min-platform 1400 --key <pem> --out <dir>');
    process.exit(2);
}

const themePath = args[1];
if (!themePath || !existsSync(themePath)) {
    console.error('محتاج مسار ملف الثيم');
    process.exit(1);
}

const id = flag('id', '');
const version = Number(flag('version', '1'));
const minPlatform = Number(flag('min-platform', '0'));
const keyPath = flag('key', join('keys', 'pkg-signing.pem'));
const outDir = flag('out', join('out', 'pkg', id));

if (!/^design\.[a-z][a-z0-9_-]{1,40}$/.test(id)) {
    console.error('المعرّف لازم يكون design.<اسم> بحروف إنجليزي صغيرة: ' + id);
    process.exit(1);
}
if (!(version >= 1)) {
    console.error('نسخة الحزمة لازم تبدأ من ١');
    process.exit(1);
}
if (!(minPlatform >= 1)) {
    console.error('min-platform مطلوب');
    process.exit(1);
}
if (!existsSync(keyPath)) {
    console.error('مفيش مفتاح توقيع في ' + keyPath);
    process.exit(1);
}

const themeText = readFileSync(themePath, 'utf8');
let theme;
try {
    theme = JSON.parse(themeText);
} catch (e) {
    console.error('ملف الثيم مش JSON صحيح: ' + e.message);
    process.exit(1);
}

const need = requiredTokens();
const have = theme.tokens || {};
const missing = need.filter((k) => typeof have[k] !== 'string' || have[k].length === 0);
if (missing.length) {
    console.error('الثيم ناقص tokens: ' + missing.join(' · '));
    process.exit(1);
}
if (!theme.id || !/^[a-z0-9][a-z0-9_-]{1,40}$/.test(theme.id)) {
    console.error('معرّف الثيم مش صالح: ' + theme.id);
    process.exit(1);
}
if (!theme.title_ar || !String(theme.title_ar).trim()) {
    console.error('الثيم مالوش اسم عربي');
    process.exit(1);
}

const bytes = Buffer.byteLength(themeText, 'utf8');
const sha = createHash('sha256').update(themeText, 'utf8').digest('hex');

const body = [
    'format 1',
    'id ' + id,
    'type design',
    'version ' + version,
    'min_platform ' + minPlatform,
    'file ' + basename(themePath) + ' ' + bytes + ' ' + sha,
    '',
].join('\n');

const sig = createSign('sha256').update(body, 'utf8').sign(readFileSync(keyPath, 'utf8'), 'base64');
const manifest = body + 'signature ' + sig + '\n';

mkdirSync(outDir, { recursive: true });
writeFileSync(join(outDir, basename(themePath)), themeText);
writeFileSync(join(outDir, 'manifest.txt'), manifest);

console.log('الحزمة اتبنت في ' + outDir);
console.log('  المعرّف: ' + id + ' · النسخة ' + version + ' · أقل تطبيق ' + minPlatform);
console.log('  الملف: ' + basename(themePath) + ' · ' + bytes + ' بايت · ' + sha.slice(0, 12) + '…');
console.log('  التوقيع: ' + sig.length + ' حرف base64');
