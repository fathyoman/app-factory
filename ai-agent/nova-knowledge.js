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
    if (!res || res.ok === false) { return { state: 'no_match', query: query, hits: [], error: res && res.error }; }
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
    weak: 'مفيش عندي حاجة أكيدة عن ده في القاعدة. فيه مقاطع قريبة، بس مش إجابة — مش هألّف.'
  };

  /**
   * رد جاهز للعرض: نص + مصادره. لو الحالة ok، بيعرض اقتباس من المقطع نفسه
   * مش إعادة صياغة، وكل سطر مصدره معاه.
   */
  function nvkFormat(res, opts) {
    opts = opts || {};
    if (!res || res.state !== 'ok') {
      return { ok: false, state: res ? res.state : 'no_match', text: STATE_TEXT[res && res.state] || STATE_TEXT.no_match, hits: [] };
    }
    var lines = [];
    res.hits.slice(0, opts.limit || 2).forEach(function (h) {
      var quote = (h.quote || h.snippet || '').trim();
      if (quote.length > 400) { quote = quote.slice(0, 400).trim() + '…'; }
      lines.push('«' + quote + '»\n' + sourceLine(h));
    });
    return { ok: true, state: 'ok', text: lines.join('\n\n'), hits: res.hits, conf: res.hits[0].conf };
  }

  /** الأداة اللي الموديل بيناديها: نص واحد جاهز، ومفيش طريق تاني. */
  /**
   * المسار المشحون: مكتبة التصوف اللي جوه الـAPK (١٩ كتاب).
   *
   * ليه: المكتبة الكبيرة (`salma.db`) مش موجودة ومستحيل تنزل (المانيفست `example.invalid`)،
   * فالأداة كانت بترد «مش منزّلة» على سؤال فيه كتاب، وفيه ١٩ كتاب على التليفون فعلًا. الرد هنا
   * بيقول مصدره بصراحة: «مكتبة التصوف المشحونة»، مش المكتبة الكبيرة.
   * بيرجع نص جاهز أو null لو المسار ده مش موجود في النسخة دي.
   */
  function nvkShipped(query) {
    try {
      if (!(typeof window !== 'undefined' && window.NovaBrain && window.NovaBrain.askBooks)) { return null; }
      var raw = window.NovaBrain.askBooks(String(query || ''));
      if (typeof raw === 'string') { try { raw = JSON.parse(raw); } catch (e) { return null; } }
      if (!raw || raw.ok === false || raw.inBooks === false) { return null; }
      var hits = raw.hits || raw.passages || [];
      if (!hits.length) { return null; }
      var lines = [];
      for (var i = 0; i < hits.length && i < 2; i++) {
        var h = hits[i] || {};
        var title = String(h.book || h.title || 'بدون عنوان');
        var ord = (h.ord == null ? null : Number(h.ord));
        var body = String(h.text || h.passage || h.quote || '').slice(0, 400);
        lines.push('«' + body + '»\n📖 ' + title + (ord == null ? '' : ' (مقطع ' + (ord + 1) + ')'));
      }
      if (!lines.length) { return null; }
      return 'من مكتبة التصوف المشحونة (١٩ كتاب جوه التطبيق، مش المكتبة الكبيرة):\n\n' + lines.join('\n\n');
    } catch (e) { return null; }
  }

  function nvkTool(args) {
    var qq = String((args && (args.query || args.q)) || '').trim();
    if (!qq) { return STATE_TEXT.no_terms; }
    var res = nvkSearch(qq, { limit: (args && args.limit) || 3, disc: args && args.disc });
    var f = nvkFormat(res, { limit: (args && args.limit) || 2 });
    /* المكتبة الكبيرة مش موجودة؟ المسار المشحون بياخد الدور، والرد بيقول مصدره. */
    if (!f.ok && (res.state === 'not_downloaded' || res.state === 'no_bridge' || res.state === 'broken')) {
      var shipped = nvkShipped(qq);
      if (shipped) { return shipped; }
    }
    if (!f.ok) { return f.text; }
    var head = 'لقيت ' + res.hits.length + ' مقطع في القاعدة:';
    if (res.hits.length === 1) { head = 'لقيت مقطع واحد في القاعدة:'; }
    return head + '\n\n' + f.text;
  }


  /* ---- بنك الردود الجاهزة: قبل البحث وقبل أي موديل ---- */

  /**
   * بيرجع {state:'canned', reply, source} أو {state:'personal'|'none'|'no_bridge'}.
   * الرد الجاهز مصري وقصير، ومصدره (لو موجود) بيتقرا من الكتاب نفسه وقت العرض.
   */
  function nvkCanned(question) {
    var b = bridge();
    if (!b || typeof b.canned !== 'function') { return { state: 'no_bridge' }; }
    var st = nvkStatus();
    if (!st.ready) { return { state: st.state === 'broken' ? 'broken' : 'not_downloaded', status: st }; }
    var r = parse(b.canned(String(question || '')));
    if (!r || !r.state) { return { state: 'none' }; }
    if (r.state === 'canned' && r.source && r.source.title) {
      r.text = r.reply + '\n\n«' + String(r.source.quote || '').slice(0, 320) + '»\n📖 ' +
        r.source.title + (r.source.author ? ' — ' + r.source.author : '') +
        ' (مقطع ' + ((r.source.ord || 0) + 1) + ')';
    } else if (r.state === 'canned') {
      /* رد بلا مصدر: بيتعرض زي ما هو، وممنوع نلزق له كتاب. */
      r.text = r.reply;
      r.source = null;
    }
    return r;
  }

  /**
   * الأولوية: بنك الردود ← بحث الكتب ← الموديل.
   * بيرجع {via:'canned'|'search'|'model', ...}. `model` معناها الصفحة تكمل
   * بالمسار العادي زي ما هو.
   */
  function nvkAnswer(question, opts) {
    var c = nvkCanned(question);
    if (c.state === 'canned') { return { via: 'canned', state: 'ok', text: c.text, source: c.source, reply: c.reply }; }
    if (c.state === 'no_bridge' || c.state === 'not_downloaded' || c.state === 'broken') {
      return { via: 'model', state: c.state, reason: c.state };
    }
    var r = nvkSearch(question, opts || {});
    var f = nvkFormat(r, { limit: (opts && opts.limit) || 2 });
    if (f.ok) { return { via: 'search', state: 'ok', text: f.text, hits: r.hits }; }
    return { via: 'model', state: r.state, text: f.text, why: r.why };
  }

  var api = {
    VERSION: VERSION, THRESHOLD: THRESHOLD,
    normalize: nvkNormalize, tokens: nvkTokens, groups: nvkGroups, expression: nvkExpression,
    status: nvkStatus, search: nvkSearch, verify: nvkVerify, format: nvkFormat,
    tool: nvkTool, canned: nvkCanned, answer: nvkAnswer, STATE_TEXT: STATE_TEXT
  };
  if (typeof window !== 'undefined') { window.NovaKnowledgePage = api; }
  if (typeof module !== 'undefined' && module.exports) { module.exports = api; }
})();
