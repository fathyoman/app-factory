/* طبقة المهام: نوفا تفهم إن الطلب محتاج شغل، تخطّط خطوات بأنواع محددة، تتحقق من كل خطوة قبل ما
   تنفّذها، تعيد المحاولة بعدد محدود، تكتشف إنها واقفة، وتكمل من حيث وقفت لو التطبيق اتقفل.
   قواعد ثابتة: محلي بالكامل (مفيش أي نداء شبكة هنا)، مفيش تنفيذ كود حر (الحساب
   بparser مكتوب بإيدنا مش eval)، أي خطوة أثرها خارجي بتقف وتطلب موافقة قبل ما تشتغل، وكل خطوة
   ليها تراجع. اللي بيتحفظ: الحالة نفسها في localStorage مش في الذاكرة بس. */
(function (root) {
  'use strict';

  var VERSION = 1;
  var KEY = 'novaTaskV1';
  var MAX_ATTEMPTS = 2;

  function now() { return Date.now(); }
  function uid(p) { return p + '-' + now().toString(36) + '-' + Math.random().toString(36).slice(2, 6); }
  function lat(s) {
    return String(s == null ? '' : s)
      .replace(/[\u0660-\u0669]/g, function (d) { return String(d.charCodeAt(0) - 0x0660); })
      .replace(/[\u06F0-\u06F9]/g, function (d) { return String(d.charCodeAt(0) - 0x06F0); });
  }
  function fmt(n) {
    var v = Number(n);
    if (!isFinite(v)) { return String(n); }
    var r = Math.round(v * 1e6) / 1e6;
    return String(r);
  }

  /* ---------- الحساب: parser صغير بدل eval ---------- */
  function calc(src) {
    var s = lat(src).replace(/[×xX]/g, '*').replace(/[÷]/g, '/');
    var t = s.match(/[0-9]+(?:\.[0-9]+)?|[+\-*/()]/g);
    if (!t || !t.length) { return { ok: false, why: 'مفيش أرقام في التعبير' }; }
    var i = 0;
    function peek() { return t[i]; }
    function expr() {
      var v = term();
      while (peek() === '+' || peek() === '-') { var op = t[i++]; var r = term(); v = op === '+' ? v + r : v - r; }
      return v;
    }
    function term() {
      var v = un();
      while (peek() === '*' || peek() === '/') {
        var op = t[i++]; var r = un();
        if (op === '/') { if (r === 0) { throw new Error('قسمة على صفر'); } v = v / r; } else { v = v * r; }
      }
      return v;
    }
    function un() {
      if (peek() === '-') { i++; return -un(); }
      if (peek() === '(') {
        i++; var v = expr();
        if (t[i] !== ')') { throw new Error('قوس مفتوح من غير قفل'); }
        i++; return v;
      }
      var n = Number(t[i]);
      if (!isFinite(n)) { throw new Error('الرقم مش مفهوم: ' + t[i]); }
      i++; return n;
    }
    try {
      var out = expr();
      if (i < t.length) { throw new Error('فيه حاجة زيادة في التعبير'); }
      if (!isFinite(out)) { throw new Error('الناتج مش رقم'); }
      return { ok: true, value: out };
    } catch (e) {
      return { ok: false, why: (e && e.message) || 'التعبير مش مفهوم' };
    }
  }

  /* PREV في التعبير معناه نتيجة خطوة الحساب اللي قبلها — ودي اللي بتتحقق منها الخطوة قبل التنفيذ. */
  function withPrev(input, ctx) {
    var e = String((input && input.expr) || '');
    if (e.indexOf('PREV') < 0) { return { ok: true, expr: e }; }
    var p = ctx && ctx.prevCalc;
    if (p === undefined || p === null || !isFinite(Number(p))) { return { ok: false, why: 'مفيش نتيجة حساب قبلها أعمل عليها' }; }
    return { ok: true, expr: e.replace(/PREV/g, '(' + fmt(p) + ')') };
  }

  /* ---------- أنواع الخطوات ---------- */
  var KINDS = {
    calc: {
      label: 'حساب',
      effect: 'none',
      /* التحقق قبل التنفيذ: التعبير بيتفهم واعتماداته موجودة، من غير ما نثبت الناتج */
      verify: function (input, ctx) {
        var w = withPrev(input, ctx);
        if (!w.ok) { return { ok: false, why: w.why }; }
        var c = calc(w.expr);
        if (!c.ok) { return { ok: false, why: c.why }; }
        return { ok: true, preview: 'التعبير مفهوم: ' + w.expr };
      },
      run: function (input, ctx) {
        var w = withPrev(input, ctx);
        if (!w.ok) { return { ok: false, why: w.why }; }
        var c = calc(w.expr);
        return c.ok ? { ok: true, value: c.value, why: '' } : { ok: false, why: c.why };
      },
      undo: function () { return { ok: true, why: 'الحساب مش بيغيّر حاجة على الجهاز' }; }
    },
    lookup: {
      label: 'بحث محلي',
      effect: 'none',
      verify: function (input) {
        var q = String((input && input.q) || '').trim();
        if (!q) { return { ok: false, why: 'مفيش كلمة أدور بيها' }; }
        var K = root.NovaKnowledgePage;
        if (!K || typeof K.search !== 'function') { return { ok: false, why: 'فهرس الكتب مش محمّل على الصفحة' }; }
        return { ok: true, preview: 'هيدور محليًا عن: ' + q };
      },
      run: function (input) {
        var q = String((input && input.q) || '').trim();
        var K = root.NovaKnowledgePage;
        if (!K || typeof K.search !== 'function') { return { ok: false, why: 'فهرس الكتب مش محمّل على الصفحة' }; }
        var r = null;
        try { r = K.search(q); } catch (e) { return { ok: false, why: (e && e.message) || 'البحث المحلي رمى' }; }
        var hits = (r && r.hits) || [];
        if (!hits.length) { return { ok: false, why: 'مفيش نتيجة محلية للسؤال ده' }; }
        var h = hits[0];
        return { ok: true, value: { text: String(h.text || h.snippet || '').slice(0, 400), source: h.source || h.book || '', n: hits.length } };
      },
      undo: function () { return { ok: true, why: 'البحث مش بيغيّر حاجة على الجهاز' }; }
    },
    /* خطوة بتستخدم سجل الأدوات اللي التطبيق عنده فعلًا (`runTool`). القدرة بتزيد بأداة جديدة،
       مش بإعادة كتابة المخطط. الأداة اللي أثرها برّه الجهاز بتحتاج موافقة قبل ما تشتغل. */
    tool: {
      label: 'أداة',
      effect: 'none',
      verify: function (input, ctx, step) {
        var name = String((input && input.name) || '');
        if (!name) { return { ok: false, why: 'مفيش اسم أداة' }; }
        if (typeof root.runTool !== 'function') { return { ok: false, why: 'سجل الأدوات مش محمّل في الصفحة' }; }
        var known = toolNames();
        if (known.length && known.indexOf(name) < 0) { return { ok: false, why: 'الأداة مش موجودة في السجل: ' + name }; }
        if (EXTERNAL_TOOLS.indexOf(name) >= 0 && step && step.approved !== true) {
          return { ok: false, why: 'الأداة ' + name + ' أثرها برّه الجهاز ومحتاجة موافقة' };
        }
        return { ok: true, preview: 'هستعمل الأداة ' + name };
      },
      run: function (input) {
        var name = String((input && input.name) || '');
        return Promise.resolve(root.runTool(name, (input && input.args) || {})).then(function (r) {
          if (r && r.error) { return { ok: false, why: String(r.error) }; }
          var txt = '';
          if (typeof r === 'string') { txt = r; }
          else if (r && typeof r === 'object') { txt = String(r.text || r.result || r.answer || ''); }
          if (!txt) { txt = String(r == null ? '' : r); }
          /* الأداة بترجّع جملة صادقة بدل ما ترمي لما حاجة ناقصة (جسر، صلاحية، نت). الجملة دي
             فشل خطوة مش نتيجة: الطبقة بتوقف وتقول السبب بدل ما تجمّع رد على «مش متاح». */
          if (/مش متاح|غير متاح|مش موجود في النسخة|محتاج تحديث التطبيق|محتاج إذن|مش مسموح/.test(txt)) {
            return { ok: false, why: txt };
          }
          return { ok: true, value: { name: name, text: txt } };
        }).catch(function (e) { return { ok: false, why: (e && e.message) || 'الأداة رميت' }; });
      },
      undo: function (input) {
        var name = String((input && input.name) || '');
        if (EXTERNAL_TOOLS.indexOf(name) >= 0) { return { ok: false, why: 'الأداة دي أثرها برّه ومش بترجع لوحدها' }; }
        return { ok: true, why: 'الأداة دي قراءة بس' };
      }
    },
    compare: {
      label: 'مقارنة محلية',
      effect: 'none',
      verify: function (input, ctx) {
        var looks = ((ctx && ctx.values) || []).filter(function (v) { return v && v.kind === 'lookup'; });
        if (looks.length < 2) { return { ok: false, why: 'محتاج نتيجتين بحث محليتين أقارن بينهم، الموجود ' + looks.length }; }
        return { ok: true, preview: 'هحط النتيجتين جنب بعض بمصادرهم' };
      },
      run: function (input, ctx) {
        var looks = ((ctx && ctx.values) || []).filter(function (v) { return v && v.kind === 'lookup'; }).slice(-2);
        if (looks.length < 2) { return { ok: false, why: 'محتاج نتيجتين بحث محليتين' }; }
        var pairs = looks.map(function (v, i) {
          return { n: i + 1, source: String((v.value && v.value.source) || 'مصدر محلي'), text: String((v.value && v.value.text) || '').slice(0, 300) };
        });
        return { ok: true, value: { pairs: pairs, note: 'جنب بعض بمصادرهم، من غير حكم من برّه' } };
      },
      undo: function () { return { ok: true, why: 'المقارنة عرض نص بس' }; }
    },
    compose: {
      label: 'تجميع الرد',
      effect: 'none',
      verify: function (input, ctx) {
        if (!ctx || !ctx.values || !ctx.values.length) { return { ok: false, why: 'مفيش نتائج خطوات أجمّعها' }; }
        return { ok: true, preview: 'هجمّع الرد من ' + ctx.values.length + ' نتيجة' };
      },
      run: function (input, ctx) {
        var vals = (ctx && ctx.values) || [];
        if (!vals.length) { return { ok: false, why: 'مفيش نتائج خطوات أجمّعها' }; }
        var lines = [];
        /* الخطوة الأخيرة هي النتيجة، فمش بتتكرر كسطر خطوة */
        for (var i = 0; i < vals.length - 1; i++) {
          var v = vals[i];
          if (!v) { continue; }
          if (v.kind === 'calc') { lines.push('خطوة ' + (i + 1) + ' (حساب): ' + fmt(v.value)); }
          else if (v.kind === 'lookup') { lines.push('خطوة ' + (i + 1) + ' (بحث): ' + String(v.value.source || 'مصدر محلي') + ' — ' + String(v.value.text || '').slice(0, 200)); }
          else if (v.kind === 'tool') { lines.push('خطوة ' + (i + 1) + ' (أداة ' + String((v.value && v.value.name) || '') + '): ' + String((v.value && v.value.text) || '').slice(0, 200)); }
          else if (v.kind === 'compare' && v.value && v.value.pairs) {
            v.value.pairs.forEach(function (pp) { lines.push('(' + pp.n + ') ' + pp.source + ': ' + String(pp.text || '').slice(0, 200)); });
          }
        }
        var lastV = vals[vals.length - 1];
        if (lastV) {
          lines.push('النتيجة: ' + (lastV.kind === 'calc' ? fmt(lastV.value)
            : (lastV.kind === 'compare' ? String(((lastV.value && lastV.value.pairs) || []).length) + ' نتيجة بحث محلي جنب بعض'
              : (lastV.kind === 'tool' ? String((lastV.value && lastV.value.text) || '').slice(0, 200)
                : String((lastV.value && lastV.value.text) || '').slice(0, 200)))));
        }
        var text = lines.join('\n');
        return text ? { ok: true, value: text, why: '' } : { ok: false, why: 'الخطوات خلصت من غير نتيجة تتقال' };
      },
      undo: function () { return { ok: true, why: 'التجميع نص بس، مفيش تغيير على الجهاز' }; }
    }
  };

  /* أسماء الأدوات من السجل اللي الصفحة بتحمّله، والأدوات اللي أثرها برّه الجهاز. */
  var EXTERNAL_TOOLS = ['schedule_reminder', 'cancel_reminder', 'notify', 'speak', 'open_link', 'share_text',
    'call_contact', 'send_message', 'send_telegram', 'search_web', 'build_app', 'create_file', 'asset_add'];
  function toolNames() {
    var out = [];
    try {
      var t = root.TOOLS;
      if (t && t[0] && t[0].function_declarations) {
        for (var i = 0; i < t[0].function_declarations.length; i++) { out.push(String(t[0].function_declarations[i].name || '')); }
      }
    } catch (e) {}
    return out.filter(Boolean);
  }

  /* ---------- التخطيط: حتمي، من غير موديل ---------- */
  var CONNECT = /\s*(?:،|,)?\s*(?:و\s*)?(?:بعد\s*كده|بعد\s*كذا|وبعدين|بعدين|بعدها|ثم)\s*/;

  function segments(text) {
    var t = String(text || '').trim();
    if (!t) { return []; }
    var parts = t.split(CONNECT).map(function (x) { return String(x || '').trim(); }).filter(Boolean);
    return parts;
  }

  function calcIntent(seg) {
    var s = String(seg || '').trim();
    var opWords = [
      ['اطرح', '-'], ['ناقص', '-'], ['اجمع', '+'], ['زائد', '+'],
      ['اضرب', '*'], ['ضرب', '*'], ['اقسم', '/'], ['على', '/']
    ];
    for (var i = 0; i < opWords.length; i++) {
      var w = opWords[i][0];
      var at = s.indexOf(w);
      if (at >= 0) {
        var rest = s.slice(at + w.length).trim();
        var expr = rest;
        if (!/[0-9\u0660-\u0669]/.test(lat(expr))) { return null; }
        return { kind: 'calc', input: { expr: 'PREV' + opWords[i][1] + '(' + expr + ')' } };
      }
    }
    if (!/[0-9\u0660-\u0669]/.test(lat(s))) { return null; }
    if (!/[+\-*/×÷]/.test(s) && !/احسب|كام|ناتج/.test(s)) { return null; }
    var cleaned = s.replace(/^(?:و\s*)?(?:احسب|احسبلي|كام|ايه ناتج|إيه ناتج|ناتج)\s*/,'').replace(/[؟?]/g, '');
    var hasOp = /[+\-*/×÷]/.test(cleaned);
    var digits = lat(cleaned).match(/[0-9]+(?:\.[0-9]+)?/g);
    if (!hasOp || !digits || digits.length < 2) { return null; }
    return { kind: 'calc', input: { expr: cleaned } };
  }

  function lookupIntent(seg) {
    var s = String(seg || '').trim();
    var m = s.match(/^(?:و\s*)?(?:دوّر|دور|ابحث|هات|لاقي|قولي)\s*(?:لي|لى)?\s*(?:في\s*الكتب\s*)?(?:عن|على)?\s*(.+)$/);
    if (!m) { return null; }
    var q = String(m[1] || '').replace(/[؟?]/g, '').trim();
    if (q.length < 3) { return null; }
    return { kind: 'lookup', input: { q: q } };
  }

  function composeIntent(seg) {
    var s = String(seg || '').trim();
    if (/^(?:و\s*)?(?:لخص|اختصر|الخلاصة|قول\s*الخلاصة|هات\s*النتيجة)/.test(s)) { return { kind: 'compose', input: {} }; }
    return null;
  }

  /* «قارن بين X وY» = بحثين محليين + خطوة مقارنة. مش حكم: عرض النتيجتين بمصادرهم. */
  function compareIntents(seg) {
    var s = String(seg || '').trim();
    var m = s.match(/^(?:و\s*)?(?:قارن|قارنلي|قارن لي)\s*(?:بين|بين كذا)?\s*(.+?)\s*(?:و|مع)\s*(.+)$/);
    if (!m) { return null; }
    var a = String(m[1] || '').replace(/[؟?]/g, '').trim();
    var b = String(m[2] || '').replace(/[؟?]/g, '').trim();
    if (a.length < 3 || b.length < 3) { return null; }
    return [
      { kind: 'lookup', input: { q: a } },
      { kind: 'lookup', input: { q: b } },
      { kind: 'compare', input: {} }
    ];
  }

  /* الساعة/التاريخ على الجهاز: أداة موجودة، مش حاجة نألّفها. */
  function toolIntent(seg) {
    var s = String(seg || '').trim();
    if (/^(?:و\s*)?(?:هات|قوللي|قول\s*لي|اعرف|ايه|إيه|كام)\s*(?:لي|لى)?\s*(?:الساعة|الوقت|التاريخ|اليوم|النهارده|النهاردة)/.test(s)) {
      return { kind: 'tool', input: { name: 'now', args: {} } };
    }
    if (/^(?:الساعة\s*كام|التاريخ\s*كام|النهاردة\s*كام)/.test(s)) { return { kind: 'tool', input: { name: 'now', args: {} } }; }
    return null;
  }

  function intentOf(seg) { return calcIntent(seg) || toolIntent(seg) || lookupIntent(seg) || composeIntent(seg); }

  function plan(text, t) {
    var segs = segments(text);
    /* «قارن بين X وY» جزء واحد بس فيه تلات خطوات، فبيتخطّى شرط «جزئين». */
    if (segs.length < 2 && !compareIntents(segs[0] || '')) { return { needed: false, why: 'طلب من خطوة واحدة' }; }
    var steps = [];
    for (var i = 0; i < segs.length; i++) {
      var list = compareIntents(segs[i]) || [intentOf(segs[i])];
      for (var k = 0; k < list.length; k++) {
        var it = list[k];
        if (!it) { return { needed: false, why: 'فيه جزء مش عارف أعمله كخطوة: ' + segs[i].slice(0, 40) }; }
        var eff = KINDS[it.kind].effect || 'none';
        if (it.kind === 'tool' && EXTERNAL_TOOLS.indexOf(String((it.input && it.input.name) || '')) >= 0) { eff = 'external'; }
        steps.push({
          id: uid('s'), kind: it.kind, label: KINDS[it.kind].label, input: it.input,
          state: 'planned', attempts: 0, effect: eff, approved: false
        });
      }
    }
    var hasCompose = steps.some(function (x) { return x.kind === 'compose'; });
    if (!hasCompose) {
      steps.push({ id: uid('s'), kind: 'compose', label: KINDS.compose.label, input: {}, state: 'planned', attempts: 0, effect: 'none', approved: false });
    }
    return {
      needed: true,
      task: {
        id: uid('t'), v: VERSION, goal: String(text || '').trim(), steps: steps, cursor: 0,
        state: 'planned', createdAt: (t || now()), updatedAt: (t || now()), reply: ''
      }
    };
  }

  /* ---------- التخزين ---------- */
  function store() {
    try { return root.localStorage || null; } catch (e) { return null; }
  }
  function save(task) {
    var s = store(); if (!s || !task) { return false; }
    task.updatedAt = now();
    try { s.setItem(KEY, JSON.stringify({ v: VERSION, task: task })); return true; } catch (e) { return false; }
  }
  function load() {
    var s = store(); if (!s) { return null; }
    var raw = null;
    try { raw = s.getItem(KEY); } catch (e) { return null; }
    if (!raw) { return null; }
    try {
      var j = JSON.parse(raw);
      if (!j || !j.task || !j.task.steps) { return null; }
      return j.task;
    } catch (e) { return null; }
  }
  function clear() { var s = store(); if (s) { try { s.removeItem(KEY); } catch (e) {} } }

  /* ---------- التنفيذ ---------- */
  var activeRuns = Object.create(null);

  /* A task can be resumed by startup and tapped by the user at the same time. Serialize by task id
     so two callers cannot execute the same external action before either advances the cursor. */
  async function run(task, ctx) {
    if (!task) { return null; }
    var runId = String(task.id || '');
    if (runId && activeRuns[runId]) { return task; }
    if (runId) { activeRuns[runId] = true; }
    try { return await runLocked(task, ctx); }
    finally { if (runId) { delete activeRuns[runId]; } }
  }

  async function runLocked(task, ctx) {
    ctx = ctx || {};
    ctx.values = ctx.values || [];
    task.state = 'running';
    var guard = 0;
    while ((task.cursor || 0) < task.steps.length) {
      if (++guard > 50) { task.state = 'stalled'; task.why = 'حلقة تنفيذ طويلة'; break; }
      var st = task.steps[task.cursor];
      var k = KINDS[st.kind];
      if (!k) { st.state = 'failed'; st.why = 'نوع خطوة مش معروف: ' + st.kind; task.state = 'failed'; break; }
      if (st.effect === 'external' && !st.approved) {
        st.state = 'awaiting-approval';
        task.state = 'awaiting-approval';
        task.why = 'الخطوة دي أثرها خارجي، ومحتاجة موافقة قبل ما تشتغل';
        save(task);
        return task;
      }
      /* التحقق قبل التنفيذ، مش بعده */
      var v = null;
      try { v = k.verify(st.input, ctx, st); } catch (e) { v = { ok: false, why: (e && e.message) || 'التحقق رمى' }; }
      if (v && typeof v.then === 'function') { v = await v; }
      st.verified = !!(v && v.ok);
      st.verifyWhy = (v && (v.preview || v.why)) || '';
      if (!v || !v.ok) {
        st.attempts = (st.attempts || 0) + 1;
        st.lastWhy = (v && v.why) || 'التحقق فشل';
        var sameV = st.prevWhy === st.lastWhy;
        st.prevWhy = st.lastWhy;
        if (st.attempts >= MAX_ATTEMPTS || sameV) {
          st.state = 'stalled';
          task.state = 'stalled';
          task.why = st.lastWhy;
          save(task);
          return task;
        }
        st.state = 'retry';
        save(task);
        continue;
      }
      // Persist the in-flight boundary before invoking a tool. If Android kills the app while
      // an external action is underway, recovery must ask the user rather than send it twice.
      st.state = 'running';
      st.startedAt = now();
      save(task);
      var r = null;
      try { r = k.run(st.input, ctx); } catch (e) { r = { ok: false, why: (e && e.message) || 'التنفيذ رمى' }; }
      if (r && typeof r.then === 'function') { r = await r; }
      if (!r || !r.ok) {
        st.attempts = (st.attempts || 0) + 1;
        st.lastWhy = (r && r.why) || 'التنفيذ فشل';
        var sameR = st.prevWhy === st.lastWhy;
        st.prevWhy = st.lastWhy;
        if (st.attempts >= MAX_ATTEMPTS || sameR) {
          st.state = 'stalled';
          task.state = 'stalled';
          task.why = st.lastWhy;
          save(task);
          return task;
        }
        st.state = 'retry';
        save(task);
        continue;
      }
      st.state = 'done';
      st.value = r.value;
      st.ranAt = now();
      if (st.kind === 'calc') { ctx.prevCalc = r.value; }
      ctx.values.push({ kind: st.kind, value: r.value });
      task.cursor = (task.cursor || 0) + 1;
      save(task);
    }
    if (task.state === 'running') { task.state = 'done'; task.finishedAt = now(); }
    var last = task.steps[task.steps.length - 1];
    if (task.state === 'done' && last && last.state === 'done') { task.reply = String(last.value || ''); }
    save(task);
    return task;
  }

  /* كل خطوة ليها تراجع: بترجّع المؤشر وبتحط الخطوة «متراجعة» */
  function undoStep(task, stepId) {
    if (!task || !task.steps) { return { ok: false, why: 'مفيش مهمة' }; }
    for (var i = 0; i < task.steps.length; i++) {
      var st = task.steps[i];
      if (st.id !== stepId) { continue; }
      if (st.state !== 'done') { return { ok: false, why: 'الخطوة مش منفّذة أصلًا' }; }
      var k = KINDS[st.kind];
      var u = k && k.undo ? k.undo(st.input) : { ok: false, why: 'النوع ده مالوش تراجع' };
      if (!u.ok) { return u; }
      st.state = 'undone';
      st.undoneAt = now();
      task.cursor = i;
      task.state = 'running';
      save(task);
      return { ok: true, why: u.why || 'اترجعت' };
    }
    return { ok: false, why: 'مفيش خطوة بالمعرف ده' };
  }

  /* ---------- الرسم في الشات ---------- */
  var STATE_AR = {
    planned: 'متخططة', running: 'شغالة', retry: 'بتحاول تاني', done: 'خلصت',
    stalled: 'واقفة', failed: 'فشلت', 'awaiting-approval': 'مستنية موافقة', 'needs-confirmation': 'محتاجة تأكيد', undone: 'متراجعة'
  };

  function paint(el, task) {
    if (!el || !task) { return null; }
    var d = el.ownerDocument || root.document;
    if (!d) { return null; }
    var box = d.createElement('div');
    box.className = 'nvt';
    var head = d.createElement('div');
    head.className = 'nvt-h';
    head.textContent = 'مهمة: ' + String(task.goal || '').slice(0, 80);
    box.appendChild(head);
    for (var i = 0; i < task.steps.length; i++) {
      var st = task.steps[i];
      var row = d.createElement('div');
      row.className = 'nvt-s nvt-' + String(st.state || 'planned');
      var kk = d.createElement('span');
      kk.className = 'nvt-k';
      kk.textContent = (i + 1) + '. ' + (st.label || st.kind);
      row.appendChild(kk);
      var vv = d.createElement('span');
      vv.className = 'nvt-v';
      vv.textContent = st.verified === true ? ('اتحققت قبل التنفيذ: ' + (st.verifyWhy || 'تمام')) : (st.verifyWhy || (st.lastWhy || ''));
      row.appendChild(vv);
      if (st.state === 'done') {
        var rr = d.createElement('span');
        rr.className = 'nvt-r';
        rr.textContent = st.kind === 'compose'
          ? ('الرد اتجمّع (' + String(st.value || '').split('\n').length + ' سطر)')
          : ('النتيجة: ' + (st.kind === 'calc' ? fmt(st.value)
            : (st.kind === 'tool' ? String((st.value && st.value.text) || '').slice(0, 120)
              : String(st.value && st.value.text ? st.value.text : st.value || '').slice(0, 120))));
        row.appendChild(rr);
      }
      box.appendChild(row);
    }
    var foot = d.createElement('div');
    foot.className = 'nvt-f';
    foot.textContent = task.state === 'done' ? ('النتيجة النهائية:\n' + String(task.reply || '')) : ('الحالة: ' + (STATE_AR[task.state] || task.state) + (task.why ? (' — ' + task.why) : ''));
    box.appendChild(foot);
    el.appendChild(box);
    return box;
  }

  /* ---------- الواجهة اللي الصفحة بتستخدمها ---------- */
  async function turn(text, t) {
    var p = plan(text, t);
    if (!p.needed) { return { handled: false, why: p.why }; }
    var task = await run(p.task, {});
    return { handled: true, task: task, reply: String(task.reply || '') || ('المهمة وقفت: ' + (task.why || 'من غير سبب واضح')) };
  }

  async function resume(t) {
    var task = load();
    if (!task) { return null; }
    var open = task.state === 'running' || task.state === 'retry' || task.state === 'planned';
    if (!open || (task.cursor || 0) >= task.steps.length) { return null; }
    var pending = task.steps[task.cursor || 0];
    if (pending && pending.state === 'running' && pending.effect === 'external') {
      // We cannot know whether the provider completed the side effect before process death.
      // Never replay it automatically: make the uncertainty visible and require user confirmation.
      pending.state = 'needs-confirmation';
      task.state = 'needs-confirmation';
      task.why = 'التطبيق اتقفل أثناء تنفيذ خطوة خارجية؛ اتأكد الأول هل الخطوة حصلت قبل ما تعيدها.';
      save(task);
      return { task: task, done: false, needsConfirmation: true, reply: task.why };
    }
    var ctx = { values: [] };
    for (var i = 0; i < (task.cursor || 0); i++) {
      var st = task.steps[i];
      if (st.state === 'done') {
        if (st.kind === 'calc') { ctx.prevCalc = st.value; }
        ctx.values.push({ kind: st.kind, value: st.value });
      }
    }
    var done = await run(task, ctx);
    return { task: done, done: true, reply: String(done.reply || '') };
  }

  var api = {
    VERSION: VERSION, KEY: KEY, MAX_ATTEMPTS: MAX_ATTEMPTS,
    calc: calc, plan: plan, run: run, turn: turn, resume: resume,
    save: save, load: load, clear: clear, undoStep: undoStep, paint: paint,
    kinds: KINDS, STATE_AR: STATE_AR
  };
  root.NovaTasks = api;
  if (typeof module !== 'undefined' && module.exports) { module.exports = api; }
})(typeof globalThis !== 'undefined' ? globalThis : this);
