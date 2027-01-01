/* تست السجل: السجل بيغطي كل عنصر في الصفحة، وما بيتغيّرش من غير ما حد ياخد باله.
 *
 * التشغيل: node --test ai-agent/registry-coverage.test.mjs
 *
 * اللي بيتأكد منه فعليًا:
 *  ١. السجل المولّد مطابق للكود (بيشغّل scripts/gen-registry.mjs --check) — يعني مفيش زرار
 *     اتضاف أو اتشال والسجل سايب.
 *  ٢. كل <button> وكل صف قابل للضغط في الصفحة ليه صف واحد في السجل، ومفيش صف بلا عنصر.
 *  ٣. كل أداة معلنة وكل جسر مسجّل وكل صلاحية في المانيفست ليها صف.
 *  ٤. مفيش معرّف مكرر، ومفيش عنصر بلا وظيفة، وكل صف فيه الحقول اللي السجل اتعرّف بيها.
 *  ٥. الأزرار اللي مالهاش id في الصفحة (١٣٥ زرار) ليها معرّف مثبّت في registry/button-ids.json.
 *
 * اللي مابيتأكدش منه: إن الزرار بيعمل اللي المفروض يعمله على الموبايل. ده محتاج جهاز.
 */
import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import test from 'node:test';

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, '..');
const page = readFileSync(join(here, 'index.html'), 'utf8');
const registry = JSON.parse(readFileSync(join(root, 'app/src/main/assets/nova-registry.json'), 'utf8'));
const pins = JSON.parse(readFileSync(join(root, 'registry/button-ids.json'), 'utf8'));

const entries = registry.entries;
const pageButtons = entries.filter((e) => e.surface === 'page' && (e.kind === 'button' || e.kind === 'row'));

function lineOf(text, index) {
    return text.slice(0, index).split('\n').length;
}

test('السجل مطابق للكود — مفيش عنصر اتغيّر والسجل سايب', () => {
    const out = execFileSync(process.execPath, ['scripts/gen-registry.mjs', '--check'], { cwd: root, encoding: 'utf8' });
    assert.match(out, /registry ok/);
});

