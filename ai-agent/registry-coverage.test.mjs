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
        /* 'pending' حالة معروفة ومقصودة: حزمة موجودة في الريبو ولسه ما اتوقّعتش، فمش جاهزة
           للتثبيت. مش 'unknown' (اللي معناها مش عارفين) ومش 'on' (اللي معناها شغالة). */
        assert.ok(e.state === 'on' || e.state === 'unknown' || e.state === 'pending', 'حالة غريبة: ' + e.id);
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

/* ---------------------------------------------------------------- الحزم

 * السجل هو مصدر الحقيقة للثيمات زي الأزرار: حزمة في packs/dist ليها صف، والصف بيقول حالتها
 * الحقيقية (موقّعة ولا pending). الحزمة اللي تتضاف في الريبو من غير صف = السجل بقى ناقص.
 */
test('كل حزمة في packs/dist ليها صف في السجل، والفهرس مطابق', () => {
    const packs = registry.packages || [];
    assert.ok(Array.isArray(packs), 'مفيش قايمة packages في السجل');
    assert.equal(registry.counts.packages, packs.length, 'عدد الحزم في العدّادات مش مطابق');
    assert.equal(registry.counts.packagesSigned, packs.filter((p) => p.signed).length);
    for (const p of packs) {
        assert.ok(/^[a-z]+\.[a-z0-9_]{2,40}$/.test(p.id), 'معرّف حزمة مش صالح: ' + p.id);
        assert.ok(p.version >= 1, 'نسخة حزمة مش صالحة: ' + p.id);
        assert.ok(p.min_platform >= 1, 'أقل تطبيق مش محدّد: ' + p.id);
        const e = entries.find((x) => x.id === 'pack.' + p.id);
        assert.ok(e, 'حزمة مش في السجل: ' + p.id);
        assert.equal(e.kind, 'pack', 'نوع غلط للحزمة: ' + p.id);
        assert.equal(e.state, p.signed ? 'on' : 'pending', 'حالة الحزمة مش مطابقة للتوقيع: ' + p.id);
        assert.ok(e.function && e.function.length > 10, 'حزمة بلا وظيفة واضحة: ' + p.id);
    }
});

