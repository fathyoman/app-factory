/* nova-toolbook: فهرس أدوات نوفا + سجل استخدامها، والاسترجاع قبل البناء.
 *
 * المشكلة اللي بتحلها: نوفا بتنسى إنها عملت أداة، فبتعيد تبنيها من الأول. الملف ده بيقرا
 * الأدوات اللي موجودة فعلًا من سجلاتها وبيعرّض استرجاع قبل البناء، فالتطبيق يسأل
 * «في حاجة زي دي؟» قبل ما يصنع نسخة تانية.
 *
 * القراءة من السجلات نفسها: قايمة TOOLS بتاعة الصفحة (function_declarations)، وGATEKIND
 * لأنواعها، وNovaForge.list() + declName()، وNovaCompose.list() + declName(). الفهرس
 * بيتولّد من اللي في السجلات لحظة السؤال، فمفيش تعريف ولا اسم أداة مكتوب هنا.
 *
 * اللي ما بيعملهوش (شرط، مش تفضيل):
 *   - مفيش نسخة تانية من تعريفات الأدوات. الفهرس بيتقرا من السجلات وقت السؤال، ومفيش هنا
 *     قايمة أسماء ولا أوصاف محفوظة. لو السجل اتغيّر، الفهرس بيتغيّر في نفس اللحظة.
 *   - البحث ما بينفّذش حاجة: مفيش ولا نداء تنفيذ، وما بيغيّرش حالة ولا برومبت
 *     وما بيدي إذن. أي تشغيل بيمر بالبوابة زي ما هو.
 *   - السجل ما بيحفظش نص خطأ خام ولا باراميترات ولا كلام مستخدم. اللي بيتحفظ: معرّف الأداة
 *     (اللي جاي من الفهرس)، نتيجة من قايمة مقفولة، كود فشل من قايمة مقفولة، وأرقام ووقت.
 *   - المعرّفات المسجّلة بس: المعرّف لازم يكون موجود في الفهرس. مش موجود → مفيش كتابة خالص،
 *     ولو المصادر نفسها ناقصة برضه مفيش كتابة — تضييع إشارة أهون من مفتاح من المنادي.
 *     وverified معلومة في الفهرس (قراءة) بس، مش حقل في السجل.
 *   - المهلة (timeout) فشل حقيقي، بس الموديول ما بيفرّقش لوحده بين مهلة تنفيذ ومهلة انتظار
 *     إذن: المنادي هو اللي يبعت الكود الصح. التمييز ده عند الربط، مش هنا، وممنوع نخمّنه.
 *   - الرفض وانتظار الإذن والإلغاء والانقطاع مش فشل: بيتسجلوا بحالتهم وبس، وما بيزودوش
 *     عدّاد الإخفاقات، وما بيصفّروش السلسلة كمان. النجاح الحقيقي بس هو اللي بيصفّرها.
 *   - ٣ إخفاقات متتالية = تنبيه. مفيش تعطيل تلقائي لأي أداة، لا دلوقتي ولا بعدين.
 *
 * الاسترجاع لسه مش موصول بنقاط البناء: الملف بيعرّض beforeBuild() بس، والصفحة لسه ما
 * بتناديوش. لما يتوصل: قبل البناء — أول nvForgeMake وقبل ما nvDefineToolLocal يتحقق من
 * التعريف — مش في مسار اختيار الأداة للتنفيذ. ومسار حذف الأداة بينادي forget(id)؛
 * وprune() بتنضّف أي سجل لأداة اختفت من السجلات، وبس لما تقرا كل المصادر بنجاح.
 *
 * الخزن قابل للحقن (create({store})) عشان التست. الافتراضي: خزن الصفحة (localStorage).
 *
 * الخزن مش مضمون: «مسح بيانات التطبيق» أو إعادة التثبيت بيمسحوا localStorage، والسجل بيرجع
 * فاضي. يعني ده مساعدة للذاكرة على نفس التثبيت، مش مصدر حقيقة، ومش بديل عن إن الأدوات نفسها
 * تفضل محفوظة.
 */
