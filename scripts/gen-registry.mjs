// سجل نوفا: مصدر واحد لكل عنصر في التطبيق، متولّد من الكود مش مكتوب بإيد.
//
// اللي بيعمله: بيقرا الصفحة (ai-agent/index.html)، وجسور MainActivity، وشل كوتلن
// (nativeui)، والمانيفست، وسجل الثيمات، وبيكتب ملف واحد: app/src/main/assets/nova-registry.json.
// الصفحة بتقراه بـAndroid.readAsset، والشل بيقراه من الأصول — يعني الاتنين بيقروا نفس الملف.
//
// اللي ما بيعملهوش: ما بيفهمش الكود. كل عنصر بياخده من نمط ثابت (id، onclick، إسناد onclick
// في JS، اسم أداة، مفتاح تخزين، اسم جسر، صلاحية، مكوّن في المانيفست)، وبيحط مكانه file:line.
//
// المعرّف الثابت: الأزرار اللي مالهاش id في الصفحة بتاخد معرّف من registry/button-ids.json
// المثبّت (pinned). الملف ده بيتولّد مرة ويتكتب في الريبو، وبعد كده **هو المرجع**: لو زرار
// اتغيّر أو اتشال، الأداة بتقول كده وبتفشل في --check بدل ما تعيد تسمية حاجة بصمت.
//
// التشغيل: node scripts/gen-registry.mjs [--check]
//   --check  يقارن الملفات المولّدة باللي في الريبو ويفشل لو مختلفين (بيتنده من التست).

