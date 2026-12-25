import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

/* عيب فتحي (٢٥ ديسمبر ١٠:٤٦ص): رسالة بتسأل «إيه المطلوب علشان تبني حزم وتبنّها في التطبيق»
   طلعت قايمة «عندك 219 تطبيق متسطب». السبب: أي رسالة فيها «تطبيق» + أي كلمة من لستة طويلة
   كانت بتتحول لطلب قايمة، والقرار بيرجع قبل الموديل. */

function load() {
  const start = page.indexOf('function nvAppsDomain(t){');
  const end = page.indexOf('/* «افتح <تطبيق>»', start);
  assert.ok(start > 0 && end > start, 'دوال نية التطبيقات مش موجودة');
  const norm = page.slice(page.indexOf('function nvArNorm(t){'), page.indexOf('\n}', page.indexOf('function nvArNorm(t){')) + 2);
  const box = {};
  vm.createContext(box);
  vm.runInContext(norm + '\n' + page.slice(start, end) + '\nthis.intent=nvAppsIntent;this.shape=nvAppsListShape;', box);
  return box;
}

test('the message that made Fathy angry does not list apps', () => {
  const b = load();
  const said = [
    'إيه المطلوب علشان تبني حزم وتبنّها في التطبيق؟',
    'ايه المطلوب علشان ابني حزمه واطبقها في التطبيق',
    'عايز اعرف ايه المطلوب علشان الحزم تتبني جوه التطبيق',
    'ايه اللي محتاجه علشان تبني الحزمة وتنزلها في التطبيق',
    'وهي رساله فيها تطبيق بيوم جاي اعرض التطبيقات من غير ما يفكر ده اسمه غباء'
  ];
  for (const t of said) {
    assert.notEqual(b.intent(t, ''), 'list', 'رسالة عن بناء الحزم طلعت قايمة تطبيقات: ' + t);
    assert.notEqual(b.intent(t, ''), 'ask', 'رسالة عن بناء الحزم طلعت سؤال تطبيقات: ' + t);
  }
});

test('a real request for the installed apps still lists them', () => {
  const b = load();
  for (const t of ['اعرض التطبيقات', 'إيه التطبيقات اللي عندي', 'وريني التطبيقات', 'قايمة التطبيقات', 'كام تطبيق عندي', 'التطبيقات']) {
    assert.equal(b.intent(t, ''), 'list', 'طلب صريح للقايمة مابقاش شغال: ' + t);
  }
});

test('a short question about apps asks one question, it does not dump a list', () => {
  const b = load();
  assert.equal(b.intent('عندك تطبيقات؟', ''), 'ask');
  assert.equal(b.intent('فيه برامج على الموبايل؟', ''), 'ask');
});

test('a long message is never a list request, even with the words in it', () => {
  const b = load();
  const long = 'عايز أعرف إيه المطلوب علشان أبني حزم وأطبقها في التطبيق، وكل خطوة إيه اللي محتاجها، والملفات اللي لازم تتعدل، وإزاي أتأكد إن النسخة اشتغلت قبل ما أنزلها.';
  assert.equal(b.intent(long, ''), '');
  assert.ok(b.shape('اعرض التطبيقات'));
  assert.equal(b.shape(long), false);
});

test('build and update talk is off-topic for the apps list', () => {
  const b = load();
  for (const t of ['اعرض حزم التطبيق', 'ايه تحديث التطبيق', 'وريني بناء الحزمة']) {
    assert.notEqual(b.intent(t, ''), 'list', 'كلام عن البناء/التحديث اتقرا طلب قايمة: ' + t);
  }
});