(function (root) {
  'use strict';

  var SCHEMA = 1;
  var LOG_KEY = 'nova.toolbook.log.v1';
  var MAX_ENTRIES = 80;
  var MAX_BYTES = 16000;
  var ALERT_AT = 3;
  var MAX_SIMILAR = 3;
  var ID_RE = /^[A-Za-z0-9][A-Za-z0-9_.:-]{0,63}$/;

  /* أكواد الفشل المحدودة. أي حاجة تانية بتتحوّل لـ unknown، والنص الخام ما بيتخزنش أبدًا. */
  var CODES = ['timeout', 'not_found', 'bad_args', 'tool_error', 'network', 'conflict', 'unknown'];
  /* ok نجح، fail فشل، والباقي محايد: denied اتسأل واترفض، pending مستني إذن،
     cancelled المستخدم لغى، aborted التشغيل اتقطع من غير نتيجة. */
  var OUTCOMES = ['ok', 'fail', 'denied', 'pending', 'cancelled', 'aborted'];

  var mem = {};
  function pageStore() {
    if (root.__novaToolbookStore) { return root.__novaToolbookStore; }
    try { if (typeof localStorage !== 'undefined' && localStorage) { return localStorage; } } catch (e) {}
    return mem;
  }

  /* ---------- نصوص ---------- */
  /* نفس تطبيع البحث بتاع الصفحة لما يكون موجود، عشان «القهوة» و«القهوه» يتقابلوا. */
  function normText(s) {
    var f = root.NovaForge;
    if (f && typeof f.norm === 'function') {
      try { return String(f.norm(String(s == null ? '' : s))); } catch (e) {}
    }
    return String(s == null ? '' : s).toLowerCase().trim().replace(/\s+/g, ' ');
  }
  function words(s) {
    return String(s == null ? '' : s).split(/[^A-Za-z0-9_\u0600-\u06FF]+/)
      .filter(function (w) { return w.length > 1; });
  }

  function make(getStore) {
    function kv() {
      var s = getStore();
      return s && typeof s.getItem === 'function' && typeof s.setItem === 'function' ? s : mem;
    }

    /* ---------- الفهرس: قراءة من السجلات، مفيش تعريفات هنا ----------
       كل قارئ بيرجّع {ok, list}. ok=false معناها إن المصدر ما اتقريش (السجل مش موجود
       أو القراءة وقعت). ده مهم لحاجتين: ممنوع نحكم إن أداة «مش موجودة» وإحنا ما قرياناش،
       وممنوع prune يمسح سجلات على أساس قراءة ناقصة. */
    function cloudDecls() {
      var t = root.TOOLS;
      if (!t) { return { ok: false, list: [] }; }
      var out = [];
      var groups = Array.isArray(t) ? t : [t];
      groups.forEach(function (g) {
        var d = g && g.function_declarations;
        if (!Array.isArray(d)) { return; }
        d.forEach(function (x) {
          if (x && x.name) { out.push({ name: String(x.name), source: 'cloud', label: '' }); }
        });
      });
      return { ok: true, list: out };
    }
    function forgeDecls() {
      var f = root.NovaForge;
      if (!f || typeof f.list !== 'function' || typeof f.declName !== 'function') { return { ok: false, list: [] }; }
      var list = [];
      try { list = f.list() || []; } catch (e) { return { ok: false, list: [] }; }
      return { ok: true, list: list.map(function (rec) {
        var slots = rec && rec.slots ? rec.slots : {};
        return { name: String(f.declName(rec)), source: 'forge', label: String(slots.name || ''),
          key: String(slots.name || ''), template: String(rec.template || ''),
          sig: sigOf({ template: String(rec.template || ''), slots: slots }),
          madeAt: Number(rec.madeAt) || 0 };
      }) };
    }
    function composeDecls() {
      var c = root.NovaCompose;
      if (!c || typeof c.list !== 'function' || typeof c.declName !== 'function') { return { ok: false, list: [] }; }
      var list = [];
      try { list = c.list() || []; } catch (e) { return { ok: false, list: [] }; }
      return { ok: true, list: list.map(function (rec) {
        var def = rec && rec.def ? rec.def : {};
        return { name: String(c.declName(rec)), source: 'compose', label: String(def.title_ar || ''),
          key: String(def.name || ''), fp: String(rec.fp || ''), logic: logicOf(def),
          madeAt: Number(rec.madeAt) || 0 };
      }) };
    }
    /* بصمة مستقرة لكائن بسيط (مفاتيح مرتّبة) — بتتقارن بين الطلب والسجل. */
    function sigOf(o) {
      var v = o && typeof o === 'object' ? o : {};
      var keys = Object.keys(v).sort();
      var parts = keys.map(function (k) {
        var x = v[k];
        return k + ':' + (x && typeof x === 'object' ? sigOf(x) : JSON.stringify(x));
      });
      return '{' + parts.join(',') + '}';
    }
    function readSources() {
      var complete = true, out = [];
      [cloudDecls(), forgeDecls(), composeDecls()].forEach(function (g) {
        if (!g.ok) { complete = false; }
        out = out.concat(g.list);
      });
      return { complete: complete, list: out };
    }
    /* نوع الأداة من جدول الأنواع اللي في الصفحة، والأداة المركّبة بتستنتج نوعها بنفسها. */
    function kindOf(name, source) {
      var g = root.GATEKIND;
      if (g && typeof g === 'object' && g[name]) { return String(g[name]); }
      if (source === 'compose' && root.NovaCompose && typeof root.NovaCompose.kindOf === 'function') {
        try { var k = root.NovaCompose.kindOf(name); if (k) { return String(k); } } catch (e) {}
      }
      return 'unknown';
    }
    function buildIndex(src) {
      var out = [], seen = {};
      src.list.forEach(function (d) {
        if (!d || !d.name || seen[d.name]) { return; }
        seen[d.name] = 1;
        out.push({ id: d.name, source: d.source, kind: kindOf(d.name, d.source),
          label: d.label || '', key: d.key || '', template: d.template || '',
          fp: d.fp || '', logic: d.logic || '', sig: d.sig || '',
          /* وقت بناء الأداة زي ما هو في التعريف الأصلي. مش وقت آخر استخدام. */
          madeAt: Number(d.madeAt) || 0,
          /* قراءة بس: السجل ده اتقرا في قراءة كاملة لكل المصادر. مش حقل في سجل الاستخدام. */
          verified: src.complete });
      });
      return out;
    }
    function index() { return buildIndex(readSources()); }

    /* ---------- السجل ---------- */
    function readLog() {
      try {
        var raw = kv().getItem(LOG_KEY);
        if (!raw) { return {}; }
        var v = JSON.parse(raw);
        return v && typeof v === 'object' && !Array.isArray(v) ? v : {};
      } catch (e) { return {}; }
    }
    function writeLog(o) {
      try { kv().setItem(LOG_KEY, JSON.stringify(o)); return true; } catch (e) { return false; }
    }
    /* طول النص بالبايتات UTF-8، مش بعدد الحروف: العربي بياخد بايتين للحرف، فالسقف
       بعدد الحروف كان بيسمح بضعف الحجم الحقيقي. */
    function byteLength(str) {
      var t = String(str == null ? '' : str);
      try { if (typeof TextEncoder !== 'undefined') { return new TextEncoder().encode(t).length; } } catch (e) {}
      var n = 0;
      for (var i = 0; i < t.length; i += 1) {
        var c = t.charCodeAt(i);
        if (c < 0x80) { n += 1; }
        else if (c < 0x800) { n += 2; }
        else if (c >= 0xd800 && c <= 0xdbff) { n += 4; i += 1; }
        else { n += 3; }
      }
      return n;
    }
    /* الحد: عدد مدخلات، وبايتات. اللي مالوش تنبيه بيتشال الأول، وبعديه الأقدم استخدامًا.
       التنبيه القايم ما بيتشالش بالسقف إلا لو مفيش أي سجل تاني يتشال — التحذير من أداة
       بايظة أهم من سجل أداة سليمة. */
    function bound(o, keep) {
      /* اللي لسه اتكتب ما بيتشالش في نفس الكتابة: السجل الجديد مالوش تنبيه بعد،
         وكان هيقع أول واحد ويضيع قبل ما حد يشوفه. */
      var order = Object.keys(o).map(function (id, i) {
        return { id: id, at: Number(o[id].at) || 0, alert: o[id].alert ? 1 : 0, i: i };
      }).filter(function (x) { return x.id !== keep; })
        .sort(function (a, b) { return (a.alert - b.alert) || (a.at - b.at) || (a.i - b.i); });
      var i = 0;
      while (Object.keys(o).length > MAX_ENTRIES && i < order.length) { delete o[order[i].id]; i += 1; }
      var str = JSON.stringify(o);
      while (byteLength(str) > MAX_BYTES && i < order.length) {
        delete o[order[i].id]; i += 1; str = JSON.stringify(o);
      }
      return o;
    }
    /* at = آخر محاولة (أي نتيجة، حتى المحايدة). okAt = آخر تشغيل ناجح. حقلين منفصلين
       لأن «جرّبتها من شوية» و«اشتغلت من شوية» حاجتين مختلفتين. */
    function copy(e) {
      return { at: Number(e.at) || 0, okAt: Number(e.okAt) || 0, out: String(e.out || ''),
        code: String(e.code || ''), uses: Number(e.uses) || 0, ok: Number(e.ok) || 0,
        fails: Number(e.fails) || 0, bad: Number(e.bad) || 0, alert: !!e.alert };
    }

    /* تسجيل نتيجة استخدام. مفيش نص خام، ومفيش باراميترات، ومفيش كلام مستخدم. */
    function record(id, outcome, code) {
      var key = String(id == null ? '' : id);
      if (!ID_RE.test(key)) { return { ok: false, why: 'bad_id' }; }
      var out = String(outcome == null ? '' : outcome).toLowerCase();
      if (OUTCOMES.indexOf(out) < 0) { return { ok: false, why: 'bad_outcome' }; }
      var c = String(code == null ? '' : code).toLowerCase();
      c = out === 'fail' ? (CODES.indexOf(c) >= 0 ? c : 'unknown') : '';

      /* المعرّفات المسجلة بس، ومفيش كتابة من غير إثبات وجودها. المعرّف اللي شكله سليم
         ومش في الفهرس بيترفض قبل أي كتابة، عشان السجل ما يبقاش مكان يتخزن فيه مفتاح
         جاي من المنادي. ولو المصادر نفسها ناقصة وما لقيناش المعرّف، مفيش كتابة كمان:
         تضييع إشارة أداة مش متأكدين منها أهون من تخزين مفتاح مجهول. */
      var src = readSources();
      var known = buildIndex(src).some(function (e) { return e.id === key; });
      if (!known) { return { ok: false, why: src.complete ? 'not_indexed' : 'index_incomplete' }; }

      var log = readLog();
      var prev = log[key] && typeof log[key] === 'object' ? copy(log[key]) : null;
      var next = prev || { at: 0, okAt: 0, out: '', code: '', uses: 0, ok: 0, fails: 0, bad: 0,
        alert: false };
      next.at = Date.now();
      next.out = out;
      next.code = c;
      next.uses += 1;
      var firstAlert = false;
      if (out === 'ok') {
        next.ok += 1; next.okAt = next.at; next.fails = 0; next.alert = false;
      } else if (out === 'fail') {
        next.fails += 1; next.bad += 1;
        if (next.fails >= ALERT_AT && !next.alert) { next.alert = true; firstAlert = true; }
      }
      /* محايد: رفض، انتظار إذن، إلغاء، انقطاع. الحالات دي مش نجاح ومش فشل، فما بتزوّدش
         عدّاد الإخفاقات وما بتصفّرش السلسلة، والتنبيه اللي اتعمل قبلها بيفضل شغال.
         النجاح الحقيقي بس هو اللي بيصفّر السلسلة ويشيل التنبيه. */
      log[key] = next;
      bound(log, key);
      var saved = writeLog(log);
      return { ok: true, saved: saved, entry: copy(next), alert: next.alert, firstAlert: firstAlert };
    }

    function entry(id) {
      var log = readLog(), e = log[String(id == null ? '' : id)];
      return e && typeof e === 'object' ? copy(e) : null;
    }
    function entries() {
      var log = readLog();
      return Object.keys(log).map(function (k) { return { id: k, entry: copy(log[k]) }; });
    }
    function alerts() {
      return entries().filter(function (x) { return x.entry.alert; }).map(function (x) { return x.id; });
    }
    /* الأداة اتمسحت → سجلها يمسح معاها. */
    function forget(id) {
      var key = String(id == null ? '' : id), log = readLog();
      if (!log[key]) { return { ok: true, removed: false }; }
      delete log[key];
      writeLog(log);
      return { ok: true, removed: true };
    }
    /* تنضيف ذاتي: أي سجل لأداة مش في الفهرس خلاص بيتشال.
       بشرط إن كل المصادر اتقرت بنجاح. مصدر فشل = مفيش حذف خالص (held)، لأن الأداة
       ممكن تكون موجودة في المصدر اللي ما اتقريش. */
    function prune() {
      var src = readSources();
      if (!src.complete) { return { removed: [], held: true }; }
      var log = readLog(), known = {}, removed = [];
      buildIndex(src).forEach(function (e) { known[e.id] = 1; });
      Object.keys(log).forEach(function (k) {
        if (!known[k]) { removed.push(k); delete log[k]; }
      });
      if (removed.length) { writeLog(log); }
      return { removed: removed, held: false };
    }
    function reset() { writeLog({}); return true; }

    /* ---------- الاسترجاع قبل البناء ---------- */
    function ranked(q, pool, boost) {
      var qt = words(q), nq = normText(q);
      return pool.map(function (e) {
        var et = words(e.label + ' ' + e.key + ' ' + e.id);
        var s = 0;
        qt.forEach(function (w) { if (et.indexOf(w) >= 0) { s += 1; } });
        if (nq && normText(e.label).indexOf(nq) >= 0) { s += 10; }
        if (boost) { s += Number(boost(e)) || 0; }
        return { e: e, s: s };
      }).filter(function (x) { return x.s > 0; })
        .sort(function (a, b) { return b.s - a.s; })
        .map(function (x) { return x.e; });
    }
    /* الشكل المهيكل للتعريف زي ما بيتحفظ. لازم التعريف يعدي التحقق الأول، لأن التحقق هو اللي
       بيحط القيم الافتراضية (required وmaxLen وdesc_ar)؛ من غيره البصمة قبل الحفظ ما بتساويش
       اللي بعده. الاسم المؤقت عشان التحقق بيرفض الاسم المكرر على الأداة نفسها. */
    function normDef(def) {
      var c = root.NovaCompose, d = def;
      if (!c || typeof c.validate !== 'function' || !def || typeof def !== 'object') { return d; }
      var probe = {};
      Object.keys(def).forEach(function (k) { probe[k] = def[k]; });
      probe.name = 'probe_tool_zz';
      try {
        var v = c.validate(probe);
        if (v && v.ok && v.def) {
          /* بنرجّع الاسم الأصلي بعد التحقق: التحقق هو اللي بيحط القيم الافتراضية، والاسم
             المؤقت كان بس عشان ما يرفضش الاسم المكرر. البصمة لازم تتحسب على نفس المدخلات
             في الحالتين — الطلب والسجل — وإلا التطابق المؤكد ما بيتلقّطش. */
          var norm = {};
          Object.keys(v.def).forEach(function (k) { norm[k] = v.def[k]; });
          norm.name = String(def.name == null ? '' : def.name);
          d = norm;
        }
      } catch (e) {}
      return d;
    }
    function fpOf(def) {
      var c = root.NovaCompose;
      if (!c || typeof c.fingerprint !== 'function' || !def || typeof def !== 'object') { return ''; }
      try { return String(c.fingerprint(normDef(def)) || ''); } catch (e) { return ''; }
    }
    /* بصمة المنطق: نفس الباراميترز ونفس الخطوات، من غير الاسم والوصف والكلمات.
       ده اللي بيكشف «أعدت بناء نفس الأداة باسم جديد» — البصمة الكاملة بتتغيّر مع الاسم. */
    function logicOf(def) {
      var c = root.NovaCompose;
      if (!c || typeof c.fingerprint !== 'function' || !def || typeof def !== 'object') { return ''; }
      var bare = {}, d = normDef(def);
      Object.keys(d).forEach(function (k) { bare[k] = d[k]; });
      bare.name = 'probe_tool_zz';
      bare.title_ar = '';
      bare.desc_ar = '';
      bare.keywords_ar = [];
      try { return String(c.fingerprint(bare) || ''); } catch (e) { return ''; }
    }
    function defText(def) {
      var d = def && typeof def === 'object' ? def : {};
      var kw = Array.isArray(d.keywords_ar) ? d.keywords_ar.join(' ') : '';
      return [d.title_ar || '', d.name || '', kw].join(' ');
    }

    /* نص حر → نتيجة واحدة أو قايمة قصيرة أو مفيش. */
    function recall(text) {
      var q = normText(text);
      var idx = index();
      if (!q) { return { match: null, similar: [] }; }
      var exact = null;
      idx.forEach(function (e) {
        var lab = normText(e.label), key = normText(e.key);
        if ((lab && lab === q) || (key && key === q) || e.id === String(text)) { exact = e; }
      });
      var similar = ranked(q, idx).filter(function (e) { return !exact || e.id !== exact.id; })
        .slice(0, MAX_SIMILAR);
      return { match: exact, similar: similar };
    }

    /* قبل البناء: req = {kind:'forge'|'compose'|'cloud', name, template, def, text}
     * verdict: duplicate = في أداة مطابقة بالظبط، لازم تتستخدم هي مش نسخة تانية.
     *          similar   = في حاجة قريبة، دي عرض للمستخدم وهو يختار.
     *          none      = مفيش حاجة.
     * الدالة دي قراءة بس: ما بتنفّذش أداة، وما بتغيّرش سجل ولا حالة ولا برومبت. */
    function beforeBuild(req) {
      var r = req && typeof req === 'object' ? req : {};
      var kind = String(r.kind || '').toLowerCase();
      var idx = index();
      var exact = null, query = '', pool = idx, boost = null;

      if (kind === 'compose' && r.def && typeof r.def === 'object') {
        var fp = fpOf(r.def), logic = logicOf(r.def), nm = normText(r.def.name);
        idx.forEach(function (e) {
          if (e.source !== 'compose') { return; }
          /* مكرر = بصمة متطابقة بس. نفس الاسم ببصمة مختلفة = قريب، مش مكرر. */
          if (fp && e.fp && e.fp === fp) { exact = e; }
        });
        query = defText(r.def);
        pool = idx.filter(function (e) { return e.source === 'compose'; });
        /* نفس المنطق باسم ووصف تانيين = قريب، بيتعرض للمستخدم يختار. مش «مكرر». */
        boost = function (e) { return logic && e.logic === logic ? 5 : 0; };
      } else if (kind === 'forge') {
        var tpl = String(r.template || ''), want = normText(r.name || '');
        var fsig = r.slots && typeof r.slots === 'object'
          ? sigOf({ template: tpl, slots: r.slots }) : '';
        idx.forEach(function (e) {
          if (e.source !== 'forge') { return; }
          /* مكرر = نفس القالب ونفس الاسم ونفس الخانات. من غير الخانات ما نقدرش نجزم. */
          if (tpl && e.template === tpl && want && normText(e.key) === want && fsig && e.sig === fsig) {
            exact = e;
          }
        });
        query = want || normText(r.text || '');
        pool = idx.filter(function (e) { return e.source === 'forge'; });
        /* نفس القالب = قريب، حتى لو الاسم مختلف. */
        boost = function (e) { return tpl && e.template === tpl ? 5 : 0; };
      } else if (kind === 'cloud') {
        var name = String(r.name || '');
        idx.forEach(function (e) { if (e.source === 'cloud' && e.id === name) { exact = e; } });
        query = normText(r.text || r.name || '');
        pool = idx.filter(function (e) { return e.source === 'cloud'; });
      } else {
        var q = normText(r.text || r.name || '');
        if (q) {
          /* بحث نصي بس: ما ينفعش يعلّم «مكرر» — مفيش تعريف نقارن بيه. عرض للمستخدم. */
          var hit = recall(q);
          var sim = hit.match ? [hit.match].concat(hit.similar) : hit.similar;
          return { verdict: sim.length ? 'similar' : 'none', exact: null, similar: sim.slice(0, MAX_SIMILAR) };
        }
      }

      var similar = query ? ranked(query, pool, boost) : [];
      similar = similar.filter(function (e) { return !exact || e.id !== exact.id; }).slice(0, MAX_SIMILAR);
      return { verdict: exact ? 'duplicate' : (similar.length ? 'similar' : 'none'),
        exact: exact, similar: similar };
    }

    return {
      LOG_KEY: LOG_KEY,
      MAX_ENTRIES: MAX_ENTRIES,
      MAX_BYTES: MAX_BYTES,
      ALERT_AT: ALERT_AT,
      CODES: CODES.slice(),
      OUTCOMES: OUTCOMES.slice(),
      index: index,
      byteLength: byteLength,
      record: record,
      entry: entry,
      entries: entries,
      alerts: alerts,
      forget: forget,
      prune: prune,
      reset: reset,
      recall: recall,
      beforeBuild: beforeBuild
    };
  }

  var api = make(function () { return pageStore(); });
  /* خزن بديل للتست أو لصفحة تانية. */
  api.create = function (opts) {
    var o = opts && typeof opts === 'object' ? opts : {};
    var store = o.store;
    return make(function () { return store || pageStore(); });
  };
  api.SCHEMA = SCHEMA;
  root.NovaToolbook = api;
})(typeof window !== 'undefined' ? window : globalThis);
