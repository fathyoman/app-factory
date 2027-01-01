#!/usr/bin/env node
/* مفاتيح توقيع الحزم — برّه التطبيق.
 *
 * السبب: مفتاح الحزم منفصل عن مفتاح الـAPK بقرار فا (١ يناير ٢٠٢٧): لو مفتاح الحزم اتسرّب،
 * اللي يقدر يعمله هو حزمة مزوّرة، مش نسخة تطبيق كاملة. والمفتاح الخاص ما بيعدّيش على الشات
 * ولا على الكود: بيتولّد هنا، بيتحفظ سرّ في GitHub Actions، والتطبيق بيشيل المفتاح العام بس.
 *
 * الاستخدام:
 *   node scripts/pkg-key.mjs generate [--out keys/pkg-signing.pem]
 *   node scripts/pkg-key.mjs sign <manifest.txt> [--key keys/pkg-signing.pem]
 *   node scripts/pkg-key.mjs verify <manifest.txt> [--pub <base64>]
 *
 * اللي بيطبعه: `generate` بيطبع **المفتاح العام** بس (base64 SPKI) — ده اللي بيتحط في
 * PkgSign.PINNED_PUBLIC_KEY. المفتاح الخاص بيتكتب في ملف بصلاحية 600 ومابيتطبعش أبدًا.
 */
import { createPublicKey, createSign, createVerify, generateKeyPairSync } from 'node:crypto';
import { chmodSync, readFileSync, writeFileSync, existsSync, mkdirSync } from 'node:fs';
import { dirname, join } from 'node:path';

const args = process.argv.slice(2);
const cmd = args[0] || '';

function flag(name, fallback) {
    const i = args.indexOf('--' + name);
    return i >= 0 && args[i + 1] ? args[i + 1] : fallback;
}

/* الجسم = كل اللي قبل سطر التوقيع بالحرف، زائد سطر جديد. نفس قاعدة PkgManifests.parse:
   التوقيع بيتحسب على البايتات دي بالظبط، فأي إعادة تنسيق بتكسر التوقيع. */
function splitBody(text) {
    const lines = String(text).replace(/\r\n/g, '\n').split('\n');
    let at = -1;
    for (let i = 0; i < lines.length; i++) {
        if (lines[i].trimStart().startsWith('signature ')) {
            if (at >= 0) throw new Error('البيان فيه أكتر من سطر توقيع');
            at = i;
        }
    }
    if (at < 0) return { body: lines.join('\n').endsWith('\n') ? lines.join('\n') : lines.join('\n') + '\n', signature: '' };
    const body = lines.slice(0, at).join('\n') + '\n';
    const signature = lines[at].trim().slice('signature '.length).trim();
    return { body, signature };
}

if (cmd === 'generate') {
    const out = flag('out', join('keys', 'pkg-signing.pem'));
    if (existsSync(out)) {
        console.error('الملف موجود بالفعل: ' + out + ' — مفتاح الحزم مابيتولّدش مرتين، كل الحزم القديمة هتبقى مرفوضة.');
        process.exit(1);
    }
    const { privateKey, publicKey } = generateKeyPairSync('ec', { namedCurve: 'prime256v1' });
    const pem = privateKey.export({ type: 'pkcs8', format: 'pem' });
    mkdirSync(dirname(out), { recursive: true });
    writeFileSync(out, pem, { mode: 0o600 });
    chmodSync(out, 0o600);
    const pub = publicKey.export({ type: 'spki', format: 'der' }).toString('base64');
    console.log('المفتاح الخاص اتكتب في ' + out + ' (600) — مابيتطبعش، ومايتحطّش في الريبو.');
    console.log('المفتاح العام (بيتحط في PkgSign.PINNED_PUBLIC_KEY):');
    console.log(pub);
    process.exit(0);
}

if (cmd === 'sign') {
    const file = args[1];
    if (!file || !existsSync(file)) {
        console.error('محتاج مسار البيان: node scripts/pkg-key.mjs sign <manifest.txt>');
        process.exit(1);
    }
    const keyPath = flag('key', join('keys', 'pkg-signing.pem'));
    if (!existsSync(keyPath)) {
        console.error('مفيش مفتاح خاص في ' + keyPath + ' — ولّد واحد بـgenerate (أو حط السرّ في الـCI).');
        process.exit(1);
    }
    const { body } = splitBody(readFileSync(file, 'utf8'));
    const key = readFileSync(keyPath, 'utf8');
    const sig = createSign('sha256').update(body, 'utf8').sign(key, 'base64');
    writeFileSync(file, body + 'signature ' + sig + '\n');
    console.log('اتوقّع: ' + file + ' (' + sig.length + ' حرف base64)');
    process.exit(0);
}

if (cmd === 'verify') {
    const file = args[1];
    if (!file || !existsSync(file)) {
        console.error('محتاج مسار البيان');
        process.exit(1);
    }
    const pub = flag('pub', '');
    if (!pub) {
        console.error('محتاج --pub <base64> (المفتاح العام)');
        process.exit(1);
    }
    const { body, signature } = splitBody(readFileSync(file, 'utf8'));
    if (!signature) {
        console.error('البيان مالوش توقيع');
        process.exit(1);
    }
    /* المفتاح العام هنا DER خام، فلازم يتقرا كـSPKI قبل ما يتحط في التحقق. */
    let key;
    try {
        key = createPublicKey({ key: Buffer.from(pub, 'base64'), format: 'der', type: 'spki' });
    } catch (e) {
        console.error('المفتاح العام مش SPKI صالح: ' + e.message);
        process.exit(1);
    }
    const ok = createVerify('sha256').update(body, 'utf8').verify(key, Buffer.from(signature, 'base64'));
    console.log(ok ? 'التوقيع سليم' : 'التوقيع مش مطابق');
    process.exit(ok ? 0 : 1);
}

console.error('الاستخدام: generate | sign <manifest> | verify <manifest> --pub <base64>');
process.exit(2);
