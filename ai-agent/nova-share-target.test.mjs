// المشاركة من تطبيق تاني: أي حاجة تتبعت لنوفا من واتساب أو تليجرام أو المتصفح تفتحها وهي واخداها.
//
// اللي بيتأكد منه: المانيفست بيسجّل نوفا كهدف مشاركة للنص والصورة، والتطبيق بيقرا اللي اتحط في الـintent
// مرة واحدة، والصفحة بتحوّله لنص في الخانة أو مرفق جاهز للقراءة. اللي ما بيتأكدش منه: إن واتساب
// نفسه هيظهر «نوفا» في قايمة المشاركة — ده بيتشاف على التليفون.
//
// التشغيل: node --test ai-agent/nova-share-target.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';

const here = new URL('.', import.meta.url);
const page = readFileSync(new URL('./index.html', here), 'utf8');
const manifest = readFileSync(new URL('../app/src/main/AndroidManifest.xml', here), 'utf8');
const main = readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/MainActivity.java', here), 'utf8');

test('Nova is a share target for text and for images', () => {
  assert.match(manifest, /android\.intent\.action\.SEND/, 'no SEND action in the manifest');
  assert.match(manifest, /android:mimeType="text\/plain"/, 'text cannot be shared to Nova');
  assert.match(manifest, /android:mimeType="image\/\*"/, 'an image cannot be shared to Nova');
  assert.match(manifest, /android\.intent\.category\.DEFAULT/, 'the filters are not visible to the system');
});

test('the app reads what was shared once, and only once', () => {
  assert.match(main, /private void captureShare\(Intent in\)/, 'nothing reads the shared intent');
  assert.match(main, /getStringExtra\(Intent\.EXTRA_TEXT\)/, 'shared text is not read');
  assert.match(main, /getParcelableExtra\(Intent\.EXTRA_STREAM\)/, 'a shared image is not read');
  assert.match(main, /String r = pendingShare; pendingShare = null; return/, 'the share is not consumed once');
  assert.match(main, /captureShare\(getIntent\(\)\)/, 'a cold start from a share is not read');
  assert.match(main, /captureShare\(in\)/, 'a share into an open app is not read');
});

test('a huge share is bounded, not swallowed whole', () => {
  assert.match(main, /12 \* 1024 \* 1024/, 'the image size is not bounded');
  assert.match(main, /20000/, 'the shared text is not bounded');
});

test('the page puts shared text in the box and a shared image in the attachment', () => {
  assert.match(page, /window\.__novaShared=novaSharedApply/, 'the page never exposes the share intake');
  const at = page.indexOf('function novaSharedApply(){');
  assert.ok(at > 0, 'the intake function is gone');
  const block = page.slice(at, at + 1200);
  assert.match(block, /Android\.consumeShare/, 'the page does not ask for the shared item');
  /* المرفق بيتكوّن من اللي أندرويد بعته، والنوع من o.mime — مش اسم ثابت ولا نوع مخمّن. */
  assert.match(block, /pendingAttach=\{name:_am\.name,image:o\.image,mime:nvSniffMime\(o\.image,_am\.mime\)\}/, 'a shared image does not become an attachment');
  assert.match(block, /nvAttachMeta\(o\.name,o\.mime\)/, 'the shared item\'s mime is thrown away');
  assert.match(block, /i\.value=o\.text/, 'shared text does not reach the input');
});

test('the share intake runs on its own after the page loads', () => {
  assert.match(page, /setTimeout\(function\(\)\{try\{novaSharedApply\(\);\}catch\(e\)\{\}\},2600\)/,
    'a share that started the app would never be picked up');
});

test('the bridge self-test knows about consumeShare', () => {
  assert.match(page, /consumeShare/, 'the diagnosis screen does not check the new bridge method');
});

// مسار الإيميوليتر: الصورة تتسلّم زي ما هي، والبعث بيحصل بس لو الطلب قال بعد كام مللي.
test('the shared image is only sent on its own when the caller asks for it', () => {
  const src = page.slice(page.indexOf('function novaSharedApply('));
  const body = src.slice(0, src.indexOf('window.__novaShared'));
  assert.match(body, /pendingAttach=\{name:_am\.name/, 'the shared image no longer becomes the attachment');
  assert.match(body, /if\(o\.sendAfterMs>0\)/, 'the auto-send is unconditional or gone');
  assert.match(body, /send\('typed'\)/, 'the auto-send does not go through the normal send');
});
