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
    var mode = value.mode || str(state && state.mode) || '';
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

  root.NovaModels = {
    schema: function () { return SCHEMA; },
    modes: function () { return MODES.slice(); },
    providers: function () { return PROVIDERS.slice(); },
    catalogOf: catalogOf,
    validate: validate,
    apply: apply,
    fromText: fromText
  };
})(typeof window !== 'undefined' ? window : globalThis);
