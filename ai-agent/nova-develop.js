/* «طورني» — تحليل النواقص وتطوير التطبيق محليًا (٢٤ ديسمبر).
 *
 * فتحي بعت موكاب للصفحة دي، وكان فيها saveNote() بس بتطبع «تم حفظ الملاحظة محلياً»
 * ومش بتحفظ حاجة. دي النسخة الحقيقية:
 *   ١) الملاحظة بتتحفظ على الجهاز (localStorage) وباقية بعد قفل التطبيق.
 *   ٢) بتظهر في السجل بقايمة، كل واحدة بتاريخها.
 *   ٣) «حفظ وتحديث» بتطلّع **اقتراح واحد** من الملاحظات — محلي بالكامل، مفيش أي
 *      مكالمة سحابية، ومفيش تعديل ذاتي. الاقتراح بيتسجّل، والقرار لفتحي.
 *   ٤) مفيش أي حاجة بتطلع بره التطبيق من هنا.
 *
 * مفيش eval ولا تنفيذ لأي كلام مكتوب في الملاحظة: النص بيتبعت كـdata بس.
 */
(function () {
  'use strict';

  var NOTES = 'nova.develop.notes.v1';
  var REQ = 'nova.develop.requests.v1';
  var SUGG = 'nova.develop.suggest.v1';
  var MAX_NOTES = 200;
  var MAX_SUGG = 100;
  var MAX_TEXT = 2000;

  function store() {
    try { return window.localStorage || null; } catch (e) { return null; }
  }

  function read(key, def) {
    var s = store();
    if (!s) { return def; }
    try {
      var raw = s.getItem(key);
      if (!raw) { return def; }
      var v = JSON.parse(raw);
      return Array.isArray(v) ? v : def;
    } catch (e) { return def; }
  }

  function write(key, value) {
    var s = store();
    if (!s) { return false; }
    try { s.setItem(key, JSON.stringify(value)); return true; } catch (e) { return false; }
  }

  function now() { return Date.now(); }

  function clean(text) {
    return String(text == null ? '' : text).replace(/\s+/g, ' ').trim().slice(0, MAX_TEXT);
  }

  /* ---------- التخزين ---------- */

  function notes() { return read(NOTES, []); }
  function suggestions() { return read(SUGG, []); }

  /** بيحفظ ملاحظة. بيرجّع الملاحظة، أو null لو النص فاضي أو التخزين رافض. */
  function addNote(text, at) {
    var t = clean(text);
    if (!t) { return null; }
    var list = notes();
    var item = { text: t, at: Number(at) || now() };
    list.push(item);
    while (list.length > MAX_NOTES) { list.shift(); }
    return write(NOTES, list) ? item : null;
  }

  /* ---------- طلب تطوير منظم: الملف + التغيير + إزاي نتحقق ---------- */
  /* ٢٤ ديسمبر (فتحي): «ملهاش لزمة». الملاحظة لوحدها مالهاش قيمة؛ اللي ليها قيمة إنها تتحول
     لطلب محدد: إيه الملف، إيه التغيير، وإزاي نعرف إنه اشتغل. الخريطة دي بتوصل المنطقة اللي
     في الملاحظة بالملف الحقيقي في المشروع — والتحقق دايمًا حاجة المستخدم يقدر يعملها بنفسه. */
  var AREAS = [
    { k: ['صوت', 'مايك', 'ميكروفون', 'نطق', 'كلام', 'سمع'],
      file: 'ai-agent/index.html + native-tts/',
      change: 'مسارات الصوت: إذن المايك، ترتيب المايك مع «شوف معايا»، والصوت المصري (NativeArz).',
      verify: 'سجّل صوت واحد بالمايك وواحد بالكتابة، وقارن الردين — لازم الاتنين يشتغلوا من غير رسالة إذن.' },
    { k: ['بطء', 'بطيء', 'تقطيع', 'هنج', 'بيهن', 'بطيئة'],
      file: 'ai-agent/index.html (مسار send) + app/src/main/java/.../localbrain/',
      change: 'تقليل الشغل قبل أول رد: تحميل الموديل مرة واحدة، وتقصير السياق في المسار السريع.',
      verify: 'ابعت «السلام» ٣ مرات وقيس كل رد بساعة الموبايل — لازم يبقى أسرع من المرة اللي قبلها.' },
    { k: ['تحديث', 'نسخة', 'حزمة', 'ابديت', 'أب ديت'],
      file: 'ai-agent/index.html (nvUpInstall) + ota/ota.json',
      change: 'التحديث من الشات من غير إعدادات: قراءة الحزمة، التحقق من الأساس، والتطبيق بضغطة.',
      verify: 'لما تنزل حزمة جديدة، لازم تلاقي زرار «حدّث» في الشات وتطبّق من غير ما تفتح الإعدادات.' },
    { k: ['بحث', 'مكتبة', 'كتب', 'قاعدة', 'سلمى'],
      file: 'app/src/main/java/.../knowledge/ArabicText.kt + KnowledgeBridge.kt',
      change: 'البحث على سكيما القاعدة الحقيقية، وتطبيع الكلمات الوظيفية قبل الاستعلام.',
      verify: 'دوّر على كلمة معروفة جوه كتاب — لازم ترجّع نتيجة، مش «مفيش».' },
    { k: ['ذاكرة', 'بيفتكر', 'نسي', 'بينسى', 'وعد'],
      file: 'app/src/main/java/.../engine/PromiseLedger.kt + index.html (الذاكرة)',
      change: 'حفظ الذكرى والوعد على الجهاز واسترجاعهم بعد القفل.',
      verify: 'قول «افتكر إن …»، اقفل التطبيق وافتحه، واسأل — لازم يفتكر.' },
    { k: ['أداة', 'اداة', 'أدوات', 'ادوات'],
      file: 'ai-agent/nova-forge.js + ai-agent/index.html (openTool)',
      change: 'تثبيت الأداة بعد موافقة، وفتح أدوات define_tool من «أدواتي».',
      verify: 'اطلب أداة بسيطة: لازم يطلب موافقة، وتفضل بعد القفل، وتتفتح من «أدواتي».' },
    { k: ['إعدادات', 'اعدادات'],
      file: 'ai-agent/index.html (الإعدادات والشات)',
      change: 'نقل الإعداد لمساره في الشات بدل ما المستخدم يفتح الإعدادات.',
      verify: 'اطلب نفس الحاجة من الشات — لازم تتعمل من غير ما تفتح الإعدادات.' }
  ];
  function requestOf(note) {
    var t = String(note || '').toLowerCase();
    var hit = null;
    for (var i = 0; i < AREAS.length; i += 1) {
      for (var j = 0; j < AREAS[i].k.length; j += 1) {
        if (t.indexOf(AREAS[i].k[j]) >= 0) { hit = AREAS[i]; break; }
      }
      if (hit) { break; }
    }
    return {
      note: String(note || ''),
      file: hit ? hit.file : 'لسه محتاج تحديد',
      change: hit ? hit.change : 'محتاج تفصيل أكتر منك: إيه اللي بيحصل وإيه اللي المفروض يحصل.',
      verify: hit ? hit.verify : 'هنكتب خطوة واحدة تتأكد إن التغيير اشتغل قبل أي تنفيذ.',
      status: 'مستني تنفيذ',
      at: now()
    };
  }
  function requestText(r) {
    return 'الطلب:\n• الملف: ' + r.file + '\n• التغيير: ' + r.change + '\n• التحقق: ' + r.verify;
  }
  function requests() { return read(REQ, []); }
  function addRequest(r) {
    var list = requests();
    list.push(r);
    while (list.length > MAX_NOTES) { list.shift(); }
    return write(REQ, list);
  }

  /* ---------- الاقتراح ---------- */

  /* كلمات بتوجّه الخطوة. الترتيب مقصود: أول تطابق بيكسب، فالناتج واحد ومتوقّع. */
  var RULES = [
    { k: ['صوت', 'مايك', 'ميكروفون', 'نطق', 'كلام'], step: 'ابدأ بالصوت: سجّل رد واحد بنفس الكلام مرتين — مرة بالمايك ومرة بالكتابة — وقارن، وابعتلي الفرق.' },
    { k: ['بطء', 'بطيء', 'تقطيع', 'بيهنج', 'بيهنّج', 'بطيئة'], step: 'قيس الوقت: افتح الشات وابعت «السلام» ثلاث مرات، وقولّي كل رد أخد كام ثانية من ساعة الموبايل.' },
    { k: ['تحديث', 'نسخة', 'حزمة', 'أب ديت', 'ابديت'], step: 'افتح «إيه الجديد» وقولّي الرقم اللي مكتوب — منه نعرف إذا التحديث وصل ولا لأ.' },
    { k: ['بحث', 'مكتبة', 'كتب', 'قاعدة'], step: 'دوّر على كلمة واحدة معروفة في الكتب، وقولّي رجّع نتيجة ولا «مفيش» — ده يفرّق بين قاعدة ناقصة وبحث مكسور.' },
    { k: ['ذاكرة', 'بيفتكر', 'نسي', 'بينسى'], step: 'قول «افتكر إن …» وبعدين اقفل التطبيق وافتحه واسأله — لو ماافتكرش، الذاكرة مش بتتحفظ.' },
    { k: ['أداة', 'اداة', 'أدوات', 'ادوات'], step: 'اطلب أداة واحدة بسيطة (عدّاد) وشوف: بيطلب إذن؟ بيبني؟ بيفضل بعد القفل؟' },
    { k: ['إعدادات', 'اعدادات'], step: 'قولّي إيه اللي كنت محتاج تعمله من الإعدادات — المفروض يتعمل من الشات، وده اللي هنصلحه.' }
  ];

  /** اقتراح واحد محدد من الملاحظات. مفيش شبكة، مفيش تخمين على موديل. */
  function suggest(list) {
    var arr = Array.isArray(list) ? list : notes();
    if (!arr.length) {
      return { step: 'لسه مفيش نواقص متسجلة. اكتب أول واحدة فوق واضغط «حفظ وتحديث».', why: 'empty', at: now() };
    }
    var joined = arr.map(function (n) { return String(n.text || ''); }).join(' ').toLowerCase();
    for (var i = 0; i < RULES.length; i++) {
      var r = RULES[i];
      for (var j = 0; j < r.k.length; j++) {
        if (joined.indexOf(r.k[j]) >= 0) {
          return { step: r.step, why: r.k[j], at: now() };
        }
      }
    }
    /* مفيش كلمة معروفة: الخطوة تبقى عن آخر ملاحظة نفسها، مش كلام عام. */
    var last = arr[arr.length - 1];
    return { step: 'آخر ملاحظة: «' + clean(last.text).slice(0, 120) + '» — عايز أعرف إمتى بتحصل بالظبط، وقبلها كنت بتعمل إيه؟', why: 'last', at: now() };
  }

  function addSuggestion(s) {
    var list = suggestions();
    list.push(s);
    while (list.length > MAX_SUGG) { list.shift(); }
    return write(SUGG, list) ? s : null;
  }

  /* ---------- الشكل ---------- */

  var CSS = ''
    + '#devPage{position:fixed;inset:0;background:#121212;color:#e6e6e6;font-family:Tahoma,Arial,sans-serif;'
    + 'direction:rtl;z-index:60;display:none;flex-direction:column}'
    + '#devPage.open{display:flex}'
    + '#devPage .sbar{display:flex;align-items:center;gap:8px;padding:12px;border-bottom:1px solid #2a2a2a}'
    + '#devPage .sbar button.back{background:transparent;border:0;color:#bb86fc;font-size:22px;padding:4px 10px}'
    + '#devPage .sbody{flex:1;overflow:auto;padding:14px}'
    + '#devPage h2{margin:0 0 4px;font-size:18px;color:#bb86fc}'
    + '#devPage .sub{color:#9aa0a6;font-size:12px;margin-bottom:12px}'
    + '#devPage .card{background:#1e1e1e;border-radius:12px;padding:12px;margin-bottom:12px}'
    + '#devPage textarea{width:100%;box-sizing:border-box;min-height:110px;background:#121212;color:#e6e6e6;'
    + 'border:1px solid #2f2f2f;border-radius:10px;padding:10px;font-family:inherit;font-size:14px}'
    + '#devPage button.act{background:#bb86fc;color:#121212;border:0;border-radius:10px;padding:10px 16px;'
    + 'font-family:inherit;font-size:14px;font-weight:700;margin-top:10px}'
    + '#devPage #logArea{white-space:pre-wrap;font-size:13px;line-height:1.9;color:#cfcfcf;max-height:38vh;overflow:auto}'
    + '#devPage .row{font-size:13px;line-height:1.8;border-bottom:1px solid #262626;padding:6px 0}'
    + '#devPage .when{color:#8b93a1;font-size:11px}';

  function el(tag, cls, text) {
    var d = document.createElement(tag);
    if (cls) { d.className = cls; }
    if (text != null) { d.textContent = String(text); }
    return d;
  }

  function stamp(at) {
    try {
      var d = new Date(Number(at) || 0);
      var p = function (n) { return (n < 10 ? '0' : '') + n; };
      return p(d.getDate()) + '/' + p(d.getMonth() + 1) + ' ' + p(d.getHours()) + ':' + p(d.getMinutes());
    } catch (e) { return ''; }
  }

  function logLine(msg) {
    var a = document.getElementById('logArea');
    if (!a) { return; }
    a.textContent = a.textContent + (a.textContent ? '\n' : '') + msg;
    a.scrollTop = a.scrollHeight;
  }

  function renderLog() {
    var a = document.getElementById('logArea');
    if (!a) { return; }
    a.textContent = '';
    var list = notes();
    var sg = suggestions();
    if (!list.length && !sg.length) { a.textContent = 'جاهز للعمل.'; return; }
    var i;
    for (i = sg.length - 1; i >= 0; i--) {
      var s = el('div', 'row');
      s.appendChild(el('div', null, 'اقتراح: ' + s0(sg[i])));
      s.appendChild(el('div', 'when', stamp(sg[i].at)));
      a.appendChild(s);
    }
    for (i = list.length - 1; i >= 0; i--) {
      var r = el('div', 'row');
      r.appendChild(el('div', null, list[i].text));
      r.appendChild(el('div', 'when', stamp(list[i].at)));
      a.appendChild(r);
    }
  }

  function s0(o) { return (o && o.step) ? String(o.step) : ''; }

  function save() {
    var ta = document.getElementById('devNote');
    var text = ta ? ta.value : '';
    var item = addNote(text);
    if (!item) {
      logLine('الملاحظة فاضية — اكتب حاجة الأول.');
      return false;
    }
    if (ta) { ta.value = ''; }
    var s = suggest(notes());
    addSuggestion(s);
    /* ٢٤ ديسمبر (فتحي): الملاحظة لوحدها مالهاش لزمة. بتتحول لطلب محدد، والطلب مايتسجلش
       غير بموافقة. الكارت بيوري الملف والتغيير والتحقق قبل أي حاجة. */
    var req = requestOf(item.text);
    logLine('طلب التطوير:');
    String(requestText(req)).split('\n').forEach(function (ln) { if (ln) { logLine(ln); } });
    var card = (typeof window !== 'undefined' && typeof window.confirmCard === 'function') ? window.confirmCard : null;
    if (!card) {
      addRequest(req);
      logLine('اتسجل الطلب محليًا (مفيش كارت في النسخة دي).');
      renderLog();
      return true;
    }
    card('طلب تطوير', requestText(req)
      + '\n\nالطلب هيتسجل على جهازك بحالة «مستني تنفيذ». مفيش تعديل بيحصل لوحده، ومفيش حاجة بتطلع من الجهاز.',
      'سجّل الطلب').then(function (ok) {
      if (ok) {
        addRequest(req);
        logLine('اتسجل الطلب بحالة «مستني تنفيذ».');
      } else {
        logLine('ملغيت الطلب — مش هيتسجل.');
      }
      renderLog();
    });
    renderLog();
    return true;
  }

  function build() {
    if (document.getElementById('devPage')) { return; }
    var st = document.createElement('style');
    st.textContent = CSS;
    document.head.appendChild(st);

    var page = el('div');
    page.id = 'devPage';
    var bar = el('div', 'sbar');
    var back = el('button', 'back', '‹');
    back.setAttribute('aria-label', 'رجوع');
    back.onclick = function () { close(); };
    bar.appendChild(back);
    bar.appendChild(el('div', null, 'أداة طورني'));
    page.appendChild(bar);

    var body = el('div', 'sbody');
    var h = el('h2', null, 'أداة طورني');
    body.appendChild(h);
    body.appendChild(el('div', 'sub', 'تحليل النواقص وتطوير التطبيق محلياً'));

    var card = el('div', 'card');
    var ta = el('textarea');
    ta.id = 'devNote';
    ta.placeholder = 'اكتب النواقص أو أفكار التطوير هنا...';
    card.appendChild(ta);
    var btn = el('button', 'act', 'حفظ وتحديث');
    btn.onclick = save;
    card.appendChild(btn);
    body.appendChild(card);

    var logCard = el('div', 'card');
    var la = el('div');
    la.id = 'logArea';
    la.textContent = 'جاهز للعمل.';
    logCard.appendChild(la);
    body.appendChild(logCard);

    body.appendChild(el('div', 'sub', 'كل حاجة هنا محلية: مفيش مكالمة سحابية، ومفيش تعديل ذاتي. الاقتراح بيتسجل والقرار لك.'));
    /* ٢٤ ديسمبر: الحدود بتتقال في الصفحة نفسها بدل ما ندّعي إن التطبيق بيعدّل نفسه. */
    body.appendChild(el('div', 'sub', 'اللي بيحصل هنا: ملاحظتك بتتحول لطلب محدد (الملف + التغيير + إزاي نتحقق) وبيتسجل بعد موافقتك. '
      + 'اللي مابيحصلش هنا: التطبيق مايعدّلش نفسه ومايبنيش حزمة لوحده — التعديل بيتم في المشروع ويرجعلك حزمة، وأي تغيير Kotlin محتاج نسخة كاملة.'));

    page.appendChild(body);
    document.body.appendChild(page);
    renderLog();
  }

  function open() {
    build();
    var p = document.getElementById('devPage');
    if (p) { p.classList.add('open'); }
    renderLog();
  }

  function close() {
    var p = document.getElementById('devPage');
    if (p) { p.classList.remove('open'); }
  }

  /* ---------- ٢٤ ديسمبر: الفحص عند الفتح + تحليل الروتين ---------- */
  /* «طورني» التلقائية: بتفحص الملاحظات والطلبات لما التطبيق يتفتح، وتطلع اقتراح واحد محدد
     (ملف/تغيير/تحقق) في كارت. مفيش تنفيذ من غير موافقة، ومفيش تنفيذ محلي أصلًا —
     البناء بره الجهاز (build-nova-web.yml)، وده بيتقال صريح. */
  function autoPropose() {
    var reqs = requests();
    var nts = notes();
    if (!nts.length) { return null; }
    var last = reqs.length ? reqs[reqs.length - 1] : null;
    if (last && last.status === 'مستني تنفيذ') { return null; }
    var note = nts[nts.length - 1];
    var r = requestOf(note.text);
    return { request: r, noteAt: note.at };
  }
  /* تحليل الروتين: أرقام من بيانات محفوظة على الجهاز بس. الاسم باللي هي بتعمله. */
  function routineFacts() {
    var out = [];
    var nts = notes(), reqs = requests(), sg = suggestions();
    out.push('• ملاحظات «طورني»: ' + nts.length + ' · طلبات مسجلة: ' + reqs.length + ' · اقتراحات: ' + sg.length);
    var areas = {};
    nts.forEach(function (n) {
      var r = requestOf(n.text);
      var k = String(r.file || '').split(' ')[0];
      if (k && k !== 'لسه') { areas[k] = (areas[k] || 0) + 1; }
    });
    var keys = Object.keys(areas).sort(function (a, b) { return areas[b] - areas[a]; });
    if (keys.length) {
      out.push('• أكتر حاجة بتتكرر في ملاحظاتك: ' + keys.slice(0, 3).map(function (k) { return k + ' (' + areas[k] + ')'; }).join(' · '));
    } else {
      out.push('• أكتر حاجة بتتكرر: مش مقيس (لسه مفيش ملاحظات كفاية)');
    }
    out.push('• ده بيشتغل والتطبيق مفتوح بس. مفيش تحليل وهو مقفول — ده محتاج شغل native.');
    return out;
  }
  window.NovaDevelop = {
    open: open, close: close, save: save,
    notes: notes, suggestions: suggestions, suggest: suggest, addNote: addNote,
    requests: requests, addRequest: addRequest, requestOf: requestOf, requestText: requestText,
    autoPropose: autoPropose, routineFacts: routineFacts
  };
  window.nvDevOpen = open;
})();
