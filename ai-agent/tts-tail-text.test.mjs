// The spoken reply must carry every word the screen shows. A final piece that is one character
// long (a lone letter or digit on its own line) used to be dropped by the sentence splitter, so the
// reply ended one word early in the ear while the text looked complete.
//
// Run: node --test ai-agent/tts-tail-text.test.mjs
import fs from 'node:fs';
import path from 'node:path';
import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const html = fs.readFileSync(path.join(HERE, 'index.html'), 'utf8');

function extract(name) {
  const re = new RegExp('(?:^|\\n)(?:async )?function ' + name + '\\s*\\(', 'g');
  const m = re.exec(html);
  if (!m) { throw new Error('not found in index.html: ' + name); }
  let i = html.indexOf('{', m.index + m[0].length - 1);
  let depth = 0;
  const start = i;
  for (; i < html.length; i++) {
    const c = html[i];
    if (c === '{') { depth++; } else if (c === '}') { depth--; if (depth === 0) { i++; break; } }
  }
  return html.slice(m.index + 1, i);
}

const ctx = vm.createContext({});
vm.runInContext([extract('nbClean'), extract('nbSplit'), extract('gtChunks')].join('\n')
  + '\n;globalThis.__f={nbClean,nbSplit,gtChunks};', ctx);
const { nbClean, gtChunks } = ctx.__f;
const norm = (s) => String(s).replace(/\s+/g, ' ').trim();

const cases = {
  'a one-character last line survives': 'خلصت الشغل كله.\nب',
  'a lone digit last line survives': 'النتيجة النهائية:\n3',
  'a plain reply is unchanged': 'تمام يا فتحي، هبعتلك الملف بعد ما أخلص.',
  'punctuation alone is still skipped': 'خلصت الشغل كله.\n.',
  'a long reply keeps its tail': 'أهلاً يا فتحي. '
    + 'النهاردة خلصنا شغل كتير على المشروع وراجعنا الكود كله. '.repeat(4)
    + 'باقي حاجة واحدة بس: مراجعة الـ logs قبل ما أقولك إن كله تمام.',
};

for (const [name, text] of Object.entries(cases)) {
  test(name, () => {
    const chunks = gtChunks(text);
    const joined = norm(chunks.join(' '));
    const clean = norm(nbClean(text));
    if (name.startsWith('punctuation')) {
      assert.ok(!chunks.some((c) => !/[\u0600-\u06FFA-Za-z0-9]/.test(c)),
        'a punctuation-only piece must not be spoken: ' + JSON.stringify(chunks));
      return;
    }
    assert.equal(joined, clean, 'the spoken chunks must carry the whole cleaned reply');
  });
}

// A reply that carries a link must still be spoken: the URL is not read out, but the ear gets a
// sentence instead of a gap, and a reply that is only a link no longer plays silence.
test('a reply that is only a link is still spoken', () => {
  const spoken = nbClean('https://drive.google.com/file/d/abc123/view');
  assert.ok(spoken.length > 0, 'the link reply spoke nothing at all');
  assert.ok(/الشات/.test(spoken), 'the listener is not told where the link is: ' + spoken);
  assert.ok(!/https?:/.test(spoken), 'the URL itself must not be read out');
});

test('text next to a link keeps the text and gains the note once', () => {
  const spoken = nbClean('الملف اترفع هنا: https://example.com/x.zip تمام');
  assert.ok(/الملف اترفع هنا/.test(spoken), 'the words around the link were lost: ' + spoken);
  assert.ok(/تمام/.test(spoken), 'the words after the link were lost: ' + spoken);
  assert.equal((spoken.match(/اللينك موجود في الشات/g) || []).length, 1, 'the note appears once');
});
