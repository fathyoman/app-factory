/* ============================================================================
   قاعدة سلمى: البحث في الكتب على الموبايل.

   الصفحة ما بتحملش القاعدة وما بتقراهاش: البيلد بيعملها ملف واحد على الجهاز
   (tools/salma/build_db.py)، والجسر NovaKnowledge بيسأله. اللي هنا تلات حاجات
   بس: تطبيع السؤال بنفس جدول الفهرس، صياغة الرد بمصدره، والتأكد إن كل جملة في
   الرد ليها سند في مقطع — وإلا بتتشال.

   القاعدة الذهبية: مفيش إجابة من غير مقطع. لو مفيش مقطع فوق العتبة، الرد
   «مفيش عندي في القاعدة»، وممنوع نكمل من معرفة الموديل.
   ========================================================================== */
(function () {
  'use strict';

  var VERSION = 1;
  var THRESHOLD = 0.62;   /* مضبوطة بالقياس: tools/salma/eval.py --sweep */

  /* ---- تطبيع عربي: نفس جدول tools/salma/salma_norm.py حرف بحرف ---- */
  var DIAC = /[\u064B-\u0652\u0670\u0640\u06D6-\u06ED\u08F0-\u08F2]/g;
  var INVIS = /[\u200B-\u200F\u061C\u202A-\u202E\u2066-\u2069\uFEFF]/g;
  var FOLD = {
    '\u0623': '\u0627', '\u0625': '\u0627', '\u0622': '\u0627', '\u0671': '\u0627',
    '\u0672': '\u0627', '\u0673': '\u0627', '\u0649': '\u064A', '\u0626': '\u064A',
    '\u0624': '\u0648', '\u0629': '\u0647'
  };
  var EDGE = /^[^0-9A-Za-z\u0600-\u06FF]+|[^0-9A-Za-z\u0600-\u06FF]+$/;

  function nvkNormalize(text) {
    var out = '';
    var s = String(text == null ? '' : text).replace(INVIS, '');
    for (var i = 0; i < s.length; i++) {
      var ch = s.charAt(i);
      if (DIAC.test(ch)) { DIAC.lastIndex = 0; continue; }
      DIAC.lastIndex = 0;
      out += FOLD[ch] || (ch >= 'A' && ch <= 'Z' ? ch.toLowerCase() : ch);
    }
    return out;
  }

  var STOP = {};
  ('ايه إيه ازاي إزاي ليه فين امتى إمتى كام هل ولا مش يعني عايز عاوز بتاع بتاعت ' +
   'كده كدا دلوقتي كمان عشان بس زي يا بقى ده دي دا هو هي انا أنا انت أنت ممكن لو سمحت ' +
   'طب كده كدة بقا معلش خلاص مين بيقول بقول بتقول اقول ' +
   'في من عن على الى إلى مع ان أن إن ما لا هذا هذه ذلك التي الذي كان كانت يكون ' +
   'او أو ثم كما ولكن لكن اذا إذا لم لن قد لقد كل بعض غير بين حتى هناك فيه فيها ' +
   'شي حاجه عاوزة عايزة').split(/\s+/).forEach(function (w) { if (w) { STOP[w] = 1; } });

  var EXPAND = {
    'ازاي': ['كيف'], 'ايه': ['ما'], 'ليه': ['لماذا'], 'فين': ['اين'], 'امتى': ['متى'],
    'عايز': ['اريد'], 'عاوز': ['اريد'], 'حاجه': ['شيء'], 'حاجة': ['شيء'],
    'دلوقتي': ['الان'], 'كمان': ['ايضا'], 'عشان': ['لان'], 'زي': ['مثل'],
    'افسر': ['تفسير', 'فسر', 'تاويل'], 'افسرلي': ['تفسير', 'تاويل'],
    'حلمي': ['حلم', 'رؤيا', 'رويا'], 'حلم': ['رؤيا', 'رويا'], 'احلامي': ['احلام', 'رؤيا'],
    'الرقيه': ['رقيه', 'رقية', 'شرعيه'], 'مش': ['ليس'], 'حكم': ['حكم', 'حلال', 'حرام'],
    'حلال': ['حلال', 'حرام', 'يجوز'], 'حرام': ['حرام', 'حلال', 'يجوز']
  };

  function nvkTokens(text) {
    var raw = nvkNormalize(text).split(/\s+/), keep = [], all = [];
    for (var i = 0; i < raw.length; i++) {
      var t = raw[i].replace(EDGE, '');
      if (!t || /^[0-9\u0660-\u0669]+$/.test(t)) { continue; }
      all.push(t);
      if (t.length >= 3) { keep.push(t); }
    }
    var pool = keep.length ? keep : all.filter(function (t) { return t.length >= 2; });
    var seen = {}, out = [];
    pool.forEach(function (t) { if (!seen[t]) { seen[t] = 1; out.push(t); } });
    return out;
  }

  function nvkGroups(text) {
    var out = [], seen = {};
    nvkTokens(text).forEach(function (t) {
      if (STOP[t]) { return; }
      var alts = [t].concat((EXPAND[t] || []).filter(function (a) { return a !== t; }));
      var key = alts.slice().sort().join('|');
      if (seen[key]) { return; }
      seen[key] = 1;
      out.push(alts);
    });
    return out;
  }

  function q(t) { return '"' + String(t).replace(/"/g, '') + '"'; }

  function nvkExpression(groups, mode) {
    if (!groups || !groups.length) { return ''; }
    if (mode === 'or') {
      var flat = [], seen = {};
      groups.forEach(function (g) { g.forEach(function (t) { if (!seen[t]) { seen[t] = 1; flat.push(t); } }); });
      return flat.map(q).join(' OR ');
    }
    return groups.map(function (g) {
      return g.length === 1 ? q(g[0]) : '(' + g.map(q).join(' OR ') + ')';
    }).join(' AND ');
  }

  /* ---- الجسر ---- */
  function bridge() {
    try {
      var b = window.NovaKnowledge;
      return (b && typeof b.search === 'function') ? b : null;
    } catch (e) { return null; }
  }

  function parse(json) {
    try { return typeof json === 'string' ? JSON.parse(json) : json; } catch (e) { return null; }
  }

  /* حالة القاعدة: مش منزّلة / ناقصة / جاهزة. الرد لازم يفرّق بينهم. */
  function nvkStatus() {
    var b = bridge();
    if (!b) { return { state: 'no_bridge', ready: false }; }
    try {
      var s = parse(b.status());
      return s || { state: 'unknown', ready: false };
    } catch (e) { return { state: 'unknown', ready: false }; }
  }

  /**
   * بحث واحد. بيرجع دايماً حالة واحدة من:
   *   no_bridge / not_downloaded / no_terms / no_match / weak / ok
   * مفيش حالة تانية، والرد بيتكتب من الحالة مش من التخمين.
   */
  function nvkSearch(query, opts) {
    opts = opts || {};
    var groups = nvkGroups(query);
    if (!groups.length) { return { state: 'no_terms', query: query, hits: [] }; }
    var b = bridge();
    if (!b) { return { state: 'no_bridge', query: query, hits: [] }; }
    var st = nvkStatus();
    /* ٢٤ ديسمبر: القاعدة اللي موجودة ومكسورة كانت بتتقري «مش منزّلة». الحالتين مختلفين. */
    if (!st.ready) {
      return { state: st.state === 'broken' ? 'broken' : 'not_downloaded', query: query, hits: [], status: st };
    }
    var req = JSON.stringify({
      q: query, groups: groups, limit: opts.limit || 3,
      disc: opts.disc || null, threshold: opts.threshold || THRESHOLD
    });
    var res = parse(b.search(req));
    /* الفهرس مش متاح حالة مستقلة، مش «مفيش في القاعدة» (٢٦ ديسمبر): جهاز من غير FTS5 بيقول
       الحقيقة بدل ما يقول إن الكتاب مافيهوش الحاجة. */
    if (!res || res.ok === false) {
      var _st = (res && res.error === 'index_unavailable') ? 'index_unavailable' : 'no_match';
      return { state: _st, query: query, hits: [], error: res && res.error, why: (res && res.why) || '' };
    }
    res.query = query;
    res.groups = groups;
    if (!res.hits || !res.hits.length) { res.state = res.why === 'no_terms' ? 'no_terms' : 'no_match'; }
    else if (res.hits[0].conf < (opts.threshold || THRESHOLD)) { res.state = 'weak'; }
    else { res.state = 'ok'; }
    return res;
  }

  /* ---- التأكد إن كل جملة ليها سند ---- */
  var SENT = /[^.!?\u061F\u061B\n]+[.!?\u061F\u061B\n]?/g;

  function contentTokens(s) {
    return nvkTokens(s).filter(function (t) { return !STOP[t]; });
  }

  /**
   * كل جملة في رد الموديل لازم تكون كلماتها موجودة في المقاطع اللي رجعت.
   * الجملة اللي نص كلماتها مش في المقاطع بتتشال، ولو مفيش جملة فضلت
   * النتيجة {ok:false} — والرد بيبقى «مش لاقي».
   */
  function nvkVerify(answer, hits, minShare) {
    var share = typeof minShare === 'number' ? minShare : 0.5;
    var pool = {};
    (hits || []).forEach(function (h) {
      nvkTokens((h.quote || '') + ' ' + (h.snippet || '') + ' ' + (h.title || '')).forEach(function (t) { pool[t] = 1; });
    });
    var sentences = String(answer || '').match(SENT) || [];
    var kept = [], dropped = [];
    sentences.forEach(function (s) {
      var toks = contentTokens(s);
      if (!toks.length) { kept.push(s); return; }
      var hit = 0;
      toks.forEach(function (t) { if (pool[t]) { hit++; } });
      if (hit / toks.length >= share) { kept.push(s); } else { dropped.push(s.trim()); }
    });
    var text = kept.join(' ').replace(/\s+/g, ' ').trim();
    return { ok: !!text, text: text, dropped: dropped, kept: kept.length };
  }

  /* ---- صياغة الرد ---- */
  function sourceLine(h) {
    var t = (h.title || 'بدون عنوان').trim();
    var a = (h.author || '').trim();
    return '📖 ' + t + (a ? ' — ' + a : '') + ' (مقطع ' + (h.ord + 1) + ')';
  }

  var STATE_TEXT = {
    no_bridge: 'قاعدة الكتب مش في النسخة دي من التطبيق. مش عطل — النسخة دي أقدم من الإضافة.',
    not_downloaded: 'قاعدة الكتب مش منزّلة على الموبايل لسه. أنزّلها الأول (٢.٤ جيجا) وبعدها أدوّر فيها.',
    broken: 'قاعدة الكتب موجودة على الموبايل بس مش سليمة (مش قادرة أفتحها أو مخططها ناقص). محتاجة تتحط تاني — والملف القديم ما اتمسحش، فمفيش حاجة ضاعت.',
    no_terms: 'مفيش كلمة في السؤال أدور بيها. قولّي بتدور على إيه بالظبط.',
    no_match: 'مفيش عندي في القاعدة حاجة عن ده.',
    index_unavailable: 'الفهرس مش متاح على الجهاز ده، فالبحث جوه القاعدة مش شغال. القاعدة نفسها موجودة.', 
    weak: 'مفيش عندي حاجة أكيدة عن ده في القاعدة. فيه مقاطع قريبة، بس مش إجابة — مش هألّف.'
  };

  /**
   * رد جاهز للعرض: نص + مصادره. لو الحالة ok، بيعرض اقتباس من المقطع نفسه
   * مش إعادة صياغة، وكل سطر مصدره معاه.
   */
  function nvkFormat(res, opts) {
    opts = opts || {};
    if (!res || res.state !== 'ok') {
      var _txt = (res && res.state === 'index_unavailable' && res.why)
        ? ('الفهرس مش متاح على الجهاز ده، فالبحث جوه القاعدة مش شغال. القاعدة نفسها موجودة. (' + res.why + ')')
        : (STATE_TEXT[res && res.state] || STATE_TEXT.no_match);
      return { ok: false, state: res ? res.state : 'no_match', text: _txt, hits: [] };
    }
    var lines = [];
    res.hits.slice(0, opts.limit || 2).forEach(function (h) {
      var quote = (h.quote || h.snippet || '').trim();
      if (quote.length > 400) { quote = quote.slice(0, 400).trim() + '…'; }
      lines.push('«' + quote + '»\n' + sourceLine(h));
    });
    return { ok: true, state: 'ok', text: lines.join('\n\n'), hits: res.hits, conf: res.hits[0].conf };
  }

  /* ---- المكتبة المشحونة: ١٩ كتاب جوه الـAPK ---- */

  /**
   * البحث في المكتبة المشحونة (`BrainAnswer`/`BrainWalk` في التطبيق).
   *
   * ده بحث حقيقي، مش رد جاهز: المشي بيرجّع مقطع بنصه واسم كتابه وعنوانه، والنص بيتعرض
   * باقتباس ومصدره. لو المشي مالقاش حاجة (`inBooks:false`) بيرجع null — مفيش جملة مكتوبة
   * مسبقًا بتتعرض مكان الكتاب، والصفحة بتكمّل للموديل.
   *
   * النداء المتزامن (`NovaBrain.askBooks`) بيستنى جوّه الجسر لحد ما المشي يخلص وبيجمّد
   * الصفحة معاه، فالصفحة بتبعث `walker` بينادي على جسر المهام (jobStart/jobPoll) ويرجّع
   * نفس JSON المشي.
   */
  var SHIPPED_HEAD = 'من مكتبة التصوف المشحونة (١٩ كتاب جوه التطبيق، مش المكتبة الكبيرة):';

  /** بيرجّع مقاطع [{title,heading,quote,conf}] أو null لو المشي مالقاش حاجة. */
  function nvkShippedHits(raw) {
    var r = parse(raw);
    if (!r || r.ok === false || r.inBooks === false) { return null; }
    var cites = r.citations || r.hits || r.passages || [];
    var out = [];
    for (var i = 0; i < cites.length && out.length < 3; i++) {
      var c = cites[i] || {};
      var quote = String(c.text || c.quote || c.passage || '').replace(/\s+/g, ' ').trim();
      if (!quote) { continue; }
      out.push({
        title: String(c.book || c.title || 'بدون عنوان').trim(),
        heading: String(c.heading || '').trim(),
        quote: quote.length > 400 ? quote.slice(0, 400).trim() + '…' : quote,
        conf: typeof c.coverage === 'number' ? c.coverage : 1
      });
    }
    return out.length ? out : null;
  }

  function nvkShippedText(hits, limit) {
    var lines = [];
    hits.slice(0, limit || 2).forEach(function (h) {
      lines.push('«' + h.quote + '»\n📖 ' + h.title + (h.heading ? ' — ' + h.heading : ''));
    });
    return SHIPPED_HEAD + '\n\n' + lines.join('\n\n');
  }

  /** بيرجّع وعد بـ{via:'search', source:'shipped', hits, text} أو null. */
  function nvkShippedAnswer(question, walker) {
    var q = String(question || '').trim();
    if (!q || typeof walker !== 'function') { return Promise.resolve(null); }
    var p;
    try { p = walker(q); } catch (e) { return Promise.resolve(null); }
    return Promise.resolve(p).then(function (raw) {
      var hits = nvkShippedHits(raw);
      if (!hits) { return null; }
      return { via: 'search', state: 'ok', source: 'shipped', hits: hits, text: nvkShippedText(hits, 2) };
    }, function () { return null; });
  }

  /** الأداة اللي الموديل بيناديها: نص واحد جاهز، ومفيش طريق تاني. */
function nvkTool(args) {
    var qq = String((args && (args.query || args.q)) || '').trim();
    if (!qq) { return STATE_TEXT.no_terms; }
    var res = nvkSearch(qq, { limit: (args && args.limit) || 3, disc: args && args.disc });
    var f = nvkFormat(res, { limit: (args && args.limit) || 2 });
    /* ٢٦ ديسمبر (فتحي): مفيش نص جاهز مشحون يرد بدل المكتبة. لو المكتبة مش موجودة، الأداة بتقول
       حالتها الحقيقية (f.text) — رسالة نظام، مش رد جاهز على سؤال. */
    if (!f.ok) { return f.text; }
    var head = 'لقيت ' + res.hits.length + ' مقطع في القاعدة:';
    if (res.hits.length === 1) { head = 'لقيت مقطع واحد في القاعدة:'; }
    return head + '\n\n' + f.text;
  }


  /**
   * الأولوية: بحث الكتب ← الموديل. مفيش بنك ردود جاهزة خلاص.
   * بيرجع {via:'search'|'model', ...}. `model` معناها الصفحة تكمل بالمسار العادي زي ما هو.
   */
  function nvkAnswer(question, opts) {
    /* ٢٦ ديسمبر (فتحي): «مش عايز ردود جاهزه… لازم الموديل هو اللي يفكر». بنك الردود كان بيرد
       قبل البحث وقبل الموديل، فاتشال من هنا خالص — أي سؤال بيروح للبحث في الكتب، ولو مالوش
       نتيجة واثقة بيكمل للموديل. */
    var r = nvkSearch(question, opts || {});
    var f = nvkFormat(r, { limit: (opts && opts.limit) || 2 });
    if (f.ok) { return { via: 'search', state: 'ok', text: f.text, hits: r.hits }; }
    return { via: 'model', state: r.state, text: f.text, why: r.why };
  }

  /**
   * نفس `nvkAnswer` بس بالبحث المشحون: لو المكتبة الكبيرة مش في النسخة دي (أو مش منزّلة)،
   * المشحونة بتاخد الدور ببحث حقيقي. لو مالقيتش مقطع، النتيجة «model» زي ما هي.
   */
  function nvkAnswerAsync(question, opts, walker) {
    var first = nvkAnswer(question, opts);
    if (first.via === 'search' && first.state !== 'no_match' && first.state !== 'weak') { return Promise.resolve(first); }
    var st = first.state;
    if (st !== 'no_bridge' && st !== 'not_downloaded' && st !== 'broken' && st !== 'no_match' && st !== 'weak') { return Promise.resolve(first); }
    return nvkShippedAnswer(question, walker).then(function (s) { return s || first; });
  }

  var api = {
    VERSION: VERSION, THRESHOLD: THRESHOLD,
    normalize: nvkNormalize, tokens: nvkTokens, groups: nvkGroups, expression: nvkExpression,
    status: nvkStatus, search: nvkSearch, verify: nvkVerify, format: nvkFormat,
    tool: nvkTool, answer: nvkAnswer, answerAsync: nvkAnswerAsync,
    shippedAnswer: nvkShippedAnswer, shippedHits: nvkShippedHits, STATE_TEXT: STATE_TEXT
  };
  if (typeof window !== 'undefined') { window.NovaKnowledgePage = api; }
  if (typeof module !== 'undefined' && module.exports) { module.exports = api; }
})();
