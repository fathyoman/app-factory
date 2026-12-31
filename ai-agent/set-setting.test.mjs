/* أداة set_setting: نوفا تغيّر إعداداتها من الشات.
 * التشغيل: node --test ai-agent/set-setting.test.mjs
 *
 * اللي بيتأكد منه فعلًا: الأداة معلنة للموديل، وليها فرع تنفيذ بيرجّع غلاف، ومسجّلة في خريطة
 * القدرات وبوابة الالتزام وجدول تصنيف النتائج ووضع التجربة، وكل إعداد في السجل بينادي دالة
 * موجودة في الصفحة (مش اسم مكتوب وبس)، والكلام اللي فتحي بيقوله بيفتح الأداة في التوجيه.
 * اللي مابيتأكدش منه: إن الإعداد اتغيّر على تليفون حقيقي — ده محتاج جهاز.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const classes = readFileSync(new URL('./tool-result.js', import.meta.url), 'utf8');

test('set_setting معلنة، وليها فرع بيرجّع غلاف، ومسجّلة في كل جدول', () => {
  assert.match(page, /\{name:'set_setting',description:/, 'مش معلنة للموديل');
  assert.ok(page.includes("if(name==='set_setting'){var _sr=nvSetSetting("), 'مفيش فرع تنفيذ');
  assert.ok(page.includes('nvToolRes(String(_sr.code'), 'الفرع مش بيرجّع غلاف نتيجة');
  assert.ok(page.includes("tools:['set_setting']"), 'مش في خريطة القدرات');
  assert.ok(page.includes("set_setting:'reversible',"), 'مش في بوابة الالتزام');
  assert.ok(page.includes(',set_setting:1}'), 'مش في وضع التجربة');
  assert.match(classes, /set_setting:\s+\{ s: 'S', ck: 'read_back'/, 'مش في جدول تصنيف النتائج');
  assert.ok(page.includes('set_setting:function(a){'), 'مفيش سطر خطوة');
});

/* السجل نفسه، مقيَّم من الصفحة: كائن من دوال بس، مفيش نداء وقت التعريف. */
function specs() {
  const at = page.indexOf('var NV_SETTING_SPECS={');
  assert.ok(at > 0, 'NV_SETTING_SPECS مش موجود');
  const open = page.indexOf('{', at);
  let depth = 0;
  for (let i = open; i < page.length; i++) {
    if (page[i] === '{') depth++;
    else if (page[i] === '}') { depth--; if (depth === 0) return (0, eval)('(' + page.slice(open, i + 1) + ')'); }
  }
  assert.fail('NV_SETTING_SPECS مش مقفول');
}

test('كل إعداد في السجل ليه نوع، ونوعه من التلاتة المعروفة', () => {
  const S = specs();
  const ids = Object.keys(S);
  assert.ok(ids.includes('voice'), 'الصوت مش في السجل');
  assert.ok(ids.includes('offline'), 'الوضع بدون نت مش في السجل');
  for (const id of ids) {
    assert.ok(['voice', 'flip', 'choice'].includes(S[id].kind), 'نوع مش معروف: ' + id);
    assert.ok(String(S[id].label || '').trim(), 'إعداد بلا اسم يظهر لفتحي: ' + id);
    if (S[id].kind === 'flip') {
      assert.equal(typeof S[id].on, 'function', id + ' مفيش قارئ');
      assert.equal(typeof S[id].set, 'function', id + ' مفيش كاتب');
    }
    if (S[id].kind === 'choice') {
      assert.ok(Array.isArray(S[id].values) && S[id].values.length, id + ' مفيش قيم');
      assert.equal(typeof S[id].get, 'function', id + ' مفيش قارئ');
    }
  }
});

test('كل دالة بيناديها السجل موجودة في الصفحة (مش اسم مكتوب وبس)', () => {
  const src = page.slice(page.indexOf('var NV_SETTING_SPECS={'), page.indexOf('function nvSettingTruth('));
  /* ٣٠ ديسمبر: voice_on بقى بينادي setVoiceOn — دالة واحدة بيستخدمها الزرار والأداة، بدل ما
     الأداة تكرر جسم toggleVoice (setVoiceIcon + stopSpeech اتنقلوا جواها). عشان كده العدد
     المعقول بقى ٩ مش ١٠، وsetVoiceOn نفسه بيتفحص زي أي اسم تاني. */
  const names = ['setVoiceOn', 'setVoiceIcon', 'stopSpeech', 'toggleNatural', 'natFbOn', 'natFbTog', 'rumbleOn', 'rumbleSet', 'offSet', 'nvAsrCloudOk', 'nvAsrCloudSet', 'vlPick', 'vlList', 'vlState', 'provCfg', 'cleanKey'];
  const used = names.filter((n) => new RegExp('\\b' + n + '\\(').test(src));
  assert.ok(used.includes('setVoiceOn'), 'voice_on مش بينادي setVoiceOn المشتركة');
  assert.ok(used.length >= 9, 'السجل مش بينادي دوال التطبيق الحقيقية: ' + used.join(', '));
  for (const n of used) {
    const defined = new RegExp('function ' + n + '\\(').test(page) || new RegExp('(var|window\\.)' + n + '\\s*=').test(page);
    assert.ok(defined, n + ' متنادية في السجل ومش معرّفة في الصفحة');
  }
});

