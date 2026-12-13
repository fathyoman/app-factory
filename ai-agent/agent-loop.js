/* حراس حلقة الوكيل + كشف الأدوات + حماية الكتابة في الذاكرة.
 *
 * كل حاجة هنا بيانات داخلة وبيانات خارجة: مفيش DOM، مفيش شبكة، مفيش تخزين.
 * عشان كده بتتختبر لوحدها في node (ai-agent/agent-loop.test.mjs)، وindex.html
 * بيوصّلها بحلقة الشات في chatGeminiInner و chatOAI و runTool.
 *
 * اللي بتعمله:
 *  - سقف نداءات الأدوات في الدور الواحد، ونداءين فاشلين ورا بعض = جيل واحد من غير أدوات.
 *  - قص نتيجة أي أداة على ٥١٢ توكن (٢٠٤٨ حرف).
 *  - مهلة للأداة (١٠ ثواني) وللشبكة (٣٠ ثانية).
 *  - دور وقف على سقف التوكن ممنوع يشغّل أدواته، ولازم يرد على كل نداء.
 *  - فهرس BM25 على أسماء الأدوات ووصفها: find_tools بيرجّع ٥ أدوات كحد أقصى
 *    بدل ما الـ٦٧ كلهم يتحمّلوا في كل نداء.
 *  - أي قراية لمحتوى غير موثوق في الدور بتخلي الكتابة في الذاكرة وأفعال التليفون
 *    ونداءات الشبكة تسأل الأول.
 */
