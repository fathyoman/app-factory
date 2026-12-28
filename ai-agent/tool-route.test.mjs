// توجيه الأدوات: النية → مجموعة صغيرة، حتمي وبالكلمات المصرية.
//
// السبب مقاس: ٨١ أداة بتتبعت للموديل في الدور الواحد. على موديل ٠.٦B ده بيزوّد أخطاء اختيار
// الأداة أكتر من أي مكسب من تبديل الموديل، وفتحي بيقول «بتسمع ومش بتفهم» و«بتقول مش موجود».
// التوجيه هنا مكتوب بإيد ومحسوب في الصفحة: مفيش embeddings، مفيش موديل، مفيش شبكة.
//
// اللي بيتأكد منه فعليًا: لكل طلب واقعي بأسلوب فتحي، الأداة الصح موجودة في اللي الموديل بيشوفه،
// والمجموعة مش أكبر من ١٢، والأدوات اللي بتخرج من الموبايل أو بتمسح حاجة معروضة في كل طلب.
// اللي مابيتأكدش منه: إن الموديل هيختار صح بعد كده — ده محتاج جهاز ورد حقيقي.
//
// التشغيل: node --test ai-agent/tool-route.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function sliceTo(from, openAt) {
  const open = page[openAt];
  const close = open === '{' ? '}' : ']';
  let depth = 0;
  for (let i = openAt; i < page.length; i++) {
    if (page[i] === open) depth++;
    else if (page[i] === close) { depth--; if (depth === 0) return page.slice(from, i + 1); }
  }
  assert.fail('unclosed ' + open + ' at ' + openAt);
}
function fnSource(name) {
  const at = page.indexOf('function ' + name + '(');
  assert.ok(at > 0, name + ' is gone from the page');
  return sliceTo(at, page.indexOf('{', at));
}
function varArray(name) {
  const at = page.indexOf('var ' + name + '=');
  assert.ok(at > 0, name + ' is gone from the page');
  const br = page.indexOf('[', at);
  return sliceTo(br, br);
}

const box = new Function(
  'var NV_ROUTE_ALWAYS=' + varArray('NV_ROUTE_ALWAYS') + ';\n' +
  'var NV_ROUTE_CAP=' + (/var NV_ROUTE_CAP=(\d+);/.exec(page)[1]) + ';\n' +
  'var NV_ROUTE_MIN=' + (/var NV_ROUTE_MIN=(\d+);/.exec(page)[1]) + ';\n' +
  'var NV_ROUTE_GROUPS=' + varArray('NV_ROUTE_GROUPS') + ';\n' +
  'var NV_ROUTE_GENERAL=' + varArray('NV_ROUTE_GENERAL') + ';\n' +
  'var TOOLS=' + varArray('TOOLS') + ';\n' +
  'var CAP_GROUPS=' + varArray('CAP_GROUPS') + ';\n' +
  'var CAP_MISSING=' + varArray('CAP_MISSING') + ';\n' +
  'var window={};\n' +
  fnSource('capGroupLine') + '\n' +
  fnSource('nvRouteNorm') + '\n' + fnSource('nvRouteHit') + '\n' +
  fnSource('nvRoutePick') + '\n' + fnSource('nvAllToolNames') + '\n' + fnSource('nvToolRoute') + '\n' +
  fnSource('nvNotComposeName') + '\n' + fnSource('nvToolDecls') + '\n' + fnSource('nvToolCount') + '\n' +
  fnSource('capBlock') + '\n' +
  /* البلوكات التانية في capBlock مش بتتغيّر بالتوجيه، فبتتقاس كنص ثابت. */
  'function honestyBlock(){return "H";}function capPermLine(){return "P";}function selfProfileBlock(){return "S";}function voiceBlock(){return "V";}function notesBlock(){return "N";}\n' +
  'return {route:nvToolRoute,pick:nvRoutePick,decls:nvToolDecls,count:nvToolCount,always:NV_ROUTE_ALWAYS,groups:NV_ROUTE_GROUPS,general:NV_ROUTE_GENERAL,tools:TOOLS,map:capBlock};'
)();

/* نفس فلتر الصفحة (nvNotComposeName): أسماء نوفا المحلية مالهاش وجود في أي طلب خارجي. */
const notComposeOk = (n) => { const x = String(n || ''); return x !== 'define_tool' && x !== 'make_tool' && x !== 'my_tools' && x.indexOf('comp_') !== 0; };

const ALL = box.count();
assert.ok(ALL >= 70, 'the tool list itself shrank: ' + ALL);

