/* nova-toolbook: فهرس أدوات نوفا + سجل استخدامها، والاسترجاع قبل البناء.
 *
 * المشكلة اللي بتحلها: نوفا بتنسى إنها عملت أداة، فبتعيد تبنيها من الأول. الملف ده بيقرا
 * الأدوات اللي موجودة فعلًا من سجلاتها (TOOLS وGATEKIND في الصفحة، NovaForge، NovaCompose)
 * وبيعرّض استرجاع قبل البناء، فالتطبيق يسأل «في حاجة زي دي؟» قبل ما يصنع نسخة تانية.
 *
 * اللي ما بيعملهوش (شرط، مش تفضيل):
 *   - مفيش نسخة تانية من تعريفات الأدوات. الفهرس بيتقرا من السجلات وقت السؤال، ومفيش هنا
 *     قايمة أسماء ولا أوصاف محفوظة. لو السجل اتغيّر، الفهرس بيتغيّر في نفس اللحظة.
 *   - البحث ما بينفّذش حاجة: مفيش ولا نداء تنفيذ، وما بيغيّرش حالة ولا برومبت
 *     وما بيدي إذن. أي تشغيل بيمر بالبوابة زي ما هو.
 *   - السجل ما بيحفظش نص خطأ خام ولا باراميترات ولا كلام مستخدم. اللي بيتحفظ: معرّف الأداة
 *     (اللي جاي من الفهرس)، نتيجة من قايمة مقفولة، كود فشل من قايمة مقفولة، وأرقام ووقت.
 *   - الرفض وانتظار الإذن مش فشل: بيتسجلوا بحالتهم وبس، وما بيزودوش عدّاد الإخفاقات.
 *   - ٣ إخفاقات متتالية = تنبيه. مفيش تعطيل تلقائي لأي أداة، لا دلوقتي ولا بعدين.
 *
 * مكان الاستدعاء (لما يتوصل في الصفحة): قبل البناء بس — أول nvForgeMake وقبل ما
 * nvDefineToolLocal يتحقق من التعريف — مش في مسار اختيار الأداة للتنفيذ. قبل المسح،
 * مسار حذف الأداة بينادي forget(id)؛ وprune() بتنضّف أي سجل لأداة اختفت من السجلات.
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
  /* ok نجح، fail فشل، denied اتسأل واترفض، pending مستني إذن. */
  var OUTCOMES = ['ok', 'fail', 'denied', 'pending'];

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

    /* ---------- الفهرس: قراءة من السجلات، مفيش تعريفات هنا ---------- */
    function cloudDecls() {
      var t = root.TOOLS, out = [];
      if (!t) { return out; }
      var groups = Array.isArray(t) ? t : [t];
      groups.forEach(function (g) {
        var d = g && g.function_declarations;
        if (!Array.isArray(d)) { return; }
        d.forEach(function (x) {
          if (x && x.name) { out.push({ name: String(x.name), source: 'cloud', label: '' }); }
        });
      });
      return out;
    }
    function forgeDecls() {
      var f = root.NovaForge;
      if (!f || typeof f.list !== 'function' || typeof f.declName !== 'function') { return []; }
      var list = [];
      try { list = f.list() || []; } catch (e) { return []; }
      return list.map(function (rec) {
        var slots = rec && rec.slots ? rec.slots : {};
        return { name: String(f.declName(rec)), source: 'forge', label: String(slots.name || ''),
          key: String(slots.name || ''), template: String(rec.template || '') };
      });
    }
    function composeDecls() {
      var c = root.NovaCompose;
      if (!c || typeof c.list !== 'function' || typeof c.declName !== 'function') { return []; }
      var list = [];
      try { list = c.list() || []; } catch (e) { return []; }
      return list.map(function (rec) {
        var def = rec && rec.def ? rec.def : {};
        return { name: String(c.declName(rec)), source: 'compose', label: String(def.title_ar || ''),
          key: String(def.name || ''), fp: String(rec.fp || ''), logic: logicOf(def) };
      });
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
    function index() {
      var out = [], seen = {};
      [cloudDecls(), forgeDecls(), composeDecls()].forEach(function (arr) {
        arr.forEach(function (d) {
          if (!d || !d.name || seen[d.name]) { return; }
          seen[d.name] = 1;
          out.push({ id: d.name, source: d.source, kind: kindOf(d.name, d.source),
            label: d.label || '', key: d.key || '', template: d.template || '',
            fp: d.fp || '', logic: d.logic || '' });
        });
      });
      return out;
    }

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
    /* الحد: عدد مدخلات، وبايتات. الأقدم استخدامًا بيتشال الأول. */
    function bound(o) {
      var ids = Object.keys(o).sort(function (a, b) { return (Number(o[a].at) || 0) - (Number(o[b].at) || 0); });
      while (ids.length > MAX_ENTRIES) { delete o[ids.shift()]; }
      var str = JSON.stringify(o);
      while (str.length > MAX_BYTES && ids.length) {
        delete o[ids.shift()];
        str = JSON.stringify(o);
      }
      return o;
    }
    function copy(e) {
      return { at: Number(e.at) || 0, out: String(e.out || ''), code: String(e.code || ''),
        uses: Number(e.uses) || 0, ok: Number(e.ok) || 0, fails: Number(e.fails) || 0,
        bad: Number(e.bad) || 0, alert: !!e.alert };
    }

    /* تسجيل نتيجة استخدام. مفيش نص خام، ومفيش باراميترات، ومفيش كلام مستخدم. */
    function record(id, outcome, code) {
      var key = String(id == null ? '' : id);
      if (!ID_RE.test(key)) { return { ok: false, why: 'bad_id' }; }
      var out = String(outcome == null ? '' : outcome).toLowerCase();
      if (OUTCOMES.indexOf(out) < 0) { return { ok: false, why: 'bad_outcome' }; }
      var c = String(code == null ? '' : code).toLowerCase();
      c = out === 'fail' ? (CODES.indexOf(c) >= 0 ? c : 'unknown') : '';

      var log = readLog();
      var prev = log[key] && typeof log[key] === 'object' ? copy(log[key]) : null;
      var next = prev || { at: 0, out: '', code: '', uses: 0, ok: 0, fails: 0, bad: 0, alert: false };
      next.at = Date.now();
      next.out = out;
      next.code = c;
      next.uses += 1;
      var firstAlert = false;
      if (out === 'ok') {
        next.ok += 1; next.fails = 0; next.alert = false;
      } else if (out === 'fail') {
        next.fails += 1; next.bad += 1;
        if (next.fails >= ALERT_AT && !next.alert) { next.alert = true; firstAlert = true; }
      } else {
        /* رفض أو انتظار إذن: مش فشل. بيقطع سلسلة الإخفاقات ومش بيزودها. */
        next.fails = 0; next.alert = false;
      }
      log[key] = next;
      bound(log);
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
    /* تنضيف ذاتي: أي سجل لأداة مش في الفهرس خلاص بيتشال. */
    function prune() {
      var log = readLog(), known = {}, removed = [];
      index().forEach(function (e) { known[e.id] = 1; });
      Object.keys(log).forEach(function (k) {
        if (!known[k]) { removed.push(k); delete log[k]; }
      });
      if (removed.length) { writeLog(log); }
      return { removed: removed };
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
      try { var v = c.validate(probe); if (v && v.ok && v.def) { d = v.def; } } catch (e) {}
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
          if ((fp && e.fp && e.fp === fp) || (logic && e.logic && e.logic === logic) ||
              (nm && normText(e.key) === nm)) { exact = e; }
        });
        query = defText(r.def);
        pool = idx.filter(function (e) { return e.source === 'compose'; });
      } else if (kind === 'forge') {
        var tpl = String(r.template || ''), want = normText(r.name || '');
        idx.forEach(function (e) {
          if (e.source !== 'forge') { return; }
          if (tpl && e.template === tpl && want && normText(e.key) === want) { exact = e; }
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
          var hit = recall(q);
          return { verdict: hit.match ? 'duplicate' : (hit.similar.length ? 'similar' : 'none'),
            exact: hit.match, similar: hit.similar };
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
