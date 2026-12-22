/* nova-models: قايمة الموديلات وخياراتها من ملف، مش متثبتة في الكود.
 *
 * الفكرة: موديل جديد أو تغيير في الافتراضي يوصل من غير نسخة جديدة من التطبيق. الملف بيتقرا
 * (models.json جانب الصفحة، أو نص جاي من قاعدة المعرفة)، وبيتحقق قبل ما يتطبّق، ولو فيه أي غلط
 * بيترمي كله والتطبيق بيفضل على اللي جواه.
 *
 * القاعدة اللي بتمنع الملف إنه يوجّه التطبيق لمكان جديد: الملف **بيختار من الموجود**، مش بيخترع.
 * كل مزود لازم يكون من مزودين التطبيق، وكل موديل لازم يكون في كتالوج التطبيق لنفس المزود — يعني
 * موديل جوجل اللي الخدمة رجّعته، أو الموديل اللي المستخدم حاطه في الإعدادات، أو درجات دماغ
 * الموبايل. ملف بيسمّي مزود أو موديل مش موجود → يترمي كله.
 *
 * اللي الملف ما يقدرش يعمله: يضيف مزود، يضيف موديل بره الكتالوج، يشيل القايمة الأصلية، أو يمنع
 * التطبيق من الإقلاع. أي فشل = التطبيق زي ما هو.
 *
 * التشغيل: node --test ai-agent/models.test.mjs
 */
