#!/usr/bin/env node
/* توقيع حزم packs/dist + بناء الفهرس اللي التطبيق بيقرا منه.
 *
 * كل حزمة في `packs/dist/<id>/` فيها `build.json` (id · version · min_platform · files) وملفاتها.
 * السكربت بيقرا الملفات، بيحسب الحجم والبصمة، بيكتب `manifest.txt` موقّع، وبعدين بيكتب
 * `packs/dist/index.json` اللي بيقول إيه المتاح وإيه أحدث نسخة لكل حزمة.
 *
 * المفتاح: من `--key <pem>` أو من السرّ `PKG_SIGNING_KEY`. **مفيش توقيع بالمفتاح الغلط**:
 * لو المفتاح مش موجود السكربت بيوقف بكود 1 ومابيكتبش حزمة نص-نص.
 *
 * الاستخدام:
 *   node scripts/pkg-sign-dist.mjs                     # بيوقّع كل الحزم ويبني الفهرس
 *   node scripts/pkg-sign-dist.mjs --check             # بيتأكد إن كل حزمة موقّعة ومطابقة، وبيفشل لو لأ
 */
import { createHash, createSign, createPublicKey, createVerify } from 'node:crypto';
import { existsSync, mkdirSync, readFileSync, readdirSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';

const CHECK = process.argv.includes('--check');
const DIST = 'packs/dist';

function flag(name, fallback) {
    const i = process.argv.indexOf('--' + name);
    return i >= 0 && process.argv[i + 1] ? process.argv[i + 1] : fallback;
}

function privateKey() {
    const path = flag('key', '');
    if (path) {
        if (!existsSync(path)) throw new Error('مفيش مفتاح في ' + path);
        return readFileSync(path, 'utf8');
    }
    const env = process.env.PKG_SIGNING_KEY || '';
    if (!env.trim()) {
        throw new Error(
            'مفيش مفتاح توقيع: حط السرّ PKG_SIGNING_KEY (أو --key <pem>). ' +
            'مفيش حزمة بتتنشر من غير توقيع — التطبيق بيرفض الموقّع بمفتاح غلط، والسرّ مش بيتكتب في الريبو.'
        );
    }
    return env.includes('BEGIN') ? env : Buffer.from(env, 'base64').toString('utf8');
}

function publicB64Of(keyPem) {
    const pub = createPublicKey(keyPem);
    return pub.export({ type: 'spki', format: 'der' }).toString('base64');
}

function bodyOf(build, files) {
    const lines = ['format 1', 'id ' + build.id, 'type ' + build.id.split('.')[0],
        'version ' + build.version, 'min_platform ' + build.min_platform];
    for (const p of build.permissions || []) lines.push('permission ' + p);
    for (const d of build.deps || []) lines.push('dep ' + d.id + ' ' + d.minVersion);
    for (const f of files) lines.push('file ' + f.name + ' ' + f.bytes + ' ' + f.sha256);
    return lines.join('\n') + '\n';
}

function splitBody(text) {
    const lines = String(text).replace(/\r\n/g, '\n').split('\n');
    let at = -1;
    for (let i = 0; i < lines.length; i++) {
        if (lines[i].trimStart().startsWith('signature ')) {
            if (at >= 0) throw new Error('أكتر من سطر توقيع');
            at = i;
        }
    }
    if (at < 0) return { body: lines.join('\n').endsWith('\n') ? lines.join('\n') : lines.join('\n') + '\n', signature: '' };
    return { body: lines.slice(0, at).join('\n') + '\n', signature: lines[at].trim().slice('signature '.length).trim() };
}

if (!existsSync(DIST)) {
    console.error('مفيش ' + DIST);
    process.exit(1);
}

const dirs = readdirSync(DIST, { withFileTypes: true }).filter((e) => e.isDirectory()).map((e) => e.name).sort();
const index = { schema: 1, packages: [] };
let key = null;
let failures = 0;

for (const dir of dirs) {
    const base = join(DIST, dir);
    const buildPath = join(base, 'build.json');
    if (!existsSync(buildPath)) {
        console.error('FAIL: ' + dir + ' مفيهاش build.json');
        failures++;
        continue;
    }
    const build = JSON.parse(readFileSync(buildPath, 'utf8'));
    if (build.id !== dir) {
        console.error('FAIL: ' + dir + ' معرّفها في build.json مختلف: ' + build.id);
        failures++;
        continue;
    }
    const names = build.files || [];
    if (!names.length) {
        console.error('FAIL: ' + dir + ' مفيهاش ملفات');
        failures++;
        continue;
    }
    const files = names.map((name) => {
        const p = join(base, name);
        if (!existsSync(p)) throw new Error('FAIL: ' + dir + ' ناقصة ملف: ' + name);
        const bytes = readFileSync(p);
        return { name, bytes: bytes.length, sha256: createHash('sha256').update(bytes).digest('hex') };
    });
    const body = bodyOf(build, files);
    const manifestPath = join(base, 'manifest.txt');

    if (CHECK) {
        if (!existsSync(manifestPath)) {
            console.error('FAIL: ' + dir + ' مفيهاش manifest.txt موقّع');
            failures++;
            continue;
        }
        const { body: signedBody, signature } = splitBody(readFileSync(manifestPath, 'utf8'));
        if (!signature) {
            console.error('FAIL: ' + dir + ' manifest بدون توقيع');
            failures++;
            continue;
        }
        if (signedBody !== body) {
            console.error('FAIL: ' + dir + ' البيان الموقّع مش مطابق للملفات الحالية — أعد التوقيع');
            failures++;
            continue;
        }
        index.packages.push({ id: build.id, type: build.id.split('.')[0], version: build.version, min_platform: build.min_platform, files: files.map((f) => ({ name: f.name, bytes: f.bytes, sha256: f.sha256 })) });
        continue;
    }

    key = key || privateKey();
    const sig = createSign('sha256').update(body, 'utf8').sign(key, 'base64');
    writeFileSync(manifestPath, body + 'signature ' + sig + '\n');
    /* بنتحقق بعد الكتابة بنفس المفتاح: الكتابة اللي مش متحققة ادعاء. */
    const ok = createVerify('sha256').update(body, 'utf8').verify(createPublicKey(key), Buffer.from(sig, 'base64'));
    if (!ok) {
        console.error('FAIL: ' + dir + ' التوقيع اللي اتكتب مش بيتحقق');
        failures++;
        continue;
    }
    console.log('اتوقّع: ' + build.id + ' v' + build.version + ' (' + files.length + ' ملف)');
    index.packages.push({ id: build.id, type: build.id.split('.')[0], version: build.version, min_platform: build.min_platform, files: files.map((f) => ({ name: f.name, bytes: f.bytes, sha256: f.sha256 })) });
}

if (failures) {
    console.error('فشل ' + failures + ' حزمة');
    process.exit(1);
}

if (CHECK) {
    const current = existsSync(join(DIST, 'index.json')) ? readFileSync(join(DIST, 'index.json'), 'utf8') : '';
    const next = JSON.stringify(index, null, 2) + '\n';
    if (current !== next) {
        console.error('FAIL: packs/dist/index.json مش مطابق للحزم');
        process.exit(1);
    }
    console.log('حزم packs/dist: ' + index.packages.length + ' كلها موقّعة ومطابقة');
    process.exit(0);
}

mkdirSync(DIST, { recursive: true });
writeFileSync(join(DIST, 'index.json'), JSON.stringify(index, null, 2) + '\n');
console.log('الفهرس: ' + index.packages.length + ' حزمة · المفتاح العام: ' + publicB64Of(key));