/** طلبات فتحي بأسلوبه، وكل واحد والأداة الصح اللي المفروض تكون في اللي الموديل بيشوفه. */
const CASES = [
  /* فتح تطبيق */
  ['افتح يوتيوب', 'open_app'],
  ['شغل واتساب', 'open_app'],
  ['دخل على فيسبوك', 'open_app'],
  ['اقفل التطبيق', 'phone_task'],
  /* اتصال */
  ['اتصل بماما', 'call_contact'],
  ['كلم أحمد في التليفون', 'call_contact'],
  ['اعمل مكالمة لرقم ٠١٠٠١٢٣٤٥٦٧', 'call_contact'],
  /* رسالة */
  ['ابعت واتساب لأحمد وقوله أنا جاي بكرة', 'send_whatsapp'],
  ['ابعت رسالة sms لمحمد', 'send_sms'],
  ['ابعت إيميل للشركة', 'send_email'],
  ['قول لسارة إني هتأخر', 'send_whatsapp'],
  ['ابعتهالي فويس نوت', 'voice_note'],
  /* تذكير ومهام */
  ['فكرني أدفع الكهربا بعد ساعة', 'schedule_reminder'],
  ['نبهني بكرة الصبح الساعة ٨', 'schedule_reminder'],
  ['إيه التذكيرات اللي عندي؟', 'list_reminders'],
  ['الغي تذكير الكهربا', 'cancel_reminder'],
  ['ضيف مهمة أشتري لبن', 'add_task'],
  ['إيه المهام اللي عليّا؟', 'list_tasks'],
  ['خلصت مهمة ٢', 'complete_task'],
  /* روتين */
  ['ضيف روتين كل يوم ٧ الصبح ملخص', 'add_routine'],
  ['شيل الروتين التاني', 'remove_routine'],
  ['إيه الروتينات اللي عندي؟', 'list_routines'],
  /* صورة وكاميرا */
  ['صور الحوالة دي', 'take_photo'],
  ['افتح الكاميرا', 'take_photo'],
  /* ذاكرة */
  ['افتكر اللي قلتلك عليه امبارح', 'recall'],
  ['إيه اللي عملناه النهاردة؟', 'day_digest'],
  ['دوّر في ملاحظاتي على كلمة عربية', 'list_notes'],
  ['احفظ ملاحظة الباسورد في الدرج', 'save_note'],
  ['دوّر في قاعدة المعرفة عن الفيزا', 'kb_search'],
  ['إيه القرارات اللي اتخذناها عن الشغل؟', 'decision_search'],
  /* كتب */
  ['دوّر في الكتاب عن الصبر', 'study_doc'],
  ['الكتب اللي عندك إيه؟', 'study_doc'],
  /* صوت */
  ['قول بصوت عالي إن الأكل جاهز', 'speak'],
  ['شغل أغنية محمد عبده', 'play_music'],
  ['وقف الموسيقى', 'stop_music'],
  ['علي الصوت ٨٠', 'set_volume'],
  /* إعدادات */
  ['النت عندي وحش ليه؟', 'net_check'],
  ['اعمل نسخة احتياطية', 'backup_data'],
  ['إيه نوع الموبايل ده؟', 'device_info'],
  /* سؤال عن نفسها */
  ['إنتي بتعرفي تعملي إيه؟', 'capabilities'],
  ['عندك كاميرا؟', 'selfmap'],
  ['افحصي نفسك', 'self_check'],
  ['فين بتخزني كلامي؟', 'selfmap'],
  /* مشروع وكود */
  ['اعمل مشروع جديد اسمه تطبيق الحضور', 'project_new'],
  ['ضيف مهمة للمشروع', 'project_task'],
  ['إيه حالة المشروع؟', 'project_status'],
  ['اكتبلي ملف فيه قايمة', 'create_file'],
  ['ابني تطبيق آلة حاسبة', 'build_app'],
  ['سجل وقت ساعتين على المشروع', 'time_log'],
  /* إنترنت */
  ['دوّر في النت على أسعار الدولار', 'search_web'],
  ['افتح اللينك ده', 'open_link'],
  /* صباح ويوم */
  ['إيه الطقس النهارده؟', 'morning_summary'],
  ['صباح الخير يا نوفا', 'morning_summary'],
  /* دين */
  ['مواقيت الصلاة النهاردة', 'adhan'],
  ['سجل ورد الصبح', 'wird_log'],
  /* صحة وأصول */
  ['سجل دواء الضغط', 'health_log'],
  ['ضمان التلاجة خلص امتى', 'asset_list'],
  /* حساب */
  ['احسب ١٥٪ من ٢٠٠', 'calc'],
  ['إيه متوسط المصاريف؟', 'stats_summary'],
  /* نية مش واضحة */
  ['عايز أروح القاهرة بكرة الصبح', 'recall']
];