(function (root) {
  'use strict';

  var SCHEMA = 1;
  var MODES = ['single', 'auto', 'group'];
  var PROVIDERS = ['local', 'gemini', 'groq', 'openrouter', 'pollinations', 'custom'];
  var TOP_KEYS = ['schema', 'updated', 'mode', 'default', 'providers', 'labels', 'note'];

  function str(x) { return String(x == null ? '' : x); }

  function isPlainObject(x) {
    return !!x && typeof x === 'object' && !Array.isArray(x);
  }

  /* الكتالوج اللي الملف بيتختار منه: كل مزود ← الموديلات اللي التطبيق عارفها فعلًا. */
  function catalogOf(ctx) {
    var out = {};
    var given = (ctx && ctx.catalog) || {};
    for (var i = 0; i < PROVIDERS.length; i++) {
      var p = PROVIDERS[i];
      var list = given[p] || [];
      out[p] = list.filter(function (x, j, a) { return typeof x === 'string' && x && a.indexOf(x) === j; });
    }
    return out;
  }

  function fail(reason) { return { ok: false, reason: reason }; }

  /* التحقق كله هنا. بيرجع {ok:true, value} أو {ok:false, reason} — والـreason بيتقال للمستخدم. */
  function validate(doc, ctx) {
    if (doc == null) { return fail('مفيش ملف'); }
    if (typeof doc === 'string') {
      try { doc = JSON.parse(doc); } catch (e) { return fail('الملف مش JSON صالح'); }
    }
    if (!isPlainObject(doc)) { return fail('الملف مش كائن JSON'); }

    for (var k in doc) {
      if (Object.prototype.hasOwnProperty.call(doc, k) && TOP_KEYS.indexOf(k) < 0) {
        return fail('مفتاح مش معروف في الملف: ' + k);
      }
    }
    if (doc.schema !== SCHEMA) { return fail('رقم الصيغة مش ' + SCHEMA); }

    var catalog = catalogOf(ctx);
    var value = { schema: SCHEMA, updated: str(doc.updated), note: str(doc.note), providers: {}, labels: {}, mode: '', def: null };

    if (doc.providers != null) {
      if (!isPlainObject(doc.providers)) { return fail('providers لازم يكون كائن'); }
      for (var p in doc.providers) {
        if (!Object.prototype.hasOwnProperty.call(doc.providers, p)) { continue; }
        if (PROVIDERS.indexOf(p) < 0) { return fail('مزود مش معروف: ' + p); }
        var list = doc.providers[p];
        if (!Array.isArray(list)) { return fail('قايمة ' + p + ' لازم تكون مصفوفة'); }
        var clean = [];
        for (var i = 0; i < list.length; i++) {
          var m = list[i];
          if (typeof m !== 'string' || !m.trim()) { return fail('موديل فاضي أو مش نص في ' + p); }
          /* القاعدة اللي بتمنع الاختراع: الموديل لازم يكون معروف للتطبيق لنفس المزود. */
          if (catalog[p].indexOf(m) < 0) { return fail('موديل مش في كتالوج ' + p + ': ' + m); }
          if (clean.indexOf(m) < 0) { clean.push(m); }
        }
        value.providers[p] = clean;
      }
    }

    if (doc.labels != null) {
      if (!isPlainObject(doc.labels)) { return fail('labels لازم يكون كائن'); }
      for (var id in doc.labels) {
        if (!Object.prototype.hasOwnProperty.call(doc.labels, id)) { continue; }
        var lab = doc.labels[id];
        if (typeof lab !== 'string' || !lab.trim()) { return fail('اسم عرض فاضي لـ' + id); }
        /* اسم عرض، مش HTML: الملف جاي من بره ومش مكانه يحقن ترميز في الشاشة. */
        if (/[<>]/.test(lab) || lab.length > 40) { return fail('اسم عرض غير صالح لـ' + id); }
        value.labels[id] = lab.trim();
      }
    }

    if (doc.mode != null) {
      var mode = str(doc.mode).toLowerCase();
      if (MODES.indexOf(mode) < 0) { return fail('وضع مش معروف: ' + doc.mode); }
      value.mode = mode;
    }

    if (doc.default != null) {
      if (!isPlainObject(doc.default)) { return fail('default لازم يكون كائن'); }
      var prov = str(doc.default.provider).toLowerCase();
      if (PROVIDERS.indexOf(prov) < 0) { return fail('مزود الافتراضي مش معروف: ' + doc.default.provider); }
      var model = str(doc.default.model);
      if (model) {
        var pool = value.providers[prov] || catalog[prov];
        if (pool.indexOf(model) < 0) { return fail('موديل الافتراضي مش في كتالوج ' + prov + ': ' + model); }
      }
      value.def = { provider: prov, model: model };
    }

    return { ok: true, value: value };
  }

  /* تطبيق الملف على حالة التطبيق.
   * state: {pin: 'gemini:gemini-flash-latest' | 'groq' | '', mode: 'auto'}
   * بيرجع: اللي اتحفظ، وهل المثبّت اتشال (ووقتها رسالة للمستخدم)، أو سبب الرفض. */
  function apply(doc, ctx, state) {
    var v = validate(doc, ctx);
    if (!v.ok) { return { applied: false, reason: v.reason, pin: str(state && state.pin), mode: str(state && state.mode), droppedPin: '', message: '' }; }
    var value = v.value;
    var catalog = catalogOf(ctx);
    /* اختيار المستخدم بيفوز على وضع الملف. الملف بيغيّر الافتراضي بس؛ اللي اختار بنفسه
       (userMode) ماحدش بيغيّره، وإلا كان الملف بيلغي إعداد المستخدم من وراه. */
    var mode = str(state && state.userMode) || value.mode || str(state && state.mode) || '';
    if (MODES.indexOf(mode) < 0) { mode = ''; }

    var pin = str(state && state.pin);
    var droppedPin = '';
    if (pin) {
      var cut = pin.indexOf(':');
      var pp = (cut < 0 ? pin : pin.slice(0, cut)).toLowerCase();
      var pm = cut < 0 ? '' : pin.slice(cut + 1);
      var listForProvider = value.providers[pp];
      var gone = false;
      if (value.providers && Object.prototype.hasOwnProperty.call(value.providers, pp)) {
        /* المزود ليه قايمة في الملف: الموديل المثبّت لازم يكون فيها. موديل فاضي معناه «افتراضي المزود»،
           وده مقبول طول ما المزود نفسه موجود. */
        gone = !!pm && listForProvider.indexOf(pm) < 0;
      }
      if (PROVIDERS.indexOf(pp) < 0) { gone = true; }
      if (gone) {
        droppedPin = pin;
        pin = value.def ? (value.def.provider + (value.def.model ? ':' + value.def.model : '')) : '';
      }
    }

    return {
      applied: true,
      reason: '',
      pin: pin,
      mode: mode,
      droppedPin: droppedPin,
      message: droppedPin
        ? ('الموديل اللي كنت مثبتّه (' + droppedPin + ') اتشال من قايمة الموديلات' + (pin ? '، رجعت لـ' + pin : '، ومفيش بديل مثبّت دلوقتي') + '.')
        : '',
      value: value,
      catalog: catalog
    };
  }

  /* القراءة من نص: أي شكل غلط بيرجع رفض، مش استثناء بيوصل للصفحة. */
  function fromText(text, ctx, state) {
    if (text == null || str(text).trim() === '') {
      return { applied: false, reason: 'الملف فاضي', pin: str(state && state.pin), mode: str(state && state.mode), droppedPin: '', message: '' };
    }
    var doc;
    try { doc = JSON.parse(str(text)); } catch (e) { return { applied: false, reason: 'الملف مش JSON صالح', pin: str(state && state.pin), mode: str(state && state.mode), droppedPin: '', message: '' }; }
    return apply(doc, ctx, state);
  }


  /* ===== البصمة =====
   * sha256 مكتوب هنا بلغة الصفحة، لأن crypto.subtle مش مضمون على file:// في الـWebView.
   * الغرض: نعرف إن الملف اللي نزّلناه هو اللي هنطبّقه، وإنه اتغيّر ولا لأ — مش توقيع أمني. */
  var K = [
    0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
    0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
    0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
    0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
    0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
    0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
    0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
    0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2
  ];
  function utf8(s) {
    s = str(s);
    var out = [];
    for (var i = 0; i < s.length; i++) {
      var c = s.charCodeAt(i);
      if (c < 0x80) { out.push(c); }
      else if (c < 0x800) { out.push(0xc0 | (c >> 6), 0x80 | (c & 63)); }
      else if (c >= 0xd800 && c <= 0xdbff && i + 1 < s.length) {
        var c2 = s.charCodeAt(++i);
        var cp = 0x10000 + ((c - 0xd800) << 10) + (c2 - 0xdc00);
        out.push(0xf0 | (cp >> 18), 0x80 | ((cp >> 12) & 63), 0x80 | ((cp >> 6) & 63), 0x80 | (cp & 63));
      } else { out.push(0xe0 | (c >> 12), 0x80 | ((c >> 6) & 63), 0x80 | (c & 63)); }
    }
    return out;
  }
  function sha256(s) {
    var bytes = utf8(s);
    var H = [0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a, 0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19];
    var l = bytes.length;
    bytes.push(0x80);
    while (bytes.length % 64 !== 56) { bytes.push(0); }
    var hi = Math.floor(l / 0x20000000), lo = (l << 3) >>> 0;
    bytes.push((hi >>> 24) & 255, (hi >>> 16) & 255, (hi >>> 8) & 255, hi & 255);
    bytes.push((lo >>> 24) & 255, (lo >>> 16) & 255, (lo >>> 8) & 255, lo & 255);
    var w = new Array(64);
    for (var off = 0; off < bytes.length; off += 64) {
      for (var j = 0; j < 16; j++) {
        w[j] = (bytes[off + j * 4] << 24) | (bytes[off + j * 4 + 1] << 16) | (bytes[off + j * 4 + 2] << 8) | bytes[off + j * 4 + 3];
      }
      for (var j2 = 16; j2 < 64; j2++) {
        var x = w[j2 - 15], y = w[j2 - 2];
        var s0 = ((x >>> 7) | (x << 25)) ^ ((x >>> 18) | (x << 14)) ^ (x >>> 3);
        var s1 = ((y >>> 17) | (y << 15)) ^ ((y >>> 19) | (y << 13)) ^ (y >>> 10);
        w[j2] = (w[j2 - 16] + s0 + w[j2 - 7] + s1) | 0;
      }
      var a = H[0], b = H[1], c = H[2], d = H[3], e = H[4], f = H[5], g = H[6], h = H[7];
      for (var t2 = 0; t2 < 64; t2++) {
        var S1 = ((e >>> 6) | (e << 26)) ^ ((e >>> 11) | (e << 21)) ^ ((e >>> 25) | (e << 7));
        var ch = (e & f) ^ (~e & g);
        var t1 = (h + S1 + ch + K[t2] + w[t2]) | 0;
        var S0 = ((a >>> 2) | (a << 30)) ^ ((a >>> 13) | (a << 19)) ^ ((a >>> 22) | (a << 10));
        var maj = (a & b) ^ (a & c) ^ (b & c);
        var t3 = (S0 + maj) | 0;
        h = g; g = f; f = e; e = (d + t1) | 0; d = c; c = b; b = a; a = (t1 + t3) | 0;
      }
      H[0] = (H[0] + a) | 0; H[1] = (H[1] + b) | 0; H[2] = (H[2] + c) | 0; H[3] = (H[3] + d) | 0;
      H[4] = (H[4] + e) | 0; H[5] = (H[5] + f) | 0; H[6] = (H[6] + g) | 0; H[7] = (H[7] + h) | 0;
    }
    var out = '';
    for (var k2 = 0; k2 < 8; k2++) { out += ('00000000' + (H[k2] >>> 0).toString(16)).slice(-8); }
    return out;
  }
  function cacheIsSound(text, sha) {
    var want = str(sha).toLowerCase();
    if (!want || want.length !== 64) { return false; }
    return sha256(text) === want;
  }
  function acceptRemote(text, ctx, state) {
    var r = fromText(text, ctx, state);
    r.sha = sha256(text);
    return r;
  }

  root.NovaModels = {
    schema: function () { return SCHEMA; },
    modes: function () { return MODES.slice(); },
    providers: function () { return PROVIDERS.slice(); },
    catalogOf: catalogOf,
    validate: validate,
    apply: apply,
    fromText: fromText,
    sha256: sha256,
    cacheIsSound: cacheIsSound,
    acceptRemote: acceptRemote
  };
})(typeof window !== 'undefined' ? window : globalThis);