test('الحالة بتتقرا بعد التغيير، ومفيش كتابة مباشرة لصوت أو وضع بدون نت', () => {
  const body = page.slice(page.indexOf('function nvSetSetting('), page.indexOf('window.nvSetSetting=nvSetSetting;'));
  assert.ok(body.includes("localStorage.getItem('aiVoicePick')"), 'الصوت مش بيتقرا تاني بعد التغيير');
  assert.ok(body.includes('vsEngine()'), 'الرد مش بيقول الصوت اللي بيتكلم فعلًا');
  assert.ok(body.includes('nvToolFail(') && body.includes('nvToolOk('), 'مفيش نجاح/فشل معلن');
  assert.ok(!/localStorage\.setItem\('aiVoicePick'/.test(body), 'الصوت بيتكتب مباشرة بدل vlPick');
  assert.ok(!/localStorage\.setItem\('novaOffline'/.test(body), 'الوضع بدون نت بيتكتب مباشرة بدل offSet');
});

test('كلام فتحي اللي فتح الموضوع بيفتح الأداة في التوجيه', () => {
  const groups = page.slice(page.indexOf('var NV_ROUTE_GROUPS=['), page.indexOf('var NV_ROUTE_GENERAL='));
  const voice = groups.slice(groups.indexOf("{id:'voice'"), groups.indexOf("{id:'control'"));
  const settings = groups.slice(groups.indexOf("{id:'settings'"), groups.indexOf("{id:'self'"));
  assert.ok(voice.includes("'set_setting'"), 'مجموعة الصوت مافيهاش الأداة');
  assert.ok(voice.includes("'كمتون'"), 'كلمة «كمتون» مش في المجموعة');
  assert.ok(settings.includes("'set_setting'"), 'مجموعة الإعدادات مافيهاش الأداة');
  const hints = page.slice(page.indexOf('function hints(t){'), page.indexOf('var hit=nvRoutePick(text);'));
  assert.ok(hints.includes("out.push('set_setting')"), 'مفيش تلميح لتغيير الإعداد');
});

test('البرومبت بيمنع «مالكش صلاحية» ويوجّه للأداة', () => {
  assert.ok(page.includes('نفّذه بالأداة وقول بقى إيه'), 'مفيش تعليم إنها تنفّذ وتقول عملت إيه');
  const cap = page.slice(page.indexOf('var CAP_GROUPS=['), page.indexOf('var CAP_MISSING='));
  assert.ok(cap.includes("tools:['set_setting']"), 'الخريطة مابتقولش للموديل إن عندها الأداة');
});

/* ٣١ ديسمبر (عيب فا على ١٤٤٩): فا قال «تعرف تغير الصوت؟» فنوفا نادت set_setting، والرد كان
   «مفيش صوت بالمعرّف list»، وبعدها اختيار tiny-voca-sa رجع «المخزّن فضل ar». التلات تستات دي
   بتقفل التلات أبواب: العرض قيمة مقبولة، والتحقق على المفتاح الصح، والصوت اللي مش منزّل ما بيتختارش. */
test('value="list" أو فاضية بترجّع قايمة الأصوات مش خطأ', () => {
  const body = page.slice(page.indexOf('function nvSetSetting('), page.indexOf('window.nvSetSetting=nvSetSetting;'));
  const voice = body.slice(body.indexOf("if(s.kind==='voice'){"), body.indexOf("if(s.kind==='flip'){"));
  assert.ok(/if\(!v\|\|v==='list'\)\{return nvToolOk\(nvVoiceListText\(L\)\);\}/.test(voice), 'العرض مش قيمة مقبولة في value');
  const list = page.slice(page.indexOf('function nvVoiceListText('), page.indexOf('function nvSetSetting('));
  assert.ok(list.includes("حالتها") && list.includes('vlState('), 'القايمة مش بتقول حالة كل صوت');
  assert.ok(list.includes('nvVoiceStored()') && list.includes('vsEngine()'), 'القايمة مش بتقول المختار واللي بيتكلم فعلًا');
  assert.ok(page.includes("'مفيش صوت بالمعرّف «'+v+'». دي قايمة الأصوات المتاحة:"), 'رسالة «مش موجود» مش بتقول إنها قايمة');
});

test('التحقق من الاختيار على المفتاح الصح: tiny-voca في arzModel، الباقي في aiVoicePick', () => {
  const body = page.slice(page.indexOf('function nvSetSetting('), page.indexOf('window.nvSetSetting=nvSetSetting;'));
  assert.ok(body.includes("var tkey=(v.indexOf('tiny-voca-')===0)?'arzModel':'aiVoicePick';"), 'التحقق مش بيفرّق بين مفاتيح الأصوات');
  assert.ok(body.includes("localStorage.getItem(tkey)"), 'التحقق مش بيقرا المفتاح اللي vlPick بتكتب فيه');
  const voice = body.slice(body.indexOf("if(s.kind==='voice'){"), body.indexOf("if(s.kind==='flip'){"));
  assert.ok(!voice.includes('بس المخزّن فضل'), 'لسه بيرد برسالة «المخزّن فضل» القديمة في فرع الصوت');
  /* vlPick نفسها: tiny-voca بتكتب arzModel وبترجع قبل aiVoicePick — ده سبب العيب، والتست بيثبّته. */
  const pick = page.slice(page.indexOf('async function vlPick(id,quiet){'), page.indexOf('async function vlPreview(id,quiet){'));
  assert.ok(pick.includes("localStorage.setItem('arzModel',id)"), 'vlPick مش بتكتب arzModel');
  assert.ok(pick.indexOf("localStorage.setItem('arzModel',id)") < pick.indexOf("localStorage.setItem('aiVoicePick',id)"), 'ترتيب الكتابة اتغيّر');
});

test('الصوت اللي مش منزّل ما بيتختارش — و«لسه مش منزّل» من ضمن الحالات', () => {
  const body = page.slice(page.indexOf('function nvSetSetting('), page.indexOf('window.nvSetSetting=nvSetSetting;'));
  for (const st of ["'مش منزّل'", "'لسه مش منزّل'", "'بيتنزّل'", "'محتاج مفتاح'"]) {
    assert.ok(body.includes('st===' + st), 'حالة ناقصة في شرط «مش جاهز»: ' + st);
  }
});

/* ٣١ ديسمبر (لقطة فا على ١٤٤٩): الموديل بعت setting="aiVoicePick" — اسم المفتاح الداخلي اللي
   لقطه من سطر البرومبت — فالاتنين (الفحص المسبق والأداة) رفضوه. الجدول واحد للاتنين. */
test('أسماء المفاتيح الداخلية بتتحوّل لاسم الإعداد من جدول واحد', () => {
  const at = page.indexOf('var NV_SETTING_ALIASES={');
  assert.ok(at > 0, 'مفيش جدول أسماء بديلة');
  const tbl = page.slice(at, page.indexOf('function nvSettingId('));
  for (const [k, v] of [['aivoicepick', 'voice'], ['airumble', 'rumble'], ['ainonet', 'offline'], ['aiprovider', 'provider']]) {
    assert.ok(tbl.includes(k + ":'" + v + "'"), 'الاسم البديل ناقص: ' + k);
  }
  assert.ok(page.includes('set_setting:function(a){var s=nvSettingId('), 'الفحص المسبق مش بيستخدم nvSettingId');
  assert.ok(page.includes('var id=nvSettingId(setting);'), 'nvSetSetting مش بيستخدم نفس الجدول');
  assert.ok(!page.includes("var s=String((a&&a.setting)||'').trim().toLowerCase();if(!s||s==='list')"), 'الفحص المسبق لسه بيقرا الاسم الخام');
});

test('الرفض بيقول الأسماء المقبولة، والحقول اللي في الشاشة بتتقال صراحة', () => {
  assert.ok(page.includes('function nvSettingUnknownText('), 'مفيش رسالة رفض موحّدة');
  const fn = page.slice(page.indexOf('function nvSettingUnknownText('), page.indexOf('function nvSettingTruth('));
  assert.ok(fn.includes('Object.keys(NV_SETTING_SPECS).join'), 'الرسالة مش بتعرض الأسماء المقبولة');
  assert.ok(fn.includes('NV_SETTING_SCREEN_FIELDS'), 'الرسالة مش بتفرّق حقول الشاشة عن الإعدادات');
  assert.ok(fn.includes('مفاتيح تخزين داخلية'), 'الرسالة مش بتقول إن المفاتيح مش قيم');
  for (const f of ['geministyle', 'geminikey', 'elevenlabskey', 'aikt', 'ainabra']) {
    assert.ok(page.includes(f + ':1'), 'حقل شاشة ناقص من القايمة: ' + f);
  }
});

test('سطر البرومبت بيسمّي الإعدادات بس ومش بيحط المفاتيح كأنها قيم', () => {
  const at = page.indexOf('الإعداد بيتنادى باسمه من الأسماء دي بس');
  assert.ok(at > 0, 'سطر البرومبت مش موجود');
  const line = page.slice(at, at + 600);
  for (const id of ['voice', 'voice_on', 'natural', 'fallback', 'rumble', 'offline', 'asr_cloud', 'provider']) {
    assert.ok(line.includes(id), 'اسم إعداد ناقص من البرومبت: ' + id);
  }
  assert.ok(line.includes('مفاتيح تخزين داخلية'), 'البرومبت مش بيقول إن المفاتيح داخلية');
  assert.ok(line.includes('فلتر الهدير تحت 20 هرتز'), 'وصف الهدير راح (nova-notes بيدوّر عليه)');
});