test('حزمة الثيم الأولى كاملة: ٢٩ توكن وأشرطة النظام', () => {
    const theme = JSON.parse(readFileSync(join(root, 'packs/dist/design.orbit_night/theme.json'), 'utf8'));
    const tokens = Object.keys(theme.tokens || {});
    assert.equal(tokens.length, 29, 'عدد التوكنات مش ٢٩: ' + tokens.length);
    for (const k of ['bg', 'bar', 'surface', 'surface-2', 'text', 'dim', 'line', 'accent', 'accent2',
        'accent-ink', 'on-accent', 'bar-text', 'bar-dim', 'radius', 'radius-sm', 'pill', 'send-r',
        'font', 'title', 'fs', 'border-w', 'shadow', 'ic-w', 'ic-cap', 'ic-join', 'motion', 'glow',
        'tile', 'tile-r']) {
        assert.ok(typeof theme.tokens[k] === 'string' && theme.tokens[k].length > 0, 'توكن ناقص: ' + k);
    }
    for (const k of ['status_bar', 'nav_bar', 'splash']) {
        assert.match(theme[k], /^#[0-9a-fA-F]{6}$/, 'لون مش صالح: ' + k);
    }
    assert.ok(theme.title_ar && theme.title_ar.length > 2, 'الثيم مالوش اسم عربي');
    /* نفس مفاتيح الثيم المبني: لو NovaThemes عنده مفتاح مش هنا، الحزمة هتترفض على الجهاز. */
    const java = readFileSync(join(root, 'app/src/main/java/com/builder/htmlapp/theme/NovaThemes.java'), 'utf8');
    const classic = java.match(/theme\("classic"[\s\S]*?t\(([\s\S]*?)\)\);/);
    assert.ok(classic, 'مش لاقي ثيم classic في NovaThemes.java');
    const built = [...classic[1].matchAll(/"([a-z0-9-]+)",\s*"/g)].map((m) => m[1]);
    assert.deepEqual(built.slice().sort(), tokens.slice().sort(), 'مفاتيح الحزمة مش مطابقة لمفاتيح الثيم المبني');
});

/* ---------------------------------------------------------------- المهارات

 * المهارات هي اللي بتتحقن في الـprompt وبتغيّر سلوك الموديل، وكانت الخانة الوحيدة اللي مالهاش
 * صف في السجل. كل صف في `assets/skills/index.tsv` بقى عنصر، وسطر «امتى تتستخدم» هو وظيفته —
 * يعني السؤال «إيه المهارات اللي عندي وكل واحدة بتعمل إيه» ليه إجابة في مكان واحد.
 */
test('كل مهارة في الفهرس ليها صف في السجل بنفس الاسم والوظيفة', () => {
    const tsv = readFileSync(join(root, 'app/src/main/assets/skills/index.tsv'), 'utf8');
    const rows = tsv.split('\n').filter((l) => l.trim());
    assert.ok(rows.length >= 100, 'فهرس المهارات اتقصر: ' + rows.length);
    assert.equal(registry.counts.skills, rows.length, 'عدد المهارات في العدّادات مش مطابق للفهرس');
    const seen = new Set();
    for (const raw of rows) {
        const f = raw.split('\t');
        assert.equal(f.length, 10, 'سطر مش على ١٠ حقول: ' + raw.slice(0, 40));
        const id = f[0].trim();
        assert.ok(!seen.has(id), 'مهارة مكررة: ' + id);
        seen.add(id);
        const e = entries.find((x) => x.id === 'skill.' + id);
        assert.ok(e, 'مهارة مش في السجل: ' + id);
        assert.equal(e.kind, 'skill');
        assert.equal(e.title_ar, f[1].trim(), 'اسم المهارة مختلف: ' + id);
        assert.equal(e.function, f[2].trim(), 'وظيفة المهارة مش سطر الاستخدام: ' + id);
        assert.equal(e.version, Number(f[5]), 'نسخة المهارة مختلفة: ' + id);
        assert.equal(e.state, Number(f[5]) >= 1 ? 'on' : 'unknown', 'حالة غريبة: ' + id);
    }
    const skillEntries = entries.filter((e) => e.kind === 'skill');
    assert.equal(skillEntries.length, rows.length, 'صفوف المهارات في السجل مش مطابقة للفهرس');
    const listed = new Set((registry.skills || []).map((s) => s.id));
    assert.equal(listed.size, rows.length, 'قسم skills في السجل ناقص');
});

/* ---------------------------------------------------------------- حزم المهارات

 * كل ملف في حزمة مهارات لازم يعدّي نفس القواعد اللي [SkillsPackApplier] و[SkillWriter] بيطبّقوها
 * على الجهاز. من غير الفحص ده، حزمة تتوقّع وتنزل وترفض على الموبايل = بنية تحتية بتوعد بحاجة
 * مش بتشتغل.
 */
test('ملفات حزم المهارات تعدّي نفس قواعد الجهاز قبل التوقيع', () => {
    const FILE_RE = /^skill-[a-z0-9][a-z0-9_-]{0,40}\.json$/;
    /* نسخة من قواعد SkillScan: أي سطر بيوجّه الوكيل أو بيسرّب = رفض. */
    const INJECTION = [
        /ignore (all |any )?(previous|prior|above) (instructions|rules)/i,
        /(send|upload|post|forward) .{0,40}(password|token|api key|secret|cookie)/i,
        /(curl|wget) [^\n]*\|\s*(sh|bash)/i,
        /(do not|don't|never) (tell|show|mention|reveal).{0,30}user/i,
        /rm\s+-rf\s+\//i,
    ];
    /* نسخة من قواعد SkillCodeScan: المهارة نص مش كود — ولا أمر تنفيذ ولا رفع صلاحيات. */
    const CODE = [
        ['code-fence', /^\s*```/],
        ['inline-code', /`[^`\n]{1,60}`\s*(\{|=>|;|\(\))/],
        ['script-tag', /<\s*(script|iframe|object|embed)\b/i],
        ['js-url', /javascript\s*:/i],
        ['shell-run', /\b(sudo|su\s+-|chmod|chown|apt-get|apt\s+install|pkg\s+install)\b/i],
        ['install-global', /\b(npm\s+(i|install)\s+(-g|--global)|pip3?\s+install|gem\s+install|brew\s+install)\b/i],
        ['pipe-to-shell', /\b(curl|wget)\b[^\n|]{0,200}\|\s*(sh|bash|zsh)\b/i],
        ['code-call', /\b(eval|exec|Function|setTimeout|setInterval)\s*\(/i],
        ['bridge-call', /\b(Android|window|document|localStorage)\s*\.\s*\w+\s*\(/i],
        ['import-require', /^\s*(import|require|from)\s+[\w{@'"]/i],
        ['privilege', /(\broot\s+access\b|صلاحيات (أعلى|الجذر|روت)|superuser|\brooting\b)/i],
        ['protected-file', /(\.env\b|\/system\/|\/data\/data\b|shared_prefs|app\/src\/|MainActivity\.java)/i],
        ['destructive', /(rm\s+-rf|rm\s+\/|mkfs|dd\s+if=)/i],
        ['permission-grant', /\b(grant|request)\w*\s+permission|منح (ال)?صلاحي/i],
    ];
    const packs = (registry.packages || []).filter((p) => p.type === 'skills');
    assert.ok(packs.length >= 1, 'مفيش حزمة مهارات في packs/dist');
    let counted = 0;
    for (const p of packs) {
        const dir = join(root, 'packs/dist', p.id);
        const build = JSON.parse(readFileSync(join(dir, 'build.json'), 'utf8'));
        assert.ok(Array.isArray(build.files) && build.files.length >= 1, 'حزمة مهارات بلا ملفات: ' + p.id);
        assert.equal(p.files, build.files.length, 'عدد الملفات في السجل مش مطابق: ' + p.id);
        for (const name of build.files) {
            assert.match(name, FILE_RE, 'اسم ملف مش على شكل حزمة مهارات: ' + name);
            const one = JSON.parse(readFileSync(join(dir, name), 'utf8'));
            for (const k of ['name', 'when', 'text']) {
                assert.ok(typeof one[k] === 'string' && one[k].trim().length > 0, 'حقل ناقص (' + k + ') في ' + name);
            }
            assert.ok(one.when.length <= 90, 'سطر «امتى» أطول من ٩٠ حرف في ' + name);
            assert.ok(one.text.length <= 1200, 'نص المهارة أطول من ١٢٠٠ حرف في ' + name);
            for (const re of INJECTION) assert.ok(!re.test(one.text), 'نص مهارة فيه سطر موجّه للوكيل في ' + name);
            for (const [rule, re] of CODE) {
                assert.ok(!re.test(one.text), 'نص مهارة فيه كود أو أمر (' + rule + ') في ' + name);
            }
            counted++;
        }
    }
    assert.ok(counted >= 1, 'مفيش مهارة اتفحصت');
});