test('كل زرار في الصفحة ليه صف، وكل صف ليه زرار', () => {
    const domLines = [];
    for (const m of page.matchAll(/<button\b([^>]*)>([\s\S]*?)<\/button>/g)) domLines.push(lineOf(page, m.index));
    for (const m of page.matchAll(/<div class="row"[^>]*?onclick="[^"]+"/g)) domLines.push(lineOf(page, m.index));
    const regLines = pageButtons.map((e) => Number(e.line));
    const missing = domLines.filter((l) => !regLines.includes(l));
    const extra = regLines.filter((l) => !domLines.includes(l));
    assert.deepEqual(missing, [], 'عناصر في الصفحة مش في السجل');
    assert.deepEqual(extra, [], 'صفوف في السجل مالهاش عنصر في الصفحة');
    assert.equal(domLines.length, regLines.length, 'العدد مش متطابق');
});

test('كل أداة معلنة للموديل ليها صف بمعرّف tool.', () => {
    const i = page.indexOf('var TOOLS=[{function_declarations:[');
    const j = page.indexOf(']}];', i);
    const declared = [...page.slice(i, j).matchAll(/\{name:'([a-z_0-9]+)'/g)].map((m) => m[1]);
    assert.ok(declared.length > 90, 'قايمة الأدوات اتقصرت: ' + declared.length);
    for (const name of declared) {
        const e = entries.find((x) => x.id === 'tool.' + name);
        assert.ok(e, 'أداة مش في السجل: ' + name);
        assert.ok(e.function && e.function.length > 3, 'أداة بلا وظيفة: ' + name);
    }
});

test('كل جسر مسجّل وكل صلاحية في المانيفست ليهم صف', () => {
    const main = readFileSync(join(root, 'app/src/main/java/com/builder/htmlapp/MainActivity.java'), 'utf8')
        .replace(/\/\*[\s\S]*?\*\//g, '')
        .replace(/\/\/[^\n]*/g, '');
    /* عدد النداءات = عدد صفوف الجسور. ده بيمسك جسر اتضاف أو اتشال من غير ما السجل يتولّد
       من جديد، من غير ما التست يعيد كتابة ماسح المولّد (وماسح مكتوب مرتين بيختلف يوم). */
    const calls = [...main.matchAll(/addJavascriptInterface\(/g)].length;
    const rows = entries.filter((e) => e.kind === 'bridge');
    assert.ok(calls >= 18, 'الجسور اتقصرت في الملف: ' + calls);
    assert.equal(rows.length, calls, 'عدد صفوف الجسور مش مطابق لعدد النداءات');
    for (const b of rows) {
        assert.ok(b.function && b.function.length > 3, 'جسر بلا وصف: ' + b.id);
        const name = b.id.replace('bridge.', '');
        assert.ok(main.includes('"' + name + '"'), 'اسم الجسر مش في الملف: ' + name);
    }

    const manifest = readFileSync(join(root, 'app/src/main/AndroidManifest.xml'), 'utf8');
    const perms = new Set([...manifest.matchAll(/<uses-permission[^>]*android:name="([\w.]+)"/g)]
        .map((m) => m[1].split('.').pop()));
    assert.ok(perms.size >= 29, 'الصلاحيات اتقصرت: ' + perms.size);
    for (const p of perms) assert.ok(entries.find((e) => e.id === 'perm.' + p), 'صلاحية مش في السجل: ' + p);
});

test('مفيش معرّف مكرر ومفيش عنصر بلا وظيفة', () => {
    const seen = new Set();
    for (const e of entries) {
        assert.ok(!seen.has(e.id), 'معرّف مكرر: ' + e.id);
        seen.add(e.id);
        assert.ok(e.id.includes('.'), 'معرّف مش على الشكل: ' + e.id);
        assert.notEqual(e.state, 'broken', 'عنصر بلا تنفيذ: ' + e.id);
    }
});

test('كل صف فيه الحقول اللي السجل اتعرّف بيها', () => {
    for (const e of entries) {
        assert.ok(e.id && e.kind && e.surface, 'صف ناقص: ' + JSON.stringify(e).slice(0, 80));
        assert.ok(e.title_ar !== undefined && e.owner && e.function, 'صف ناقص: ' + e.id);
        assert.ok(Number.isInteger(e.version) && e.version >= 1, 'نسخة مش صالحة: ' + e.id);
        assert.ok(Array.isArray(e.permissions) && Array.isArray(e.test_refs), 'حقول ناقصة: ' + e.id);
        assert.ok(e.state === 'on' || e.state === 'unknown', 'حالة غريبة: ' + e.id);
    }
});

test('الأزرار اللي مالهاش id ليها معرّف مثبّت', () => {
    const ids = Object.values(pins.buttons);
    assert.ok(ids.length >= 100, 'المعرّفات المثبّتة اتقصرت: ' + ids.length);
    assert.equal(new Set(ids).size, ids.length, 'معرّف مثبّت مكرر');
    for (const id of ids) assert.ok(entries.find((e) => e.id === id), 'معرّف مثبّت بلا صف في السجل: ' + id);
});

test('جسر السجل موجود في العقد اللي الصفحة بتشوفه', () => {
    const android = entries.find((e) => e.id === 'bridge.Android');
    assert.ok(android, 'جسر Android مش في السجل');
    assert.ok((android.members || []).includes('registry'), 'registry() مش في جسر Android');
    assert.ok((android.members || []).includes('registryEntry'), 'registryEntry() مش في جسر Android');
    assert.ok((android.members || []).includes('readAsset'), 'readAsset اختفى من الجسر');
});

test('الأعداد المكتوبة في الملف مطابقة للصفوف', () => {
    assert.equal(registry.counts.entries, entries.length);
    assert.equal(registry.counts.broken, entries.filter((e) => e.state === 'broken').length);
    assert.equal(registry.counts.duplicateIds, 0);
});