(function (root) {
  'use strict';

  var LIMITS = {
    toolCallsPerTurn: 5,   // ٥ ندوات أدوات كحد أقصى للدور الواحد
    failStreak: 2,         // نداءين فاشلين ورا بعض → جيل واحد بدون أدوات
    resultChars: 2048,     // ٥١٢ توكن × ٤ حروف
    toolTimeoutMs: 10000,  // مهلة الأداة
    netTimeoutMs: 30000,   // مهلة الشبكة
    toolsShown: 5          // سقف الأدوات المختارة من find_tools
  };

  /* تقدير التوكن بحروف/٤: نفس التقدير اللي اتقاس بيه سقف الطبقة، ومش بديل عن
     tokenizer حقيقي، بس بيمنع إن نص أداة ياكل الشباك. */
  function approxTokens(s) { return Math.ceil(String(s == null ? '' : s).length / 4); }

  var CLIP_MARK = ' … (اتقص: نتيجة الأداة أطول من ٥١٢ توكن)';

  /* نتيجة أداة واحدة أبدًا مش بتعدي ٢٠٤٨ حرف. */
  function clip(s) {
    var t = String(s == null ? '' : s);
    if (t.length <= LIMITS.resultChars) return t;
    return t.slice(0, LIMITS.resultChars - CLIP_MARK.length) + CLIP_MARK;
  }

  /* هل نتيجة الأداة دي فشل؟ نفس الكلمات اللي runToolInner بيرجّعها. */
  var FAIL_RE = /^(خطأ|أداة غير معروفة|مش قادر|مقدرتش|فشل|مش متاح|مفيش )/;
  var UNKNOWN_RE = /^أداة غير معروفة/;

  /* اسم أداة مش موجود في الكتالوج. عمره ما بيتنفذ: محاولة تصحيح واحدة وبعدها كلام. */
  function isUnknownTool(result) { return UNKNOWN_RE.test(String(result == null ? '' : result).trim()); }
  function isFailure(result) {
    if (result === false) return true;
    if (result == null) return true;
    if (typeof result === 'object') {
      if (result.ok === false || result.error) return true;
      return false;
    }
    return FAIL_RE.test(String(result).trim());
  }

  /* حالة الدور الواحد: بتتعمل مع بداية كل رسالة من المستخدم وبتموت معاها. */
  function Turn() {
    this.calls = 0;
    this.fails = 0;
    this.noTools = false;   // الجيل الجاي من غير أدوات (بعد نداءين فاشلين)
    this.capStop = false;   // الدور وقف على سقف التوكن
    this.cut = '';          // سبب الوقف لو حصل
    this.unknown = 0;       // أسماء أدوات مخترعة في الدور
  }

  /* بترجع true لو دي أول مرة (نسمح بمحاولة تصحيح واحدة)، وfalse لو تاني مرة (نقفل الأدوات). */
  Turn.prototype.noteUnknown = function () {
    this.unknown++;
    if (this.unknown >= 2) { this.noTools = true; return false; }
    return true;
  };

  Turn.prototype.canCall = function () {
    return !this.noTools && !this.capStop && this.calls < LIMITS.toolCallsPerTurn;
  };

  /* كل نداء أداة بيتحسب، ولو وصلنا السقف الدور بيقفل الأدوات على طول. */
  Turn.prototype.spend = function (n) {
    this.calls += (n == null ? 1 : n);
    return this.calls <= LIMITS.toolCallsPerTurn;
  };

  Turn.prototype.left = function () { return Math.max(0, LIMITS.toolCallsPerTurn - this.calls); };

  /* نتيجة نداء: نجاح بيصفّر السلسلة، فشلين ورا بعض بيفصلوا الأدوات جيل واحد. */
  Turn.prototype.result = function (ok) {
    if (ok) { this.fails = 0; return; }
    this.fails++;
    if (this.fails >= LIMITS.failStreak) this.noTools = true;
  };

  /* finishReason من الموديل: أي حاجة غير STOP معناها الرد اتقطع، فممنوع تشغيل أدوات. */
  Turn.prototype.finish = function (reason) {
    var r = String(reason || '');
    if (r && r !== 'STOP') { this.capStop = true; this.cut = r; }
  };

  /* الأدوات اللي هتتقدم للموديل في النداء الجاي: undefined = من غير أدوات خالص. */
  Turn.prototype.toolsPayload = function (all) {
    return this.canCall() ? all : undefined;
  };

  /* مهلة أي وعد. بترجع نفس القيمة لو خلص في الوقت، وبترفض بـ timeout لو عدّى. */
  function withTimeout(promise, ms, label) {
    var p = Promise.resolve(promise);
    return new Promise(function (resolve, reject) {
      var done = false;
      var t = setTimeout(function () {
        if (done) return;
        done = true;
        var e = new Error('timeout');
        e.code = 'timeout';
        e.label = label || '';
        reject(e);
      }, ms);
      p.then(function (v) { if (done) return; done = true; clearTimeout(t); resolve(v); },
             function (e) { if (done) return; done = true; clearTimeout(t); reject(e); });
    });
  }

  /* ===== BM25 على كتالوج الأدوات ===== */

  /* تطبيع عربي خفيف: تشكيل وتطويل، أ/إ/آ→ا، ى→ي، ة→ه، وحروف صغيرة. */
  function norm(s) {
    return String(s == null ? '' : s).toLowerCase()
      .replace(/[\u064B-\u0652\u0670\u0640]/g, '')
      .replace(/[أإآٱ]/g, 'ا')
      .replace(/ى/g, 'ي')
      .replace(/ة/g, 'ه')
      .replace(/[^\p{L}\p{N}_]+/gu, ' ')
      .trim();
  }

  /* تجذيع عربي خفيف: بيشيل "ال" والبادىء (و/ب/ك/ف) واللواحق (ي، ه، ت، ات، ين، ون، ها، هم...).
     من غير كده "مهامي" مش بتوصل لـ"مهام"، و"القرآن" مش بتوصل لـ"قران". الحدود متحفظة:
     مش بنجذّع كلمة أقصر من ٤ حروف، ولا بنسيب نتيجة أقصر من ٣. */
  function stem(t) {
    var s = t;
    if (s.length >= 5) s = s.replace(/^(وال|بال|كال|فال|ال)/, '');
    if (s.length >= 4) s = s.replace(/(ها|هم|هن|كم|كن|نا|ات|ين|ون|يه|ية|ي|ه|ت)$/, '');
    return s;
  }

  function terms(s) {
    return norm(s).split(' ').map(stem).filter(function (t) { return t.length > 1 || /\d/.test(t); });
  }

  /* كلمات عربي قصيرة لكل أداة. الوصف بالإنجليزي، والموديل بيسأل بالعربي كتير،
     فالفهرس بيقرا الاتنين. سطر لكل أداة، مش بروميت: مش بيتحسب في التوكن. */
  var AR_HINTS = {
    self_check: 'افحص نفسك الاخطاء المشاكل النواقص',
    save_skill: 'احفظ مهارة مهارات',
    notify: 'اشعار نوتيفيكيشن نبه',
    speak: 'اتكلم صوت قول بصوت عالي',
    toast: 'رسالة قصيرة على الشاشة',
    schedule_reminder: 'منبه تذكير فكرني بعد شوية',
    open_link: 'افتح لينك رابط متصفح',
    share_text: 'شارك نص مشاركة',
    copy_text: 'انسخ نص كوبي',
    calc: 'حاسبة احسب حساب عملية حسابية',
    now: 'الوقت الساعة التاريخ النهارده',
    device_info: 'معلومات الموبايل الموديل اندرويد',
    search_web: 'ابحث الانترنت جوجل نتائج بحث',
    open_url: 'افتح صفحة ويب لينك اقرا موقع',
    create_file: 'اكتب ملف مستند انشئ ملف نص',
    send_whatsapp: 'ابعت واتساب رسالة واتس',
    send_sms: 'ابعت رسالة قصيرة اس ام اس',
    send_email: 'ابعت ايميل بريد',
    open_app: 'افتح تطبيق برنامج',
    save_note: 'احفظ ملاحظة نوتة',
    list_notes: 'اعرض الملاحظات قائمة ملاحظات',
    play_music: 'شغل اغنية موسيقى مزيكا',
    stop_music: 'وقف الاغنية الموسيقى',
    morning_summary: 'ملخص الصبح الطقس النهارده',
    whatsapp_summary: 'ملخص رسايل واتساب الاشعارات',
    flashlight: 'الفلاش الكشاف النور',
    set_volume: 'الصوت علو وطي نسبة',
    add_task: 'ضيف مهمة مهام جديدة',
    list_tasks: 'اعرض المهام قائمة مهام',
    complete_task: 'خلصت مهمة اقفل مهمة',
    list_reminders: 'التذكيرات المنبهات قائمة',
    cancel_reminder: 'الغي تذكير قائم',
    add_routine: 'روتين يومي كل يوم',
    list_routines: 'اعرض الروتين',
    remove_routine: 'امسح روتين',
    add_place_alert: 'تنبيه وصول مكان',
    study_doc: 'مستند مذاكرة ملف دراسة اقرا',
    build_app: 'ابني تطبيق جديد اباتي',
    card_add: 'كارت مراجعة فلاش كارد',
    card_next: 'الكارت الجاي مراجعة',
    tasbeeh: 'تسبيح ذكر عداد',
    wird_log: 'ورد اذكار يومي',
    hifz_log: 'حفظ قران مراجعة',
    muhasaba: 'محاسبة نفس درجة يوم',
    project_new: 'مشروع جديد',
    project_task: 'مهمة في مشروع',
    project_status: 'حالة المشروع تقدم',
    project_log: 'سجل المشروع تقرير',
    time_log: 'سجل وقت دقايق',
    time_report: 'تقرير الوقت',
    compare_text: 'قارن نصين فرق',
    kb_add: 'احفظ معلومة مكتبة معرفة',
    kb_search: 'دور في المكتبة معرفة',
    decision_add: 'سجل قرار',
    decision_search: 'دور في القرارات',
    weekly_report: 'تقرير اسبوعي',
    decision_matrix: 'مصفوفة قرار مقارنة خيارات',
    stats_summary: 'احصاء متوسط وسيط ارقام',
    monte_carlo: 'محاكاة تقدير مخاطرة',
    redact_text: 'اخفي بيانات حساسة',
    secret_scan: 'افحص اسرار تسريب',
    link_check: 'افحص لينك تصيد نصب',
    health_log: 'صحة عادة دواء اعراض',
    asset_add: 'اضف جهاز ضمان صيانة',
    asset_list: 'الاجهزة الضمان الصيانة',
    lab_log: 'تجربة معمل قياس',
    net_check: 'الشبكة النت سرعة'
  };

  var K1 = 1.2, B = 0.75;

  /* فهرس على الأسماء (بوزن ٣) والوصف (بوزن ١). */
  function index(tools) {
    var docs = [];
    (tools || []).forEach(function (t) {
      if (!t || !t.name) return;
      var body = terms(String(t.description || ''));
      var hint = terms(AR_HINTS[t.name] || '');
      var name = terms(String(t.name).replace(/_/g, ' '));
      var toks = [];
      for (var i = 0; i < 3; i++) toks = toks.concat(name);
      toks = toks.concat(name, body, hint, hint);
      docs.push({ name: t.name, tool: t, len: toks.length || 1, tf: count(toks) });
    });
    var df = {};
    docs.forEach(function (d) { Object.keys(d.tf).forEach(function (w) { df[w] = (df[w] || 0) + 1; }); });
    var avg = docs.length ? docs.reduce(function (a, d) { return a + d.len; }, 0) / docs.length : 1;
    return { docs: docs, df: df, avg: avg || 1, n: docs.length };
  }

  function count(list) {
    var m = {};
    list.forEach(function (w) { m[w] = (m[w] || 0) + 1; });
    return m;
  }

  function search(ix, query, k) {
    var cap = Math.max(1, Math.min(k || LIMITS.toolsShown, LIMITS.toolsShown));
    var q = terms(query);
    if (!ix || !ix.docs.length || !q.length) return [];
    var scored = ix.docs.map(function (d) {
      var s = 0;
      q.forEach(function (w) {
        var f = d.tf[w] || 0;
        if (!f) return;
        var dfw = ix.df[w] || 0;
        var idf = Math.log(1 + (ix.n - dfw + 0.5) / (dfw + 0.5));
        s += idf * (f * (K1 + 1)) / (f + K1 * (1 - B + B * d.len / ix.avg));
      });
      return { name: d.name, score: s };
    }).filter(function (x) { return x.score > 0; });
    scored.sort(function (a, b) { return b.score - a.score || a.name.localeCompare(b.name); });
    return scored.slice(0, cap).map(function (x) { return x.name; });
  }

  /* اللي الموديل بيقراه عن الأدوات المختارة: سطر لكل أداة، والوصف مقصوص. */
  function describe(ix, names, maxDesc) {
    var cap = maxDesc || 140;
    var byName = {};
    (ix ? ix.docs : []).forEach(function (d) { byName[d.name] = d.tool; });
    return (names || []).map(function (n) {
      var t = byName[n];
      if (!t) return '';
      var args = [];
      try {
        var props = (t.parameters && t.parameters.properties) || {};
        var req = (t.parameters && t.parameters.required) || [];
        Object.keys(props).forEach(function (k) { args.push(k + (req.indexOf(k) >= 0 ? '*' : '')); });
      } catch (e) {}
      var d = String(t.description || '');
      if (d.length > cap) d = d.slice(0, cap - 1) + '…';
      return '- ' + t.name + (args.length ? '(' + args.join(',') + ')' : '()') + ': ' + d;
    }).filter(Boolean).join('\n');
  }

  /* ===== تلوّث الدور: قراية محتوى غير موثوق ===== */

  /* أدوات بترجّع محتوى مش من كلام صاحب الجهاز. */
  var READS_UNTRUSTED = { search_web: 1, open_url: 1, study_doc: 1, whatsapp_summary: 1 };
  /* كتابة في الذاكرة. */
  var MEMORY_WRITE = { save_note: 1, kb_add: 1, save_skill: 1 };
  /* فعل على التليفون أو نداء شبكة. */
  var PHONE_ACTION = {
    send_whatsapp: 1, send_sms: 1, send_email: 1, open_app: 1, build_app: 1, create_file: 1,
    set_volume: 1, flashlight: 1, play_music: 1, schedule_reminder: 1, add_place_alert: 1
  };
  var NETWORK = { search_web: 1, open_url: 1, build_app: 1 };

  function Taint() { this.reads = []; }

  Taint.prototype.note = function (name) {
    if (READS_UNTRUSTED[name] && this.reads.indexOf(name) < 0) this.reads.push(name);
  };
  Taint.prototype.tainted = function () { return this.reads.length > 0; };
  /* هل الأداة دي محتاجة سؤال قبل ما تشتغل في الدور ده؟ */
  Taint.prototype.mustAsk = function (name) {
    if (!this.tainted()) return false;
    return !!(MEMORY_WRITE[name] || PHONE_ACTION[name] || NETWORK[name]);
  };
  Taint.prototype.why = function (name) {
    if (!this.mustAsk(name)) return '';
    var what = MEMORY_WRITE[name] ? 'الكتابة في الذاكرة' : (PHONE_ACTION[name] ? 'الفعل على التليفون' : 'نداء الشبكة');
    return 'الدور ده قريت فيه محتوى من بره (' + this.reads.join(', ') + ')، فـ' + what + ' محتاج موافقة.';
  };

  /* ===== مسح مثبّت على النص ===== */
  /* بيمسح الصف بس لو النص اللي في الصف لسه هو نفسه اللي شافه اللي بيطلب المسح.
     الصفوف بتتمسح بالـindex في مصفوفة الملاحظات، ومفيش id بيتعاد استخدامه هنا. */
  function forgetPinned(rows, index0, expected) {
    var list = Array.isArray(rows) ? rows : [];
    var i = Number(index0);
    if (!isFinite(i) || i < 0 || i >= list.length) return { ok: false, reason: 'مفيش صف بالرقم ده', rows: list };
    var row = list[i] || {};
    var text = String(row.text == null ? row : row.text);
    if (String(expected == null ? '' : expected).trim() !== text.trim()) {
      return { ok: false, reason: 'النص اتغيّر، مش همسح', rows: list };
    }
    var out = list.slice(0, i).concat(list.slice(i + 1));
    return { ok: true, rows: out, removed: text };
  }

  root.NvLoop = {
    LIMITS: LIMITS,
    approxTokens: approxTokens,
    clip: clip,
    isFailure: isFailure,
    isUnknownTool: isUnknownTool,
    Turn: Turn,
    newTurn: function () { return new Turn(); },
    withTimeout: withTimeout,
    index: index,
    search: search,
    describe: describe,
    Taint: Taint,
    newTaint: function () { return new Taint(); },
    forgetPinned: forgetPinned,
    norm: norm,
    terms: terms,
    READS_UNTRUSTED: READS_UNTRUSTED,
    MEMORY_WRITE: MEMORY_WRITE,
    PHONE_ACTION: PHONE_ACTION,
    NETWORK: NETWORK
  };
})(typeof window !== 'undefined' ? window : globalThis);