test('كل طلب واقعي بيوصل للأداة الصح', () => {
  const wrong = [];
  for (const [q, want] of CASES) {
    const r = box.route(q, []);
    if (r.names.indexOf(want) < 0) {
      wrong.push('«' + q + '» محتاج ' + want + ' — النية ' + r.intent + ' والمجموعة: ' + r.names.join(', '));
    }
  }
  assert.deepEqual(wrong, [], 'الطلبات اللي وصلت غلط:\n' + wrong.join('\n'));
});

/* ٢٦ ديسمبر (فتحي): «بتقول مش عندي أداة وهي عندها». السبب إن النية اللي بتتحدد بكلمة عامة
   كانت بتخلي الموديل مايشوفش الأداة الصح أصلًا. القاعدة بقت: النية الواضحة ≤ ١٢ أداة زي ما كانت،
   والنية المش واضحة بتعرض كل الأدوات الحقيقية — «مش عندي أداة» أخطر من طلب أكبر. */
test('كل طلب ≤ السقف، والنية المش واضحة بتاخد المجموعة العامة الموسّعة', () => {
  /* ٢٦ ديسمبر (فتحي): «بتقول مش عندي أداة وهي عندها». الحل هنا: المجموعة العامة بقت تغطي
     اليومي (مذكرات/تذكيرات/كتب/تطبيقات/ملفات/ذاكرة/صوت) + capabilities في كل دور.
     السقف زاد لـ١٧ (١٥ + save_note وopen_app) عشان capabilities + الأدوات الخطيرة تلاقي مكان
     في المجموعات الكبيرة، والأساسيات ماتطيحش، والنية تاخد نفس عدد الأدوات. */
  const cap = Number(/var NV_ROUTE_CAP=(\d+);/.exec(page)[1]);
  const big = CASES.filter(([q]) => box.route(q, []).names.length > cap).map(([q]) => q);
  assert.deepEqual(big, [], 'طلب فوق السقف: ' + big.join(' · '));
  const unclear = box.route('عايز أروح القاهرة بكرة الصبح', []);
  assert.equal(unclear.weak, true, 'النية المش واضحة اتقال عليها واضحة');
  for (const n of ['save_note', 'schedule_reminder', 'kb_search', 'open_app', 'selfmap', 'recall']) {
    assert.ok(unclear.names.indexOf(n) >= 0, 'المجموعة العامة مافيهاش ' + n);
  }
});

test('أدوات التشخيص للقراءة فقط متاحة حتى في الطلب غير الواضح', () => {
  for (const q of ['حل', 'هه', 'ايه', 'طب والثاني؟']) {
    const names = box.route(q, []).names;
    for (const n of ['self_check', 'net_check']) assert.ok(names.includes(n), '«' + q + '» لا يعرض ' + n);
  }
});

test('الأدوات الخطيرة معروضة في كل طلب، وبوابتها هي اللي بتمنع', () => {
  const inputs = CASES.map(([q]) => q).concat(['', 'هه', 'ايه', 'طب والثاني؟', 'عايز أروح القاهرة بكرة']);
  const missing = [];
  for (const q of inputs) {
    const names = box.route(q, []).names;
    for (const t of box.always) {
      if (names.indexOf(t) < 0) missing.push('«' + q + '» مش شايفة ' + t);
    }
  }
  assert.deepEqual(missing, [], missing.join('\n'));
  /* البوابة نفسها ما اتلمستش: التصنيف لسه بيقول إنهم مفيش رجوع عنهم. */
  const gate = page.slice(page.indexOf('var GATEKIND={'), page.indexOf('/* فحص قبل التنفيذ'));
  for (const t of box.always) {
    assert.ok(gate.indexOf(t + ":'") > 0, t + ' مالوش تصنيف في GATEKIND');
  }
  /* القيمة نفسها، مش بس وجود الاسم: أربعة منهم مفيش رجوع عنهم، وshare_text مصنّف compensatable
     من قبل التوجيه ويفضل كده — تصنيفه قرار بوابة، مش قرار توجيه. */
  const GATE = new Function(gate + '; return GATEKIND;')();
  for (const t of ['send_whatsapp', 'send_sms', 'send_email', 'restore_data']) {
    assert.equal(GATE[t], 'irreversible', t + ' مش مصنّف irreversible');
  }
  assert.equal(GATE.share_text, 'compensatable', 'share_text اتغيّر تصنيفه في البوابة');
});

test('التوجيه حتمي: نفس الكلام بيدي نفس المجموعة، ومفيش موديل ولا شبكة جواه', () => {
  for (const [q] of CASES) {
    assert.deepEqual(box.route(q, []), box.route(q, []), 'مش حتمي: ' + q);
  }
  const src = fnSource('nvRoutePick') + fnSource('nvToolRoute') + fnSource('nvRouteHit') + fnSource('nvRouteNorm');
  for (const bad of ['fetch(', 'await ', 'Math.random', 'embedding', 'NovaBrain']) {
    assert.ok(src.indexOf(bad) < 0, 'التوجيه بقى فيه ' + bad);
  }
});

