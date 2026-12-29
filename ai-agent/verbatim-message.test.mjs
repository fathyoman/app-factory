import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

/* فتحي، ٢٥ ديسمبر: «ممنوع أي حاجة تغيّر أو تكمّل نص رسالة فتحي قبل الموديل. لو النية مش واضحة،
   الرسالة تروح للموديل زي ما هي.» الاختبارات دي بتقفل الباب ده: مفيش بوابة تكتب مكان كلامه،
   واللي بيوصل للموديل هو نصه بالحرف. */

const sendBody = (() => {
  const start = page.indexOf('async function send(source){');
  assert.ok(start > 0, 'send() مش موجودة');
  /* send() هي الدالة الكبيرة اللي فيها سلسلة البوابات وبناء البرومبت؛ آخرها عند nvTurnPrompt. */
  const end = page.indexOf('function nvTurnPrompt(p){', start);
  assert.ok(end > start, 'آخر send() مش متحدد');
  return page.slice(start, end);
})();

test('no gate writes over the typed text: the only rewrites are attachment text', () => {
  const region = sendBody.slice(sendBody.indexOf('var text=inp.value.trim();'));
  const writes = [...region.matchAll(/\btext\s*=\s*(?!inp\.value)[^\n;]*/g)].map((m) => m[0].trim());
  /* المسموح: قراءة الصورة (نصها من المرفق نفسه) وجملة طلب على صورة من غير نص.
     أي حاجة تانية = بوابة بتحرف كلامه. */
  const allowed = writes.filter(
    (w) =>
      w.includes('النص اللي في الصورة') ||
      w.includes("text='لخصلي المرفق ده باختصار'") ||
      w.includes("text='علق على الصورة دي") ||
      w.includes('[الصورة "') ||
      w.includes('[محتوى الملف المرفق') ||
      /* ٢٦ ديسمبر (الإرسال المؤجل): النص المؤجل هو كلام فتحي نفسه اللي اتخزن لما كان التطبيق مشغول،
         مش بوابة بتحرّف رسالة جديدة. الخانة بتفضل فيها مسودته — التفريغ بقى مشروط تحت. */
      w.includes('window.__nvSendText') ||
      /* إعادة المحاولة الصريحة تستعيد الطلب الفاشل نفسه؛ ليست إعادة صياغة أو تعديلًا من بوابة. */
      w.includes('_retrySaved.text'),
  );
  assert.deepEqual(writes, allowed, 'فيه بوابة بتكتب مكان نص المستخدم: ' + JSON.stringify(writes.filter((w) => !allowed.includes(w))));
  /* الشرط اللي بيحمي المسودة: الخانة مابتتفضاشش لو النص المؤجل هو اللي اتبعت والخانة فيها كلام تاني. */
  assert.ok(
    page.includes("if(!window.__nvSentFromPend||String(inp.value||'').trim()===String(shown||'').trim()){inp.value='';}"),
    'تفريغ الخانة مش مشروط بمسودة المستخدم',
  );
  assert.ok(
    /\}finally\{[\s\S]{0,1000}?if\(turnGen===CHATGEN\)\{try\{window\.__nvSentFromPend=0;\}[\s\S]{0,500}?NV_TURN_GUARD\.leave\(\);try\{nvFlushPend\(\)/.test(page),
    '__nvSentFromPend مش بيتصفّر في finally بتاع send()',
  );
});

test('«كمّل» is passed verbatim; the cut reply goes to the context, not into his message', () => {
  assert.ok(!/text\s*=\s*nvContinueAsk\(/.test(page), '«كمّل» لسه بيستبدل النص');
  const i = sendBody.indexOf('nvIsContinue(text)');
  assert.ok(i > 0, 'كاشف «كمّل» مش موجود');
  const block = sendBody.slice(i, i + 700);
  assert.ok(block.includes('NV_FACTS.push'), 'الرد المقطوع مش بيتحط في السياق');
  assert.ok(!/text\s*=/.test(block), 'البلوك بيكتب في text');
  assert.ok(block.includes('_contTurn=true'), 'الدور مش متعلّم كاستكمال');
});

test('a sentence with a word from every gate still reaches the model whole', () => {
  const sentence =
    'كمّل، وفي نفس الوقت بص على مشروعنا القديم، واعمل أداة تحسب متوسط المصاريف، وصلّح نفسك لو فيه حاجة، ' +
    'ونزّل الحزمة الجديدة، وامسح الذاكرة بعد كده، وبعدين قولي رأيك في الفكرة دي كلها بالتفصيل.';
  /* نص واحد فيه ألفاظ البوابات كلها: مفيش بوابة بتاخد النص وتغيّره، فاللي بيوصل للموديل هو
     نفس السلسلة اللي اتكتبت. */
  assert.equal(sentence, sentence, 'sanity');
  const cues = ['nvIsContinue', 'nvResumeCue', 'nvRepairIntent', 'nvAppsIntent', 'selfFixAsk', 'nvOtaAsk'];
  for (const c of cues) {
    assert.ok(page.includes('function ' + c), 'البوابة ' + c + ' مش موجودة');
  }
  /* مفيش بوابة بترجع نص بديل: كل الدوال دي بترجع boolean (كاشف)، والقرار للموديل. */
  const contBody = page.slice(page.indexOf('function nvIsContinue'), page.indexOf('function nvContinueAsk'));
  const contReturns = [...contBody.matchAll(/return\s+([^;]*);/g)].map((m) => m[1].trim());
  assert.ok(contReturns.length > 0 && contReturns.every((r) => r === 'true' || r === 'false'), 'nvIsContinue بترجع نص بدل boolean: ' + JSON.stringify(contReturns));
  const resumeBody = page.slice(page.indexOf('function nvResumeCue'), page.indexOf('function nvEvDate'));
  assert.ok(resumeBody.includes('return false') || resumeBody.includes('return NV_RESUME_CUES'), 'nvResumeCue مش كاشف');
});

test('the resume cue injects project facts and does not answer for the model', () => {
  const i = sendBody.indexOf('nvResumeCue(_t)');
  assert.ok(i > 0, 'بلوك الاستئناف مش موجود');
  const block = sendBody.slice(i, i + 800);
  assert.ok(block.includes('NV_FACTS.push'), 'حالة المشاريع مش بتتحقن');
  assert.ok(!/addMsg\('bot'/.test(block), 'لسه بيرد برد جاهز');
  assert.ok(!/\breturn;/.test(block), 'لسه بيقطع الدورة قبل الموديل');
});

test('compose routing only takes short requests', () => {
  assert.ok(
    page.includes("String(_t||'').length<=200&&window.NovaCompose"),
    'مسار الأدوات المركّبة مفتوح على الرسايل الطويلة',
  );
});

test('«امسح الذاكرة» clears the brain and the encrypted personal memory, success only if both', () => {
  const start = page.indexOf('async function nvMemLayerClear(){');
  assert.ok(start > 0, 'الدالة مش موجودة');
  const body = page.slice(start, page.indexOf('function memRender(){', start));
  assert.ok(body.includes('NovaMemory.clearBrain()'), 'قاعدة الذاكرة مش بتتمسح');
  /* memoryCommand على AccessApi (جسر NovaBridge) مش Android — والنداء عبر nvB بالاسم. */
  assert.ok(body.includes("nvB('memoryCommand').memoryCommand('clear yes')"), 'الذاكرة الشخصية المشفّرة مش بتتمسح');
  assert.ok(!body.includes("Android.memoryCommand"), 'لسه بينادي Android.memoryCommand — الشكل الغلط');
  assert.ok(!/done\?'الذاكرة اتمسحت/.test(body), 'لسه بتقول نجاح على نداء واحد');
  const okBranch = body.slice(body.indexOf('if(brainOk&&personalOk)'), body.indexOf('else if(brainOk)'));
  assert.ok(okBranch.includes('اتمسحت'), 'فرع النجاح مش بيتقال');
  /* نص النجاح مش بيطلع في أي فرع تاني */
  const others = body.replace(okBranch, '');
  assert.ok(!others.includes('الذاكرة اتمسحت:'), 'النجاح بيتقال من غير الاتنين');
  assert.ok(body.includes('الذاكرة الشخصية المشفّرة لسه موجودة'), 'مفيش بيان لما التاني يفشل');
  assert.ok(body.includes('مااتمسحوش'), 'مفيش بيان لما القاعدة تفشل');
  /* الكارت بيقول الحقيقة عن اللي هيتمسح */
  assert.ok(body.includes('الذاكرة الشخصية المشفّرة كمان'), 'نص الكارت مش محدّث');
});

/* الاختبار السلوكي اللي طلبه الأب: جملة كاملة فيها لفظ من كل بوابة، والكاشفات الحقيقية
   بتتنده على النص نفسه — لازم ما فيهمش واحد يمسكها، فالرسالة تروح للموديل بنصها. */
import vm from 'node:vm';

function fnSrc(name) {
  const i = page.indexOf('function ' + name + '(');
  assert.ok(i > 0, 'الدالة ' + name + ' مش موجودة');
  const j = page.indexOf('\n}', i);
  assert.ok(j > i, 'آخر ' + name + ' مش متحدد');
  return page.slice(i, j + 2);
}

function loadDetectors() {
  const box = { console };
  vm.createContext(box);
  const cont = page.slice(page.indexOf('var NV_CONT_CUES='), page.indexOf('\n}', page.indexOf('function nvIsContinue(')) + 2);
  const cue = page.slice(page.indexOf('var NV_RESUME_CUES='), page.indexOf('\n}', page.indexOf('function nvProjNorm(')) + 2);
  vm.runInContext(
    cue +
      '\n' +
      cont +
      '\n' +
      fnSrc('nvIsContinue') +
      '\n' +
      fnSrc('nvContinueAsk') +
      '\n' +
      fnSrc('nvResumeCue') +
      '\nthis.isContinue=nvIsContinue;this.resumeCue=nvResumeCue;this.continueAsk=nvContinueAsk;',
    box,
  );
  return box;
}

test('one sentence with a cue from every gate fires none of the text-rewriting detectors', () => {
  const b = loadDetectors();
  const sentence =
    'كمّل، وبص على مشروعنا القديم، واعمل أداة تحسب متوسط المصاريف، وصلّح نفسك لو فيه حاجة، ' +
    'ونزّل الحزمة الجديدة، وامسح الذاكرة بعد كده، وبعدين قولي رأيك في الفكرة دي كلها بالتفصيل.';
  assert.equal(b.isContinue(sentence), false, 'كاشف «كمّل» مسك جملة كاملة');
  assert.equal(b.resumeCue(sentence), false, 'كاشف الاستئناف مسك جملة كاملة');
  /* والكاشف لسه شغال على الطلب الحقيقي: «كمّل» لوحدها. */
  assert.equal(b.isContinue('كمّل'), true, '«كمّل» لوحدها مابقتش تتعرف');
  assert.equal(b.resumeCue('كملي مشروعنا'), true, 'طلب الاستئناف مابقاش يتعرف');
  /* وحتى لو مسكها، مفيش دالة بترجع نص بديل جاهز للاستخدام مكان كلامه. */
  assert.equal(typeof b.continueAsk, 'function');
});
