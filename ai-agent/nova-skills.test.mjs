// Which skill answers a message: one, at most two, and none when the words do not point at one.
//
// Run: node --test ai-agent/nova-skills.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const src = fs.readFileSync(new URL('./nova-skills.js', import.meta.url), 'utf8');
const ctx = vm.createContext({});
vm.runInContext(src + '\n;globalThis.__k=NovaSkills;', ctx);
const K = ctx.__k;

const SKILLS = [
  { id: 's1', name: 'الميزانية الشهرية', text: 'احسب مصاريف الشهر وقارنها بالدخل، واقترح تقليل.' },
  { id: 's2', name: 'خطة مذاكرة', text: 'رتّب مواعيد المذاكرة على الأيام، وحط مراجعة قبل الامتحان.' },
  { id: 's3', name: 'وصفة طبخ', text: 'مقادير وخطوات لوصفة مصرية بسيطة.' },
];

test('a message about money picks the budget skill', () => {
  const r = K.pick('عايز أعمل ميزانية الشهر ده وأقارنها بالدخل', SKILLS);
  assert.equal(r.length, 1);
  assert.equal(r[0].id, 's1');
});

test('a message about studying picks the study plan', () => {
  const r = K.pick('رتبلي مواعيد المذاكرة والمراجعة قبل الامتحان', SKILLS);
  assert.equal(r[0].id, 's2');
});

test('a message that points at nothing carries no skill', () => {
  assert.deepEqual(Array.from(K.pick('إزيك يا فتحي، إيه الأخبار', SKILLS)), []);
});

test('two clear skills can both come, but never more than the limit', () => {
  const r = K.pick('ميزانية الشهر وخطة مذاكرة الأيام والمراجعة قبل الامتحان', SKILLS, { max: 2 });
  assert.equal(r.length, 2);
  assert.deepEqual(Array.from(r.map((s) => s.id)).sort(), ['s1', 's2']);
});

test('a skill without an id is never chosen, and a broken skill cannot win', () => {
  const r = K.pick('ميزانية الشهر والدخل', [{ name: 'بلا معرف', text: 'ميزانية' }, { id: 'x', name: '', text: '' }]);
  assert.deepEqual(Array.from(r), []);
});

test('the same word twice does not double the score', () => {
  const once = K.score('ميزانية', SKILLS[0]);
  const twice = K.score('ميزانية ميزانية ميزانية', SKILLS[0]);
  assert.equal(once, twice);
});

test('diacritics and punctuation do not stop a match', () => {
  assert.ok(K.score('المِيزانِيّة؟', SKILLS[0]) >= 1);
});

// The page has to use the fallback when the phone's index picks nothing.
test('the page falls back to his own skills, one at most, and logs the pick', () => {
  const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');
  assert.ok(page.includes('<script src="nova-skills.js"></script>'), 'the module is not loaded');
  const i = page.indexOf('if(!skillBlock&&window.NovaSkills)');
  assert.ok(i > 0, 'the fallback is gone');
  const body = page.slice(i, i + 420);
  assert.ok(body.includes('NovaSkills.pick(text,_mine,{max:1})'), 'the fallback does not ask the selector');
  assert.ok(body.includes('enabledPacks[sk.id]'), 'the fallback ignores which skills are switched on');
  assert.ok(body.includes("nvLog('skill','picked in page: '"), 'the pick is not logged');
});
