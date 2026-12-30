/* الحساب اللي بيقف بين الكتالوج والتنزيل والفحص.
 *
 * الفحص (GgufCheck) بيقبل ملف لما طوله يساوي pin.bytes بالظبط، والتنزيل بينزّل ملف واحد
 * بحجم download.bytes. يعني الرقم اللي الكتالوج بيعلنه لازم يساوي اللي بيتنزّل فعلًا،
 * وإلا التنزيل ينجح والفحص يرفض — أو المستخدم يدفع مساحة أكبر من اللي محتاجها.
 */
import test from 'node:test';
import assert from 'node:assert';
import '../ai-agent/nova-catalog-data.js';

const models = (globalThis.NOVA_CATALOG && globalThis.NOVA_CATALOG.models) || [];
const pinned = models.filter((m) => m && m.download && m.download.state === 'pinned');

test('the catalog has pinned models to check', () => {
  assert.ok(pinned.length > 0, 'no pinned models in the catalog');
});

test('every pinned model states the file, size and hash the downloader needs', () => {
  for (const m of pinned) {
    const d = m.download;
    assert.ok(/^[0-9a-f]{40}$/.test(d.revision), m.id + ': revision must be a full commit');
    assert.ok(/^[0-9a-f]{64}$/.test(d.sha256), m.id + ': sha256 must be a full digest');
    assert.ok(/\.gguf$/.test(d.file) && !d.file.includes('/'), m.id + ': file must be a gguf at the repo root');
    assert.ok(d.bytes > 0, m.id + ': bytes must be stated');
    assert.ok(d.needFreeDiskBytes >= d.bytes, m.id + ': the disk gate cannot be smaller than the file');
  }
});

test('totalBytes is the file plus the mmproj it actually downloads with it', () => {
  for (const m of pinned) {
    const d = m.download;
    const extra = d.mmproj && d.mmproj.bytes ? d.mmproj.bytes : 0;
    assert.strictEqual(d.totalBytes, d.bytes + extra, m.id + ': totalBytes must equal bytes + mmproj');
  }
});

test('the disk gate is the total plus 20 percent', () => {
  /* The generator rounded some entries up and some down, so the rule is checked to the byte it
     rounds to, not to one chosen rounding: a gate outside that band is a different promise. */
  for (const m of pinned) {
    const d = m.download;
    const exact = d.totalBytes * 1.2;
    assert.ok(Math.abs(d.needFreeDiskBytes - exact) < 1, m.id + ': disk gate must be totalBytes + 20% (got ' +
      d.needFreeDiskBytes + ', expected about ' + Math.round(exact) + ')');
  }
});

test('qwen3-5-0-8b: the size the engine is checked against is the size that is downloaded', () => {
  const m = models.find((x) => x.id === 'qwen3-5-0-8b');
  assert.ok(m, 'qwen3-5-0-8b missing from the catalog');
  const d = m.download;
  /* GgufPin.bytes comes from download.bytes and GgufCheck compares the file to it. */
  assert.strictEqual(d.bytes, 532517120, 'main gguf size');
  assert.strictEqual(d.sha256, 'bd258782e35f7f458f8aced1adc053e6e92e89bc735ba3be89d38a06121dc517');
  assert.strictEqual(d.mmproj.bytes, 204987232, 'mmproj size');
  assert.strictEqual(d.totalBytes, 737504352);
  assert.strictEqual(d.needFreeDiskBytes, 885005222);
  /* The app downloads one file: the main gguf. So the check must be against that file. */
  assert.ok(d.needFreeDiskBytes >= d.bytes);
});
