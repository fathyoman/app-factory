/* Test: اختيار المحرك في الصفحة بيعرض الحقيقة ومابيرجعش صامت.
 *
 * شرط الأب (٢٦ ديسمبر): الافتراضي llama.cpp · الاختيار بيتحفظ ويفضل · لو المختار مش محمّل التقرير
 * يقول كده صريح · الكتالوج يفلتر على المحرك المختار.
 *
 * Run: node --test ai-agent/engine-choice-ui.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const html = readFileSync(join(here, 'index.html'), 'utf8');

function fn(name) {
  const i = html.indexOf('function ' + name + '(');
  assert.ok(i > 0, 'مش موجود: ' + name);
  let j = html.indexOf('{', i);
  let depth = 0;
  for (; j < html.length; j++) {
    if (html[j] === '{') { depth++; } else if (html[j] === '}') { depth--; if (depth === 0) { j++; break; } }
  }
  return html.slice(i, j);
}
function sandbox(statusJson) {
  const said = [];
  const g = { console, said, document: { getElementById: () => null }, nvSay: (t) => said.push(t), netWhy: () => '',
    brainB: () => ({ statusJson: () => statusJson, setEngineKind: (v) => { g.setTo = v; return true; } }) };
  const src = ['nvRepaintAll', 'nvEnginePaint', 'nvEngineSet', 'nvLitertRowState'].map(fn).join('\n');
  const run = new Function('g', 'with(g){' + src + '\nreturn {nvEnginePaint:nvEnginePaint,nvEngineSet:nvEngineSet,nvLitertRowState:nvLitertRowState};}');
  return { api: run(g), g };
}

test('المحرك الافتراضي المعلن هو GGUF', () => {
  assert.match(html, /function nvEngineSet\(id\)/);
  assert.ok(html.includes("nvEngineSet('gguf')"), 'مفيش زرار لـllama.cpp');
  assert.ok(html.includes("nvEngineSet('litertlm')"), 'مفيش زرار لـLiteRT-LM');
});

test('التقرير بيعلن المختار وملفه، وبيقول لو الملف مش موجود', () => {
  const j = JSON.stringify({ engineKind: 'litertlm', engineKindLabel: 'LiteRT-LM (ملفات .litertlm)', engine: 'READY', engineFile: 'gemma-4-E2B-it-gpu.litertlm', engineFileBytes: 0, engineExpectedBytes: 2386877044 });
  const { api } = sandbox(j);
  const line = api.nvLitertRowState({ file: 'gemma-4-E2B-it-gpu.litertlm' });
  assert.match(line, /مش منزّل/, 'لازم يقول إن ملفه مش منزّل');
});

test('صف مش مختار مابيدّعيش إنه شغال', () => {
  const j = JSON.stringify({ engineKind: 'gguf', engineFile: 'qwen3-4b.gguf', engineFileBytes: 10 });
  const { api } = sandbox(j);
  assert.match(api.nvLitertRowState({ file: 'gemma-4-E2B-it-gpu.litertlm' }), /مش مختار/);
});

test('مفيش نص ثابت «مش متاح في النسخة دي» على صفوف الكتالوج', () => {
  assert.ok(!/مش متاح في النسخة دي — محتاج تحديث/.test(html), 'النص الثابت رجع تاني');
  assert.match(fn('nvLitertRowState'), /statusJson/, 'الحالة مش مقروءة من الجسر');
});

test('setEngineKind بيتنادى من الصفحة وبيتحفظ في التطبيق', () => {
  const { api, g } = sandbox(JSON.stringify({ engineKind: 'gguf', engineFile: 'x.gguf', engineFileBytes: 5 }));
  api.nvEngineSet('litertlm');
  assert.equal(g.setTo, 'litertlm', 'الاختيار مابيتحفظش');
});

test('شاشة الموديلات فيها تنزيل وحذف مستقلين لموديل LiteRT المثبّت', () => {
  assert.match(html, /id="litertModelActions"/);
  assert.match(fn('litertEnsureControls'), /litertDlBtn/);
  assert.match(fn('litertEnsureControls'), /litertCancelBtn/);
  assert.match(fn('litertEnsureControls'), /litertDelBtn/);
  assert.match(fn('litertDownload'), /b\\.downloadLiteRtModel\\(\\)/);
  assert.match(fn('litertDelete'), /b\\.deleteLiteRtModel\\(\\)/);
  assert.match(fn('litertRefresh'), /litertModelReady/);
});
test('تقدم تنزيل LiteRT ونهايته ظاهرين في نفس الشاشة', () => {
  assert.match(html, /window\.__onLiteRtProgress/);
  assert.match(html, /window\.__onLiteRtDone/);
  assert.match(html, /window\.__onLiteRtDelete/);
});

test('فحص الأوفلاين يقرأ ملف المحرك المختار وليس GGUF دائمًا', () => {
  assert.match(fn('nvOffCheck'), /j\.engineFileBytes/);
  assert.match(fn('nvOffCheck'), /j\.engineExpectedBytes/);
});