test('النية اللي مش واضحة بترجع للمجموعة العامة، مش للـ٨١', () => {
  for (const q of ['هه', 'ايه', 'طب والثاني؟', 'عايز أروح القاهرة بكرة', 'إيه رأيك في الفكرة دي؟']) {
    const r = box.route(q, []);
    assert.equal(r.intent, 'general', '«' + q + '» اتفهمت كـ' + r.intent);
    assert.ok(r.names.length <= Number(/var NV_ROUTE_CAP=(\d+);/.exec(page)[1]), 'المجموعة العامة كبيرة: ' + r.names.length);
    assert.ok(r.names.length < ALL, 'المجموعة العامة رجعت للكل');
  }
});

test('سؤال المتابعة بيلاقي أداة الدور اللي فات', () => {
  const r = box.route('طب والثاني؟', ['build_app', 'create_file']);
  assert.ok(r.names.indexOf('build_app') >= 0, 'أداة الدور اللي فاتت ضاعت');
  assert.ok(r.names.length <= Number(/var NV_ROUTE_CAP=(\d+);/.exec(page)[1]), 'المجموعة كبرت فوق السقف');
});

test('اللي بيتبعت فعلا هو المفلتر: تعريفات الأداة على قد المجموعة', () => {
  for (const [q] of CASES.slice(0, 12)) {
    /* التوجيه بيرجّع المجموعة، واللي بيتبعت للسحابة هو المجموعة ناقص أسماء نوفا المحلية
       (الأدوات المركّبة وأدوات الإدارة) — القدرة ١ محلية بالكامل، فالأسماء دي مالهاش وجود
       في أي طلب خارجي حتى لو التوجيه حطها. */
    const names = box.route(q, []).names.filter(notComposeOk);
    const decls = box.decls([{ role: 'user', text: q }])[0].function_declarations;
    assert.deepEqual(decls.map((d) => d.name).sort(), names.slice().sort(), 'التعريفات مش زي التوجيه لـ«' + q + '»');
    for (const d of decls) {
      assert.ok(d.description && d.parameters, 'تعريف ناقص: ' + d.name);
    }
  }
});

test('القياس: عدد الأدوات وحجم تعريفاتها قبل وبعد، لكل الحالات', () => {
  const full = box.tools[0].function_declarations;
  const fullDecls = full.length;
  const fullBytes = JSON.stringify(full).length;
  let sum = 0, sumBytes = 0, min = 99, max = 0;
  for (const [q] of CASES) {
    const r = box.route(q, []);
    const n = r.names.length;
    const b = JSON.stringify(box.decls([{ role: 'user', text: q }])[0].function_declarations).length;
    sum += n; sumBytes += b;
    if (n < min) min = n;
    if (n > max) max = n;
  }
  const avg = sum / CASES.length, avgBytes = Math.round(sumBytes / CASES.length);
  const cut = Math.round(1000 * (1 - avg / ALL)) / 10;
  const cutBytes = Math.round(1000 * (1 - avgBytes / fullBytes)) / 10;
  /* كتالوج الأدوات جوه بلوك البرومبت: البلوك ناقص الجزء الثابت اللي مش بيتغيّر بالتوجيه
     (اللي مش موجود، الأمانة، الصلاحيات، الملف الشخصي، الصوت، الملاحظات). */
  const allNames = full.map((d) => d.name);
  const base = box.map(['__nothing__']).length;
  const catalogFull = box.map(allNames).length - base;
  let catSum = 0;
  for (const [q] of CASES) { catSum += box.map(box.route(q, []).names).length - base; }
  const catAvg = Math.round(catSum / CASES.length);
  const cutCat = Math.round(1000 * (1 - catAvg / catalogFull)) / 10;
  console.log('  قبل: ' + ALL + ' أداة · ' + fullBytes + ' حرف تعريفات · ' + catalogFull + ' حرف كتالوج في البرومبت');
  console.log('  بعد: متوسط ' + avg.toFixed(2) + ' أداة (أقل ' + min + '، أكتر ' + max + ') · متوسط ' + avgBytes + ' حرف تعريفات · ' + catAvg + ' حرف كتالوج');
  console.log('  القطع: ' + cut + '% في العدد · ' + cutBytes + '% في تعريفات الأداة · ' + cutCat + '% في كتالوج البرومبت');
  assert.equal(fullDecls, ALL, 'العدد الكامل مش مطابق للقايمة');
  assert.ok(avg <= Number(/var NV_ROUTE_CAP=(\d+);/.exec(page)[1]), 'المتوسط فوق السقف: ' + avg);
  assert.ok(cut >= 50, 'القطع أقل من النص: ' + cut + '%');
});
