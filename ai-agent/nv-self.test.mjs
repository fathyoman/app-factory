/* Test: نوفا تعرف نفسها بغض النظر عن الموديل.
 *
 * فتحي (٢٦ ديسمبر): «حتى لو الموديل اتغير، محلي أو سحابي، أقوى أو أضعف، يبقى برضه عارف».
 * التست بيثبت تلات حاجات:
 *  ١. nvSelf() بيرجّع التلات طبقات (هوية + خريطة جسم + حالة) في نص واحد.
 *  ٢. سؤال «إيه اللي تعرفه» بيترد عليه من الخريطة مباشرة، ومن غير أي استدعاء أداة.
 *  ٣. مفيش مسار بيبعت سؤال للموديل من غير الخريطة: كل موضع فيه personaLead() لازم يكون معاه
 *     nvSelfKernel() — وده اللي بيمنع الفرع اللي قال عليه «لو الموديل مش شايف ابعته من غير الخريطة».
 *
 * Run: node --test ai-agent/nv-self.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const html = readFileSync(join(here, 'index.html'), 'utf8');
const map = JSON.parse(readFileSync(join(here, 'selfmap.json'), 'utf8'));

function fn(name) {
  const re = new RegExp('(?:^|\\n)(?:function ' + name + '\\s*\\(|' + name + '\\s*=\\s*function\\s*\\()', 'g');
  const matches = [...html.matchAll(re)];
  const m = matches[matches.length - 1];
  if (!m) { throw new Error('not found: ' + name); }
  let i = html.indexOf('{', m.index + m[0].length - 1);
  let depth = 0;
  for (; i < html.length; i++) {
    if (html[i] === '{') { depth++; } else if (html[i] === '}') { depth--; if (depth === 0) { i++; break; } }
  }
  return html.slice(m.index, i) + ';';
}

/* بيئة مصغّرة: الخريطة الحقيقية، وجسر دماغ شكله زي الحقيقي (statusJson). */
function makeSandbox() {
  const g = {
    knowledgeCalls: { value: 0 },
    SELFMAP: map,
    selfMapReady: () => true,
    personaLead: () => 'أنا نوفا.',
    selfKernel: () => 'إنت نوفا: مساعد على موبايل فتحي.',
    NovaBrain: { statusJson: () => JSON.stringify({ backendInUse: 'cpu/llama.cpp', state: 'READY' }) },
    NovaKnowledge: { status: () => { g.knowledgeCalls.value++; return JSON.stringify({ ready: true, passages: 570930 }); } },
    console
  };
  const src = ['nvSelfAbout', 'nvSelfSay', 'nvSelfBody', 'nvSelfState', 'nvSelfKernel', 'nvSelf', 'nvSelfDirectAnswer'].map(fn).join('\n');
  const run = new Function('g', 'with(g){' + src + '\nreturn {nvSelf:nvSelf,nvSelfKernel:nvSelfKernel,nvSelfBody:nvSelfBody,nvSelfState:nvSelfState,nvSelfDirectAnswer:nvSelfDirectAnswer,knowledgeCalls:g.knowledgeCalls};}');
  g.window = g;
  return run(g);
}

test('التلات طبقات موجودة في النص الواحد', () => {
  const s = makeSandbox();
  const txt = s.nvSelf();
  assert.ok(txt.includes('أنا نوفا'), 'الطبقة الأولى: الهوية');
  assert.ok(txt.includes('الخريطة المولّدة'), 'الطبقة التانية: خريطة الجسم');
  assert.ok(txt.includes('الحالة دلوقتي'), 'الطبقة التالتة: الحالة');
});

test('الخريطة بتسمّي أرقامها الحقيقية مش رقم مخترع', () => {
  const s = makeSandbox();
  const txt = s.nvSelfBody();
  assert.ok(txt.includes(String(map.counts.screens) + ' شاشة'), txt.slice(0, 120));
  assert.ok(txt.includes(String(map.counts.buttons) + ' زرار'));
});

test('chat prompt state does not synchronously scan the book database on every turn', () => {
  const s = makeSandbox();
  s.nvSelfState();
  assert.equal(s.knowledgeCalls.value, 0, 'NovaKnowledge.status opens SQLite and checks book-part files');
});

test('الحالة بتقول المعالج لما الكارت مش مستخدم', () => {
  const s = makeSandbox();
  assert.ok(s.nvSelfState().includes('المعالج'));
});

test('سؤال «إيه اللي تعرفه» بيترد عليه من الخريطة مباشرة', () => {
  const s = makeSandbox();
  for (const q of ['إيه اللي تعرفه؟', 'ايه اللي عندك', 'بتعرف تعمل إيه؟', 'إمكانياتك إيه؟']) {
    const a = s.nvSelfDirectAnswer(q);
    assert.ok(a && a.includes('شاشة'), 'السؤال: ' + q + ' → ' + a);
  }
});

test('سؤال عادي مش بيتمسك بالمسار المباشر', () => {
  const s = makeSandbox();
  assert.equal(s.nvSelfDirectAnswer('فكرني بعد ساعة'), null);
  assert.equal(s.nvSelfDirectAnswer('اقرا لي الكتاب ده'), null);
});

test('سؤال موضوع مش سؤال عن نفسها — الحالات اللي البوابة مسكتها', () => {
  const s = makeSandbox();
  for (const q of ['ايه اللي تعرفه عن القاهرة', 'ايه اللي عندك في المطبخ', 'ايه اللي عندك تقوله لفلان']) {
    assert.equal(s.nvSelfDirectAnswer(q), null, 'اتخطف: ' + q);
  }
});

test('personaLead هي المسار الواحد: بتحمل الخريطة والحالة معاها', () => {
  /* كل مسار بيبعت سؤال لموديل بيبدأ من personaLead()، فلو الخريطة اتحطت جواها يبقى كل المسارات
     واخداها — وده اللي بيمنع الفرع اللي قال عليه «لو الموديل مش شايف ابعته من غير الخريطة». */
  const body = fn('personaLead');
  assert.ok(body.includes('nvSelfKernel()'), 'personaLead لازم تحقن الخريطة');
  assert.ok(body.includes('_selfTail'), 'الخريطة لازم تتضاف للنص اللي بيرجع');
  const withMap = html.split('\n').filter((l) => l.includes('personaLead()')).length;
  assert.ok(withMap >= 5, 'عدد مسارات البرومبت: ' + withMap);
});
