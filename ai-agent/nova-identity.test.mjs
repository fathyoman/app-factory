// The identity block says the same thing every time, from what the app really carries.
//
// Run: node --test ai-agent/nova-identity.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const src = fs.readFileSync(new URL('./nova-identity.js', import.meta.url), 'utf8');
const ctx = vm.createContext({});
vm.runInContext(src + '\n;globalThis.__i=NovaIdentity;', ctx);
const I = ctx.__i;

test('the name on this phone is the name it uses', () => {
  const b = I.block({ name: 'نوفا', groups: [{ t: 'التذكيرات' }] });
  assert.ok(b.startsWith('أنا نوفا:'));
  assert.ok(I.block({ name: '  ' }).startsWith('أنا نوفا:'), 'an empty name must not leave a hole');
});

test('what it does comes from the groups the app carries, not from a wish list', () => {
  const b = I.block({ name: 'نوفا', groups: [{ t: 'التذكيرات' }, { t: 'الملاحظات' }, null, {}] });
  assert.ok(b.includes('التذكيرات، الملاحظات'));
  assert.ok(!b.includes('، ،'), 'an empty group left a separator behind');
});

test('what is not its job is stated, including that it does not choose the provider', () => {
  const b = I.block({ name: 'نوفا' });
  assert.ok(b.includes('مش بختار مزوّد'));
  assert.ok(b.includes('مش بغيّر كودي'));
  assert.ok(b.includes('مش ببعت رسالة'));
});

test('it says plainly when it does not know or cannot, instead of inventing', () => {
  assert.ok(I.block({ name: 'نوفا' }).includes('مش عارف أو مش قادر'));
});

test('a claimed action with no tool behind it is caught, and a real one is not', () => {
  assert.equal(I.claims('فتحت الكاميرا وصورت', []).unbacked, true);
  assert.equal(I.claims('فتحت الكاميرا وصورت', []).action, 'الكاميرا');
  assert.equal(I.claims('شغلت الفلاش', ['flashlight']).unbacked, false);
  assert.equal(I.claims('إزيك يا فتحي', []).action, '');
  assert.equal(I.claims('إزيك يا فتحي', []).unbacked, false);
});

// The page has to use the one block and check claims against the tools that really ran.
test('the page uses the one identity block and logs an unbacked claim', () => {
  const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');
  assert.ok(page.includes('<script src="nova-identity.js"></script>'), 'the module is not loaded');
  const i = page.indexOf('function capIdentity(){');
  assert.ok(i > 0, 'capIdentity is gone');
  const body = page.slice(i, i + 400);
  assert.ok(body.includes('NovaIdentity.block({name:personaName()'), 'capIdentity no longer uses the one block');
  assert.ok(page.includes("window.__nvToolsRan.push(name)"), 'no tool run is recorded');
  assert.ok(page.includes("nvLog('warn','unbacked claim: '+_nvCl.action)"), 'an unbacked claim is not logged');
  assert.ok(page.includes('window.__nvToolsRan=[];'), 'the tool list is never reset per turn');
});

test('the brain is named, and it is not Nova that chooses it', () => {
  const b = I.block({ name: 'نوفا', brain: 'Gemini' });
  assert.ok(b.includes('الدماغ اللي بيرد بيها: Gemini'));
  assert.ok(b.includes('مش مني'));
});

// Fathy's own words: Nova called him "المهندس بيان" and said it did not know the design. The block
// now says who he is and who builds her, and forbids inventing a name for the person she talks to.
test('Nova knows who she talks to and who builds her', () => {
  const b = I.block({ name: 'نوفا' });
  assert.ok(b.includes('فتحي محمد'), 'the owner is not named');
  assert.ok(b.includes('بيطوّرني'), 'the block does not say who builds Nova');
  assert.ok(b.includes('مأناديهوش باسم من عندي'), 'nothing stops an invented name');
  assert.ok(b.includes('مخترعش تصميم'), 'nothing stops an invented design');
});

test('the prompt lead names the owner too, so a reply does not start from a guess', () => {
  const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');
  const i = page.indexOf('function personaLead(');
  const body = page.slice(i, i + 400);
  assert.ok(body.includes('فتحي محمد'), 'personaLead does not name the owner');
  assert.ok(body.includes('ماتناديهوش باسم من عندك'), 'personaLead does not forbid inventing a name');
});


test('the versioned personality contract reaches the shared prompt lead used by non-typed routes', () => {
  const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');
  const i = page.indexOf('function personaLead(){');
  const end = page.indexOf('\nfunction ', i + 20);
  assert.ok(i >= 0 && end > i, 'personaLead boundaries are missing');
  const body = page.slice(i, end);
  assert.ok(body.includes('readPersonalityProfile()'), 'shared prompt does not read the validated profile');
  assert.ok(body.includes('NovaPersonality.normalizeProfile(_rawPersona)'), 'shared prompt does not validate the profile');
  for (const key of ['principles', 'responseContract', 'adaptation', 'trustPolicy']) {
    assert.ok(body.includes('_sharedPersona.' + key), 'shared prompt omits ' + key);
  }
  assert.ok(body.includes('if(_sharedPersona)'), 'invalid/missing profile could alter legacy prompt');
});