import { readFileSync, writeFileSync, existsSync, readdirSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const root = resolve(join(here, '..'));
const CHECK = process.argv.includes('--check');

const OUT = 'app/src/main/assets/nova-registry.json';
const PINS = 'registry/button-ids.json';

const read = (p) => readFileSync(join(root, p), 'utf8');
const has = (p) => existsSync(join(root, p));
const lineOf = (text, index) => text.slice(0, index).split('\n').length;
const stripTags = (t) => t.replace(/<[^>]*>/g, ' ').replace(/&[a-z#0-9]+;/gi, ' ').replace(/\s+/g, ' ').trim();
const slug = (s) => String(s || '').toLowerCase().replace(/[^a-z0-9]+/g, '_').replace(/^_+|_+$/g, '').slice(0, 40);

/* ---------------------------------------------------------------- الصفحة */

const pagePath = 'ai-agent/index.html';
const page = read(pagePath);

/* الشاشات: أي عنصر id على نمط *Box/*Panel/*Sheet/*Screen/*Overlay/*Modal/*Menu/*Dialog/*Page،
   وأي دالة openX بتقرا getElementById — نفس القاعدة اللي الخريطة (gen-selfmap) بتستخدمها،
   عشان السجل والخريطة ما يختلفوش على «إيه الشاشة». */
const SCREEN_RE = /id="([A-Za-z][A-Za-z0-9_-]*(?:Box|Panel|Sheet|Screen|Overlay|Modal|Menu|Dialog|Page))"/g;
const screenMarks = [];
for (const m of page.matchAll(SCREEN_RE)) {
    if (!screenMarks.some((s) => s.id === m[1])) screenMarks.push({ id: m[1], at: m.index });
}
for (const m of page.matchAll(/function (open[A-Z][A-Za-z]*)\(/g)) {
    const body = page.slice(m.index, m.index + 700);
    const idm = body.match(/getElementById\(['"]([\w-]+)['"]\)/);
    if (!idm) continue;
    if (screenMarks.some((s) => s.id === idm[1])) continue;
    const at = page.indexOf('id="' + idm[1] + '"');
    screenMarks.push({ id: idm[1], at: at >= 0 ? at : m.index, opensWith: m[1] });
}
screenMarks.sort((a, b) => a.at - b.at);

const AR_SCREEN = {
    main: 'الشاشة الرئيسية', settings: 'الإعدادات', drawer: 'القائمة الجانبية',
    vsPanel: 'حالة الأصوات', vlPanel: 'قايمة الأصوات', nvStBox: 'المساحة والتخزين',
    forgePage: 'صناعة الأدوات', toolPage: 'صفحة الأداة', skPage: 'المهارات',
    selfOwnerBox: 'المكتبة والممنوع', memPage: 'الذاكرة', camBox: 'الكاميرا',
    brPage: 'جسر الأجهزة', brAdvBox: 'الإقران والاتصال اليدوي', bkPage: 'الموافقات',
    dgBox: 'ملخص اليوم', camVid: 'شاشة الكاميرا', live: 'الشاشة الحية',
};

/* مين صاحب الزرار: أقرب شاشة قبله في الملف، واللي قبل أي شاشة → الشاشة الرئيسية. */
function ownerScreen(at) {
    let owner = 'main';
    for (const s of screenMarks) if (s.at <= at) owner = s.id;
    return owner;
}

/* الأزرار: <button …> + الصفوف القابلة للضغط (div.row) — نفس اللي الخريطة بتعدّه زرار. */
function collectButtons() {
    const out = [];
    for (const m of page.matchAll(/<button\b([^>]*)>([\s\S]*?)<\/button>/g)) {
        const attrs = m[1];
        const idRaw = (attrs.match(/id="([^"]+)"/) || [])[1] || '';
        const cls = (attrs.match(/class="([^"]+)"/) || [])[1] || '';
        const inline = (attrs.match(/onclick="([^"]+)"/) || [])[1] || '';
        const aria = (attrs.match(/aria-label="([^"]+)"/) || [])[1] || '';
        const title = (attrs.match(/title="([^"]+)"/) || [])[1] || '';
        const inner = stripTags(m[2]);
        const label = aria || title || inner;
        out.push({ id: idRaw, cls, inline, label, line: lineOf(page, m.index), at: m.index, kindOf: 'button' });
    }
    for (const m of page.matchAll(/<div class="row"[^>]*?onclick="([^"]+)"[^>]*>/g)) {
        const after = page.slice(m.index, m.index + 900);
        const t = (after.match(/<div class="t">([^<]+)<\/div>/) || [])[1] || '';
        out.push({ id: '', cls: 'row', inline: m[1], label: stripTags(t), line: lineOf(page, m.index), at: m.index, kindOf: 'row' });
    }
    out.sort((a, b) => a.at - b.at);
    return out;
}

/* مين بينفّذ الزرار فعلًا. تلات طرق موجودة في الصفحة، والتلاتة لازم تتحسب:
   ١. onclick="…" في الـHTML.
   ٢. getElementById('x').onclick = … في JS (الأزرار اللي مالهاش onclick مكتوب).
   ٣. querySelector('.cls').onclick = … للأزرار اللي بتتولد جوّه نص HTML. */
/* مين بينفّذ الزرار فعلًا. أربع طرق موجودة في الصفحة، وكلها تنفيذ حقيقي:
   ١. onclick="…" في الـHTML.
   ٢. getElementById('x').onclick = … في JS.
   ٣. var v = getElementById('x'); v.onclick = … (إسناد غير مباشر).
   ٤. querySelector('.cls').onclick = … للأزرار اللي بتتولد جوّه نص HTML.
   الدالة المجهولة (function(){}) بتنفّذ برضه، فبتتسجّل «دالة مجهولة» مش «مفيش وظيفة». */
const ANON = 'دالة مجهولة';
const fnOf = (raw) => (raw === 'function' ? ANON : raw);

function resolveHandler(b) {
    if (b.inline) {
        const named = (b.inline.match(/^\s*([A-Za-z_$][\w$]*)\s*\(/) || [])[1];
        return { via: 'inline', fn: named || 'كود مباشر' };
    }
    if (b.id) {
        for (const q of ["'", '"']) {
            const direct = new RegExp('getElementById\\(' + q + b.id + q + '\\)\\s*\\.\\s*onclick\\s*=\\s*(function\\b|[A-Za-z_$][\\w$]*)');
            const m1 = page.match(direct);
            if (m1) return { via: 'js-id', fn: fnOf(m1[1]) };
            /* العنصر الواحد ممكن يتقرا في أكتر من متغيّر (rb للعرض، rt للمستمع) — فبنجرّب كلهم. */
            const indirect = new RegExp('([A-Za-z_$][\\w$]*)\\s*=\\s*document\\.getElementById\\(' + q + b.id + q + '\\)', 'g');
            for (const m2 of page.matchAll(indirect)) {
                const re2 = new RegExp('\\b' + m2[1] + '\\.onclick\\s*=\\s*(function\\b|[A-Za-z_$][\\w$]*)');
                const m3 = page.match(re2);
                if (m3) return { via: 'js-var', fn: fnOf(m3[1]) };
            }
        }
    }
    if (b.cls) {
        const win = page.slice(Math.max(0, b.at - 2000), b.at + 2000);
        for (const cls of b.cls.split(/\s+/).filter(Boolean)) {
            for (const q of ["'", '"']) {
                const re = new RegExp('querySelector\\(' + q + '\\.?' + cls + q + '\\)[\\s\\S]{0,300}?onclick\\s*=\\s*(function\\b|[A-Za-z_$][\\w$]*)');
                const m = win.match(re) || page.match(re);
                if (m) return { via: 'js-class', fn: fnOf(m[1]) };
            }
        }
    }
    return null;
}

/* الأداة: كل اسم في var TOOLS. الوظيفة بتاعتها = فرع name==='x' في التنفيذ. */
const toolsBlock = (() => {
    const i = page.indexOf('var TOOLS=[{function_declarations:[');
    if (i < 0) return '';
    const j = page.indexOf(']}];', i);
    return page.slice(i, j > 0 ? j : i + 80000);
})();
const pageTools = [...toolsBlock.matchAll(/\{name:'([a-z_0-9]+)',description:'((?:[^'\\]|\\.)*)'/g)]
    .map((m) => ({ name: m[1], desc: m[2].replace(/\\'/g, "'") }));

const AR_GROUP = {};
{
    const gi = page.indexOf("{t:'نفسك وقدراتك'");
    const gj = page.indexOf('\n];', gi);
    if (gi > 0 && gj > gi) {
        for (const m of page.slice(gi, gj).matchAll(/\{t:'([^']+)',tools:\[([^\]]*)\]/g)) {
            const names = m[2].split(',').map((x) => x.trim().replace(/^'|'$/g, '')).filter(Boolean);
            for (const n of names) AR_GROUP[n] = m[1];
        }
    }
}

/* الإعدادات: كل مفتاح localStorage بتقراه أو بتكتبه الصفحة. */
const settingsKeys = [...new Set([...page.matchAll(/localStorage\.(?:getItem|setItem|removeItem)\('([^']+)'/g)].map((m) => m[1]))].sort();

/* ---------------------------------------------------------------- الجسور */

const mainJava = 'app/src/main/java/com/builder/htmlapp/MainActivity.java';
const javaSrcRaw = has(mainJava) ? read(mainJava) : '';
/* التعليقات العربية فيها علامات تنصيص (’) بتلخبط ماسح الأقواس، فبتتشال مع الحفاظ على الطول
   عشان أرقام السطور تفضل صح. */
const javaSrc = javaSrcRaw
    .replace(/\/\*[\s\S]*?\*\//g, (m) => m.replace(/[^\n]/g, ' '))
    .replace(/\/\/[^\n]*/g, (m) => m.replace(/[^\n]/g, ' '));

function javaFiles() {
    const out = [];
    const walk = (dir) => {
        for (const e of readdirSync(join(root, dir), { withFileTypes: true })) {
            const rel = dir + '/' + e.name;
            if (e.isDirectory()) walk(rel);
            else if (e.name.endsWith('.java')) out.push(rel);
        }
    };
    walk('app/src/main/java');
    return out;
}

const javaIndex = javaFiles().map((p) => ({ path: p, src: read(p) }));

/* جسور كتير مكتوبة كوتلن (NovaBrain · NovaRecall · NovaApk · AccessApi …). من غير فهرسة
   ملفات kt كانت الجسور دي بتطلع بصفر دالة، والعداد كان بيكذب على العقد. */
function ktFiles() {
    const out = [];
    const walk = (dir) => {
        for (const e of readdirSync(join(root, dir), { withFileTypes: true })) {
            const rel = dir + '/' + e.name;
            if (e.isDirectory()) walk(rel);
            else if (e.name.endsWith('.kt')) out.push(rel);
        }
    };
    walk('app/src/main/java');
    return out;
}
const ktIndex = ktFiles().map((p) => ({ path: p, src: read(p) }));

/* جسم الصنف بالظبط: من غير ده، جسر جوّه MainActivity كان بياخد كل دوال الملف (171 دالة)
   بدل دوال صنفه. */
function classBody(src, cls) {
    const at = src.search(new RegExp('\\b(class|object|interface)\\s+' + cls + '\\b'));
    if (at < 0) return '';
    let i = src.indexOf('{', at);
    if (i < 0) return '';
    let depth = 0;
    for (let j = i; j < src.length; j++) {
        const c = src[j];
        if (c === '{') depth++;
        else if (c === '}') {
            depth--;
            if (depth === 0) return src.slice(i, j + 1);
        }
    }
    return src.slice(i);
}

/* اسم الصنف اللي بيتسجّل كجسر: إما new X(…)، أو متغيّر معرّف فوق بـX name = new X(…). */
function bridgeClass(expr) {
    const direct = expr.match(/new\s+([A-Za-z_$][\w$.]*)\s*\(/);
    if (direct) return direct[1].split('.').pop();
    const varName = expr.trim();
    if (/^[A-Za-z_$][\w$]*$/.test(varName)) {
        const decl = javaSrc.match(new RegExp("\\b([A-Za-z_$][\\w$.]*)\\s+" + varName + "\\s*=\\s*new\\s+([A-Za-z_$][\\w$.]*)\\s*\\("));
        if (decl) return decl[2].split('.').pop();
        /* v = X.get(…) أو v = X.create(…): النوع هو X. */
        const factory = javaSrc.match(new RegExp("\\b([A-Za-z_$][\\w$.]*)\\s+" + varName + "\\s*=\\s*([A-Za-z_$][\\w$.]*)\\.\\w+\\s*\\("));
        if (factory) return factory[2].split('.').pop();
        /* النوع في حقل تاني: private X v; … v = new X(…) */
        const field = javaSrc.match(new RegExp("\\b([A-Za-z_$][\\w$.]*)\\s+" + varName + "\\s*[;=]"));
        if (field) return field[1].split('.').pop();
    }
    return '';
}

const bridges = [];
/* تسجيل الجسر: addJavascriptInterface(<كائن>, "الاسم"). الكائن ممكن يكون new Object() { 157 دالة }
   فمطابقة نصية قصيرة بتفوّته؛ بنمشي الأقواس لحد ما نقفل النداء. */
/* جسم كائن مجهول: من «var v = new Object() {» أو من «new Object() {» جوّه النداء، بمطابقة
   الأقواس المعقوفة (مش الأقواس العادية — نصوص جوه الكائن بتلخبط عدّاد الأقواس). */
function braceBody(src, from) {
    const at = src.indexOf('{', from);
    if (at < 0) return null;
    let depth = 0;
    for (let j = at; j < src.length; j++) {
        const c = src[j];
        /* النصوص بتتفوّت: JSON جوه نص فيه { و} بيقفلوا الكائن بدري. */
        if (c === '"' || c === "'") {
            const q = c;
            j++;
            while (j < src.length && src[j] !== q) {
                if (src[j] === '\\') j++;
                j++;
            }
            continue;
        }
        if (c === '{') depth++;
        else if (c === '}') {
            depth--;
            if (depth === 0) return { body: src.slice(at + 1, j), end: j };
        }
    }
    return null;
}

function anonBody(expr) {
    const name = String(expr || '').trim();
    if (!/^[A-Za-z_$][\w$]*$/.test(name)) return null;
    const at = javaSrc.search(new RegExp('\\b' + name + '\\s*=\\s*new\\s+Object\\(\\)\\s*\\{'));
    if (at < 0) return null;
    const got = braceBody(javaSrc, at);
    return got ? got.body : null;
}

function interfaceCalls(src) {
    const out = [];
    const needle = 'addJavascriptInterface(';
    let i = src.indexOf(needle);
    while (i >= 0) {
        let j = i + needle.length;
        let depth = 1;
        while (j < src.length && depth > 0) {
            const c = src[j];
            if (c === '(') depth++;
            else if (c === ')') depth--;
            else if (c === '"' || c === "'") { const q = c; j++; while (j < src.length && src[j] !== q) { if (src[j] === '\\') j++; j++; } }
            j++;
        }
        let args = src.slice(i + needle.length, j - 1);
        /* كائن مجهول كبير (جسر Android): عدّاد الأقواس العادية بيطول لآخر الملف، فالاسم
           بيتقرا من قفلة الكائن نفسها: } ثم , ثم "الاسم" ثم ). */
        if (args.length > 50000) {
            const rest = src.slice(i + needle.length);
            const tm = rest.match(/}\s*,\s*"([A-Za-z][A-Za-z0-9]*)"\s*\)/);
            if (tm) {
                args = rest.slice(0, tm.index);
                const body = braceBody(rest, 0);
                out.push({ expr: 'new Object()', name: tm[1], at: i, args: body ? body.body : args });
                i = src.indexOf(needle, i + needle.length + tm.index);
                continue;
            }
        }
        /* الاسم هو الوسيط الأخير: نص بين علامتي تنصيص قبل القوس القافل مباشرة. «آخر نص في
           الوسايط» كانت بتاخد نص من جوّه كائن الجسر بدل اسمه. */
        const tail = args.match(/"([A-Za-z][A-Za-z0-9]*)"\s*$/);
        const name = tail ? tail[1] : '';
        const expr = tail ? args.slice(0, tail.index).replace(/,\s*$/, '').trim() : '';
        if (name) out.push({ expr, name, at: i, args });
        i = src.indexOf(needle, j);
    }
    return out;
}
for (const m of interfaceCalls(javaSrc)) {
    const expr = m.expr;
    const name = m.name;
    if (bridges.some((b) => b.name === name)) continue;
    const clsRaw = bridgeClass(expr);
    /* new Object() { … } = كائن مجهول (جسر Android): دواله جوّه النداء نفسه، أو جوّه تعريف
       المتغيّر لو النداء بياخد المتغيّر بس. */
    const cls = clsRaw === 'Object' ? '' : clsRaw;
    let methods = [];
    let where = mainJava + ':' + lineOf(javaSrc, m.at);
    if (!cls) {
        const body = anonBody(expr) || m.args;
        methods = [...body.matchAll(/@JavascriptInterface\s+(?:public\s+)?[\w<>\[\],.?\s]+\s+([A-Za-z_$][\w$]*)\s*\(/g)].map((x) => x[1]);
        for (const x of body.matchAll(/@JavascriptInterface\s+fun\s+([A-Za-z_$][\w$]*)\s*\(/g)) methods.push(x[1]);
    }
    if (cls) {
        const file = javaIndex.find((f) => new RegExp('\\b(class|interface)\\s+' + cls + '\\b').test(f.src))
            || ktIndex.find((f) => new RegExp('\\b(class|object|interface)\\s+' + cls + '\\b').test(f.src));
        if (file) {
            where = file.path;
            const body = classBody(file.src, cls) || file.src;
            methods = [...body.matchAll(/@JavascriptInterface\s+(?:public\s+)?[\w<>\[\],.?\s]+\s+([A-Za-z_$][\w$]*)\s*\(/g)].map((x) => x[1]);
            /* كوتلن: @JavascriptInterface fun name(… — من غير كلمة fun الاسم مش بيتقري. */
            for (const m of body.matchAll(/@JavascriptInterface\s+fun\s+([A-Za-z_$][\w$]*)\s*\(/g)) methods.push(m[1]);
        }
    }
    bridges.push({ name, cls: cls || '(كائن داخلي)', where, methods: [...new Set(methods)] });
}

/* ---------------------------------------------------------------- الشل الأصلي */

const shellDir = 'app/src/main/java/com/builder/htmlapp/nativeui';
const shellFiles = has(shellDir) ? readdirSync(join(root, shellDir)).filter((f) => f.endsWith('.kt')).map((f) => shellDir + '/' + f) : [];
const shellScreens = [];
const shellButtons = [];
for (const p of shellFiles) {
    const src = read(p);
    for (const m of src.matchAll(/class\s+([A-Za-z][\w]*)\s*\([\s\S]{0,400}?\)\s*:\s*NativeShellActivity\.Screen/g)) {
        const title = (src.slice(m.index, m.index + 1200).match(/override val title: String get\(\) = "([^"]+)"/) || [])[1] || m[1];
        shellScreens.push({ cls: m[1], titleAr: title, where: p + ':' + lineOf(src, m.index) });
    }
    for (const m of src.matchAll(/(?:val\s+)?([A-Za-z_][\w]*)\s*=\s*Button\(/g)) {
        const tail = src.slice(m.index, m.index + 600);
        const text = (tail.match(/\.text\s*=\s*"([^"]*)"/) || [])[1] || '';
        const listener = /setOnClickListener/.test(tail);
        const dynamic = /for\s*\(|forEach/.test(src.slice(Math.max(0, m.index - 400), m.index));
        shellButtons.push({
            varName: m[1], text, listener, dynamic,
            where: p + ':' + lineOf(src, m.index),
            screen: shellScreens.filter((s) => s.where.split(':')[0] === p).map((s) => s.cls).pop() || '',
        });
    }
}

/* أدوات الشل: enum NativeTool — كل حالة أداة للموديل بمعرّفها. */
const nativeTools = [];
{
    const p = shellDir + '/NativeIntent.kt';
    if (has(p)) {
        const src = read(p);
        const m = src.match(/enum class NativeTool\s*\{([\s\S]*?)\n\}/);
        if (m) {
            const names = m[1].replace(/\/\*[\s\S]*?\*\//g, '').replace(/\/\/[^\n]*/g, '')
                .split(/[,\n]/).map((x) => x.trim()).filter((x) => /^[A-Z][A-Z0-9_]*$/.test(x));
            for (const n of names) nativeTools.push({ name: n, where: p });
        }
    }
}

/* ---------------------------------------------------------------- المانيفست والثيمات */

const manifest = has('app/src/main/AndroidManifest.xml') ? read('app/src/main/AndroidManifest.xml') : '';
const permissions = [...new Set([...manifest.matchAll(/<uses-permission[^>]*android:name="([\w.]+)"/g)].map((m) => {
    /* SET_ALARM معرّفه com.android.alarm.permission.SET_ALARM مش android.permission.* —
       القاعدة القديمة كانت بتفوّته، فالصلاحية كانت غايبة عن أي جرد. */
    const parts = m[1].split('.');
    return parts[parts.length - 1];
}))].sort();
const components = [];
for (const m of manifest.matchAll(/<(activity|activity-alias|service|receiver|provider)\b([^>]*)>/g)) {
    const kind = m[1];
    const attrs = m[2];
    const name = (attrs.match(/android:name="\.?([\w.]+)"/) || [])[1] || '';
    if (!name) continue;
    components.push({ kind, name, exported: /android:exported="true"/.test(attrs), where: 'app/src/main/AndroidManifest.xml:' + lineOf(manifest, m.index) });
}

const themes = [];
{
    const p = 'app/src/main/java/com/builder/htmlapp/theme/NovaThemes.java';
    if (has(p)) {
        const src = read(p);
        for (const m of src.matchAll(/\btheme\("([a-z0-9-]+)",\s*"([^"]+)"/g)) themes.push({ id: m[1], titleAr: m[2], where: p });
    }
}

/* ---------------------------------------------------------------- التستات اللي بتذكر العنصر */

const testFiles = [];
const walkTests = (dir) => {
    for (const e of readdirSync(join(root, dir), { withFileTypes: true })) {
        const rel = dir + '/' + e.name;
        if (e.isDirectory()) walkTests(rel);
        else if (/\.(test\.mjs|mjs)$/.test(e.name) && /\.test\.mjs$/.test(e.name)) testFiles.push(rel);
    }
};
walkTests('ai-agent');
for (const f of ['app/src/test/java']) {
    const walkKt = (dir) => {
        for (const e of readdirSync(join(root, dir), { withFileTypes: true })) {
            const rel = dir + '/' + e.name;
            if (e.isDirectory()) walkKt(rel);
            else if (e.name.endsWith('.kt')) testFiles.push(rel);
        }
    };
    walkKt(f);
}
const testBodies = testFiles.map((p) => ({ path: p, body: read(p) }));
function testRefs(token) {
    if (!token || token.length < 4) return [];
    const needle = token;
    const out = [];
    for (const t of testBodies) {
        if (t.body.includes(needle)) {
            out.push(t.path);
            if (out.length >= 3) break;
        }
    }
    return out;
}

/* ---------------------------------------------------------------- المعرّفات المثبّتة للأزرار */

const pinsPath = join(root, PINS);
const pins = existsSync(pinsPath) ? JSON.parse(readFileSync(pinsPath, 'utf8')) : { schema: 1, buttons: {} };
const buttons = collectButtons();
const usedFingerprints = new Set();
const assigned = [];
let nextId = 1;

function fingerprintOf(b) {
    const owner = ownerScreen(b.at);
    const h = resolveHandler(b);
    return [owner, b.id || '-', b.kindOf, h ? h.fn : '-', (b.label || '-').slice(0, 40)].join('|');
}

const fpSeen = new Map();
for (const b of buttons) {
    const owner = ownerScreen(b.at);
    const h = resolveHandler(b);
    /* نفس البصمة ممكن تتكرر فعلًا (زرارين متطابقين في نصّين مختلفين). التكرار بياخد رقم
       عشان ياخد معرّف لوحده — السجل مابيدمجش عنصرين في معرّف واحد. */
    const base = fingerprintOf(b);
    const seen = (fpSeen.get(base) || 0) + 1;
    fpSeen.set(base, seen);
    const fp = seen > 1 ? base + '#' + seen : base;
    usedFingerprints.add(fp);
    let id = pins.buttons[fp];
    if (!id) {
        const fnSlug = h ? slug(h.fn) : '';
        const base = b.id ? 'ui.' + owner + '.' + slug(b.id) : 'ui.' + owner + '.' + (fnSlug || 'btn' + nextId++);
        id = base;
        let n = 2;
        while (Object.values(pins.buttons).includes(id)) id = base + '_' + n++;
        pins.buttons[fp] = id;
    }
    assigned.push({ b, owner, handler: h, id });
}

const stalePins = Object.keys(pins.buttons).filter((fp) => !usedFingerprints.has(fp));

/* ---------------------------------------------------------------- السجل */

const entries = [];
const push = (e) => entries.push(e);

for (const s of screenMarks.concat([{ id: 'main', at: -1 }])) {
    if (s.id === 'main' && entries.some((e) => e.id === 'ui.screen.main')) continue;
    push({
        id: 'ui.screen.' + s.id,
        kind: 'screen',
        surface: 'page',
        titleAr: AR_SCREEN[s.id] || s.id,
        owner: pagePath,
        function: s.opensWith ? 'بتتفتح بـ' + s.opensWith + '()' : 'عنصر ظاهر في الصفحة',
        state: 'on',
        testRefs: testRefs('id="' + s.id + '"'),
    });
}

for (const a of assigned) {
    push({
        id: a.id,
        kind: a.b.kindOf === 'row' ? 'row' : 'button',
        surface: 'page',
        titleAr: a.b.label || a.id,
        owner: pagePath + ':' + a.b.line,
        function: a.handler ? (a.handler.via === 'inline' ? a.handler.fn + '()' : a.handler.fn + '() [' + a.handler.via + ']') : '',
        state: a.handler ? 'on' : 'broken',
        testRefs: a.b.id ? testRefs(a.b.id) : [],
    });
}

for (const t of pageTools) {
    const branch = page.includes("name==='" + t.name + "'");
    push({
        id: 'tool.' + t.name,
        kind: 'tool',
        surface: 'page',
        titleAr: t.desc.slice(0, 160),
        owner: pagePath,
        function: 'فرع تنفيذ في runToolInner' + (AR_GROUP[t.name] ? ' · مجموعة: ' + AR_GROUP[t.name] : ''),
        state: branch ? 'on' : 'broken',
        testRefs: testRefs("'" + t.name + "'"),
    });
}

for (const b of bridges) {
    push({
        id: 'bridge.' + b.name,
        kind: 'bridge',
        surface: b.where.endsWith('.java') && b.where.startsWith('app/src/main/java/com/builder/htmlapp/MainActivity') ? 'page' : 'native',
        titleAr: b.cls,
        owner: b.where,
        function: b.methods.length ? b.methods.length + ' دالة: ' + b.methods.slice(0, 6).join(' · ') : 'كائن داخلي',
        members: b.methods,
        state: b.methods.length || b.cls === '(كائن داخلي)' ? 'on' : 'unknown',
        testRefs: testRefs(b.name),
    });
}

for (const s of settingsKeys) {
    push({
        id: 'setting.' + s,
        kind: 'setting',
        surface: 'page',
        titleAr: s,
        owner: pagePath,
        function: 'مفتاح تخزين محلي',
        state: 'on',
        testRefs: testRefs(s),
    });
}

for (const p of permissions) {
    push({ id: 'perm.' + p, kind: 'permission', surface: 'native', titleAr: p, owner: 'app/src/main/AndroidManifest.xml', function: 'صلاحية في المانيفست', state: 'on', testRefs: testRefs(p) });
}

for (const c of components) {
    push({
        id: 'comp.' + c.name,
        kind: c.kind,
        surface: 'native',
        titleAr: c.name,
        owner: c.where,
        function: c.exported ? 'مكوّن مفتوح لتاني (exported)' : 'مكوّن جوّه التطبيق',
        state: 'on',
        testRefs: testRefs(c.name),
    });
}

for (const s of shellScreens) {
    push({ id: 'ui.shell.' + s.cls, kind: 'screen', surface: 'native', titleAr: s.titleAr, owner: s.where, function: 'شاشة في الشل الأصلي', state: 'on', testRefs: testRefs(s.cls) });
}

for (const b of shellButtons) {
    push({
        id: 'ui.shell.' + (b.screen || 'shell') + '.' + slug(b.varName),
        kind: 'button',
        surface: 'native',
        titleAr: b.text || b.varName,
        owner: b.where,
        function: (b.listener ? 'بينادي setOnClickListener' : 'زرار بلا مستمع') + (b.dynamic ? ' · بيتكرر لكل عنصر في القايمة' : ''),
        state: b.listener ? 'on' : 'broken',
        testRefs: testRefs(b.varName),
    });
}

for (const t of nativeTools) {
    push({
        id: 'tool.native.' + t.name.toLowerCase(),
        kind: 'tool',
        surface: 'native',
        titleAr: t.name,
        owner: t.where,
        function: 'حالة في NativeTool · بتنفّذها NativeToolRunner',
        state: 'on',
        testRefs: testRefs(t.name),
    });
}

for (const t of themes) {
    push({ id: 'theme.' + t.id, kind: 'theme', surface: 'native', titleAr: t.titleAr, owner: t.where, function: 'سكينة في NovaThemes (في الـAPK دلوقتي)', state: 'on', testRefs: testRefs('"' + t.id + '"') });
}

/* ---------------------------------------------------------------- حزم packs/dist
 * السجل هو مصدر الحقيقة للاتنين: الأزرار والثيمات. الثيمات المبنيّة فوق من NovaThemes، والحزم
 * من packs/dist — كل مجلد فيه build.json هو حزمة، وtheme.json هو اللي بيتثبت على الجهاز.
 * الحزمة اللي لسه ما اتوقّعتش بتتسجل بحالة pending مش on: السجل بيقول الحقيقة بدل ما يعدّها جاهزة.
 */
const DIST = 'packs/dist';
const packs = [];
if (has(DIST)) {
    const dirs = readdirSync(join(root, DIST), { withFileTypes: true })
        .filter((d) => d.isDirectory())
        .map((d) => d.name)
        .sort();
    for (const name of dirs) {
        const buildPath = DIST + '/' + name + '/build.json';
        if (!has(buildPath)) continue;
        let build;
        try {
            build = JSON.parse(read(buildPath));
        } catch (e) {
            packs.push({ dir: name, id: '', problem: 'build.json مش JSON صحيح' });
            continue;
        }
        const id = String(build.id || '');
        if (!id) {
            packs.push({ dir: name, id: '', problem: 'build.json بلا معرّف' });
            continue;
        }
        const type = id.split('.')[0];
        let titleAr = String(build.title_ar || '');
        let themeId = '';
        let tokens = 0;
        const themePath = DIST + '/' + name + '/theme.json';
        if (has(themePath)) {
            try {
                const t = JSON.parse(read(themePath));
                titleAr = String(t.title_ar || titleAr);
                themeId = String(t.id || '');
                tokens = Object.keys(t.tokens || {}).length;
            } catch (e) {
                titleAr = titleAr || name;
            }
        }
        const signed = has(DIST + '/' + name + '/manifest.txt');
        packs.push({
            id,
            type,
            version: Number(build.version) || 0,
            min_platform: Number(build.min_platform) || 0,
            title_ar: titleAr,
            theme_id: themeId,
            tokens,
            files: Array.isArray(build.files) ? build.files.length : 0,
            signed,
        });
        push({
            id: 'pack.' + id,
            kind: 'pack',
            surface: 'repo',
            titleAr: titleAr || id,
            owner: DIST + '/' + name + '/build.json',
            function: 'حزمة ' + type + ' بتتثبت على الجهاز من غير APK (توقيع · توافق · رجوع)',
            state: signed ? 'on' : 'pending',
            testRefs: testRefs(id),
        });
    }
}

/* ---------------------------------------------------------------- المهارات
 * المهارات كانت الخانة التالتة اللي مالهاش سجل: الأزرار والأدوات والجسور في السجل، والحزم
 * بقيت فيه، والمهارات لأ — مع إنها هي اللي بتتحقن في الـprompt وبتغيّر سلوك الموديل.
 * المصدر `assets/skills/index.tsv` (١٠ حقول في السطر)، وكل صف بقى عنصر بمعرّف ثابت
 * `skill.<id>`، ووظيفته هي سطر «امتى تتستخدم» اللي الكتالوج بيختار بيه.
 * صف مش على الشكل (مش ١٠ حقول، أو معرّف فاضي) بيتسجل مشكلة في --check بدل ما يتخطى بصمت.
 */
const SKILLS = 'app/src/main/assets/skills/index.tsv';
const skills = [];
if (has(SKILLS)) {
    const lines = read(SKILLS).split('\n');
    for (let i = 0; i < lines.length; i++) {
        const raw = lines[i];
        if (!raw.trim()) continue;
        const f = raw.split('\t');
        const id = (f[0] || '').trim();
        if (f.length !== 10 || !id) {
            skills.push({ id: '', line: i + 1, problem: 'سطر مش على الشكل (' + f.length + ' حقل)' });
            continue;
        }
        const tools = (f[4] || '').split(',').map((t) => t.trim()).filter(Boolean);
        const version = Number(f[5]) || 0;
        skills.push({ id, version, source: (f[7] || '').trim(), risk: (f[8] || '').trim(), tools, line: i + 1 });
        push({
            id: 'skill.' + id,
            kind: 'skill',
            surface: 'skill',
            titleAr: (f[1] || '').trim() || id,
            owner: SKILLS + ':' + (i + 1),
            function: (f[2] || '').trim() || 'مهارة ' + id,
            state: version >= 1 ? 'on' : 'unknown',
            testRefs: testRefs(id),
        });
    }
}

/* المسار والسطر بيتفصلوا: السطر بيتغيّر مع أي تعديل فوقه (ضجيج)، والمسار بيفضل. الـ--check
   بيقارن المسار مش السطر، عشان إضافة سطر في مكان تاني ما تفشّلش السجل. */
for (const e of entries) {
    const m = String(e.owner || '').match(/^(.*):(\d+)$/);
    if (m) {
        e.owner = m[1];
        e.line = Number(m[2]);
    }
}

/* التكرار في المعرّفات = خطأ بناء، مش تحذير. */
const byId = new Map();
const dupes = [];
for (const e of entries) {
    if (byId.has(e.id)) dupes.push(e.id);
    else byId.set(e.id, e);
}

const counts = {
    entries: entries.length,
    byKind: entries.reduce((a, e) => ((a[e.kind] = (a[e.kind] || 0) + 1), a), {}),
    bySurface: entries.reduce((a, e) => ((a[e.surface] = (a[e.surface] || 0) + 1), a), {}),
    broken: entries.filter((e) => e.state === 'broken').length,
    withTest: entries.filter((e) => e.testRefs.length).length,
    withoutTest: entries.filter((e) => !e.testRefs.length).length,
    duplicateIds: dupes.length,
    stalePins: stalePins.length,
    skills: skills.length,
    packages: packs.length,
    packagesSigned: packs.filter((p) => p.signed).length,
};

const out = {
    schema: 1,
    generatedBy: 'scripts/gen-registry.mjs',
    generatedFrom: {
        page: pagePath,
        activity: mainJava,
        shell: shellDir,
        manifest: 'app/src/main/AndroidManifest.xml',
        themes: 'app/src/main/java/com/builder/htmlapp/theme/NovaThemes.java',
        packs: DIST,
        pins: PINS,
    },
    counts,
    /* حزم الريبو: اللي متاح دلوقتي في packs/dist، وإيه اللي موقّع منهم. السجل بيقراها وقت
       التشغيل وبيضم المثبّت على الجهاز عليها — يعني سؤال «إيه الثيمات اللي عندي» بيتسأل في
       مكان واحد. */
    packages: packs,
    /* المهارات زي الحزم: السجل بيقول إيه الموجود، من إيه، وبأي نسخة. الحقول من الفهرس نفسه. */
    skills: skills.filter((s) => s.id).map((s) => ({
        id: s.id,
        version: s.version,
        source: s.source,
        risk: s.risk,
        tools: s.tools,
    })),
    /* حدود معروفة، مكتوبة في السجل نفسه بدل ما تتساب للاستنتاج:
       - شاشة الزرار = أقرب شاشة قبله في الملف. الأزرار اللي بتتولد في نص JS مكانها مش في
         الماركب، فشاشتهم تقدير مش يقين.
       - صلاحيات العنصر فاضية (perms_known: false): الصلاحية بتتحدد من الجسر اللي الأداة
         بتناديه، والربط ده لسه ما اتعملش.
       - test_refs = ملفات تست بتذكر المعرّف، مش إثبات إن العنصر شغال على جهاز. */
    notes: [
        'شاشة الزرار = أقرب شاشة قبله في الملف؛ أزرار الـJS شاشتهم تقدير',
        'الصلاحيات لكل عنصر لسه مش مربوطة (perms_known: false)',
        'test_refs = ذكر المعرّف في ملف تست، مش إثبات تشغيل على جهاز',
    ],
    entries: entries.map((e) => ({
        id: e.id,
        kind: e.kind,
        surface: e.surface,
        title_ar: e.titleAr,
        owner: e.owner,
        ...(e.line ? { line: e.line } : {}),
        function: e.function,
        permissions: [],
        perms_known: false,
        state: e.state,
        version: 1,
        test_refs: e.testRefs,
        ...(e.members ? { members: e.members } : {}),
    })),
};

const text = JSON.stringify(out, null, 2) + '\n';
const pinsText = JSON.stringify(pins, null, 2) + '\n';

/* المقارنة في --check على **الشكل** مش على كل حقل: test_refs بيتغيّر كل ما حد يلمس أي ملف تست
   (ده طبيعي ومش انحراف)، والعدّادات المبنية عليه بتتغيّر معاه. اللي بيتقارن هو العناصر
   ومعرّفاتها ووظايفها وحالتها — يعني اللي لو اتغيّر يبقى فيه زرار أو أداة اتغيّرت من غير السجل. */
function structural(o) {
    const copy = JSON.parse(JSON.stringify(o));
    if (copy.counts) {
        delete copy.counts.withTest;
        delete copy.counts.withoutTest;
    }
    for (const e of copy.entries || []) {
        delete e.test_refs;
        delete e.line;
    }
    return JSON.stringify(copy, null, 2) + '\n';
}

if (CHECK) {
    const cur = has(OUT) ? read(OUT) : '';
    const curPins = has(PINS) ? read(PINS) : '';
    const problems = [];
    let curSame = false;
    try {
        curSame = structural(JSON.parse(cur)) === structural(out);
    } catch (e) {
        curSame = false;
    }
    if (!curSame) problems.push(OUT + ' مختلف عن اللي في الريبو');
    if (curPins !== pinsText) problems.push(PINS + ' مختلف عن اللي في الريبو');
    if (dupes.length) problems.push('معرّفات مكرّرة: ' + dupes.slice(0, 5).join(', '));
    if (stalePins.length) problems.push('معرّفات مثبّتة بقت بلا زرار: ' + stalePins.length);
    if (counts.broken) problems.push('عناصر بلا وظيفة: ' + counts.broken);
    const badSkills = skills.filter((s) => s.problem);
    if (badSkills.length) problems.push('صفوف مهارات مش مقروءة: ' + badSkills.map((s) => 'سطر ' + s.line).join(', '));
    const badPacks = packs.filter((p) => p.problem);
    if (badPacks.length) problems.push('حزم في ' + DIST + ' مش مقروءة: ' + badPacks.map((p) => p.dir + ' (' + p.problem + ')').join(', '));
    if (problems.length) {
        for (const p of problems) console.log('FAIL: ' + p);
        process.exit(1);
    }
    console.log('registry ok: ' + counts.entries + ' عنصر · ' + counts.broken + ' بلا وظيفة · ' + counts.duplicateIds + ' معرّف مكرر · ' + counts.skills + ' مهارة · ' + counts.packages + ' حزمة (' + counts.packagesSigned + ' موقّعة)');
    process.exit(0);
}

writeFileSync(join(root, OUT), text);
writeFileSync(pinsPath, pinsText);
console.log('wrote ' + OUT + ' (' + text.length + ' bytes) and ' + PINS);
console.log(JSON.stringify(counts));
if (stalePins.length) console.log('WARN: pins with no button: ' + stalePins.slice(0, 5).join(' | '));
for (const p of packs.filter((x) => x.problem)) console.log('WARN: pack ' + p.dir + ': ' + p.problem);
for (const p of packs.filter((x) => x.id && !x.signed)) console.log('WARN: pack ' + p.id + ' مش موقّعة (manifest.txt مش موجود) — الحالة pending');
if (dupes.length) console.log('WARN: duplicate ids: ' + dupes.slice(0, 5).join(', '));
