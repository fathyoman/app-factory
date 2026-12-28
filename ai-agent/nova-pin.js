/* تثبيت الموديل: مين يرد، وإزاي فتحي يشوف ويغيّر بضغطة.
 *
 * اللي بيتخزن: `aiModelPin` بالشكل «المزود» أو «المزود:اسم الموديل» — زي `local` أو `local:1.7b`
 * أو `gemini:gemini-flash-latest`. فاضي يعني مفيش تثبيت، والاختيار بيرجع للوضع (Single/Auto/Group).
 *
 * القايمة بتتبني من اللي موجود فعلًا على الجهاز: دماغ الموبايل من جسر NovaBrain، وموديلات Gemini
 * من القايمة اللي رجعت من جوجل نفسها (GMODELS)، والموديل المكتوب لكل مزود في الإعدادات. مفيش اسم
 * موديل مكتوب هنا بالإيد: اسم قديم في قايمة معناه طلب بيروح لموديل اتشال من الخدمة، والفشل بعد كده
 * بيبان كأنه عطل في نوفا.
 *
 * سطر الوجهة تحت خانة الكتابة بيقول الرسالة رايحة فين قبل ما تتبعت، وده اللي بيخلي أي إرسال لموديل
 * سحابي ظاهر لفتحي قبل ما يحصل مش بعده.
 */
(function (root) {
  'use strict';

  var LS = 'aiModelPin';
  var CLOUD = ['gemini', 'groq', 'openrouter', 'pollinations', 'custom'];

  function modes() { return root.NovaModes || null; }

  function parse(s) { var M = modes(); return M ? M.parsePin(s) : null; }

  /* الاسم المخزّن، بعد ما يتأكد إن الموديل لسه موجود. موديل Gemini اتشال من القايمة معناها
     التثبيت بيرجع للمزود نفسه، والسطر بيقول كده بدل ما يوعد بموديل مش موجود. */
  function effective() {
    var p = null;
    try { p = parse(localStorage.getItem(LS) || ''); } catch (e) { p = null; }
    if (!p) { return null; }
    if (p.provider === 'gemini' && p.model) {
      var list = (typeof GMODELS !== 'undefined' && GMODELS) ? GMODELS : [];
      if (list.length && list.indexOf(p.model) < 0) { return { provider: 'gemini', model: '' }; }
    }
    return p;
  }

  function keyOf(p) { var M = modes(); return M ? M.pinKey(p) : ''; }

  function save(p) {
    try {
      if (p && p.provider) { localStorage.setItem(LS, keyOf(p)); }
      else { localStorage.removeItem(LS); }
    } catch (e) {}
    try { if (root.nvLog) { nvLog('pin', keyOf(p) || 'none'); } } catch (e) {}
    paint();
    return effective();
  }

  function setProvider(prov, model) { return save(prov ? { provider: prov, model: model || '' } : null); }
  function clear() { return save(null); }

  /* ===== اللي على الموبايل ===== */
  /* قراءة الحالة من جسر أندرويد مكلفة: statusJson يجمع حالة التنزيل والملفات والرام والمحرك.
     من غير cache كانت entries/localReady/localLabel تستدعيه عدة مرات في نفس عملية الرسم،
     والضغط على اختيار المحلي كان يعيد نفس الفحص على خيط WebView. لقطة واحدة تكفي نصف ثانية. */
  var brainStatusAt = 0;
  var brainStatusValue = null;
  var BRAIN_STATUS_TTL_MS = 500;
  function brainStatus(force) {
    var now = Date.now();
    if (!force && brainStatusValue && now - brainStatusAt < BRAIN_STATUS_TTL_MS) { return brainStatusValue; }
    var b = root.NovaBrain;
    if (!b || !b.statusJson) {
      brainStatusValue = { state: 'ERROR', lastError: 'جسر الموديل المحلي غير متاح في النسخة الحالية.' };
      brainStatusAt = now;
      return brainStatusValue;
    }
    try {
      brainStatusValue = JSON.parse(b.statusJson() || '{}') || {};
      brainStatusAt = now;
      return brainStatusValue;
    } catch (e) {
      brainStatusValue = {
        state: 'ERROR',
        lastError: 'تعذر قراءة حالة الموديل: ' + ((e && e.message) ? e.message : String(e || 'سبب غير معروف'))
      };
      brainStatusAt = now;
      return brainStatusValue;
    }
  }

  function localReady(snapshot) {
    var j = snapshot || brainStatus();
    return !!(j && j.ready && (j.fileBytes || 0) > 0 && j.state !== 'ABSENT');
  }

  function localLabel(tier, snapshot) {
    var j = snapshot || brainStatus() || {};
    var t = tier || j.tier || '';
    if (!t || t === 'auto') { t = (typeof localStorage !== 'undefined' && localStorage.getItem('aiBrainTier')) || 'auto'; }
    if (t === 'auto') { return 'Qwen3 (اللي يناسب الرام)'; }
    return 'Qwen3 ' + String(t).toUpperCase();
  }

  /* ===== الأسماء ===== */
  function provName(p) {
    try { var c = (typeof provCfg === 'function') ? provCfg(p) : null; if (c && c.name) { return c.name; } } catch (e) {}
    return p || '';
  }

  function provModel(p) {
    try {
      var c = (typeof provCfg === 'function') ? provCfg(p) : null;
      if (!c) { return ''; }
      if (p === 'gemini') {
        var list = (typeof GMODELS !== 'undefined' && GMODELS) ? GMODELS : [];
        return list[0] || '';
      }
      return c.model || '';
    } catch (e) { return ''; }
  }

  function provLabel(p, model) {
    var n = provName(p), m = model || provModel(p);
    return m ? (n + ' · ' + m) : n;
  }

  function labelOf(p) {
    if (!p || !p.provider) { return 'تلقائي'; }
    if (p.provider === 'local') { return 'الموبايل — ' + localLabel(p.model); }
    return provLabel(p.provider, p.model);
  }

  /* ===== القايمة: كل موديل ينفع يتثبت دلوقتي ===== */
  function entries() {
    var out = [];
    var j = brainStatus();
    var ready = localReady(j);
    var cur = (j && j.tier) || '';
    var tiers = ((j && j.tiers) || []).filter(function (t) { return t && t.tier && t.installed !== false; });
    if (!tiers.length) { tiers = [{ tier: cur || 'auto' }]; }
    var localError = j && (j.lastError || j.storedError ||
      ((j.state !== 'ABSENT' && j.reason) ? j.reason : ''));
    tiers.forEach(function (t) {
      out.push({
        key: 'local:' + t.tier,
        label: 'الموبايل — ' + localLabel(t.tier, j),
        sub: localError ? ('فشل: ' + String(localError).slice(0, 120)) :
          (j && j.checking ? 'جاري فحص الموديل...' :
            (ready ? 'من غير نت، ومفيش حاجة بتطلع من التليفون' : 'مش منزّل')),
        on: false
      });
    });
    var gk = false;
    try { gk = (typeof usable === 'function') && usable('gemini'); } catch (e) { gk = false; }
    if (gk) {
      var list = (typeof GMODELS !== 'undefined' && GMODELS) ? GMODELS.slice(0, 6) : [];
      if (!list.length) { list = ['']; }
      list.forEach(function (m) {
        out.push({ key: m ? ('gemini:' + m) : 'gemini', label: provLabel('gemini', m), sub: 'سحابي · مفتاحك', on: false });
      });
    }
    CLOUD.forEach(function (p) {
      if (p === 'gemini') { return; }
      var ok = false;
      try { ok = (typeof usable === 'function') && usable(p); } catch (e) { ok = false; }
      if (!ok) { return; }
      out.push({ key: p, label: provLabel(p), sub: p === 'custom' ? 'سيرفرك' : 'سحابي', on: false });
    });
    var now = keyOf(effective());
    out.forEach(function (e) { e.on = (e.key === now); });
    return out;
  }

  /* ===== الشيت ===== */
  function el(tag, css, text) {
    var e = document.createElement(tag);
    if (css) { e.style.cssText = css; }
    if (text != null) { e.textContent = text; }
    return e;
  }

  function close() {
    var s = document.getElementById('nvPinSheet');
    if (s && s.parentNode) { s.parentNode.removeChild(s); }
  }

  function pick(p) {
    var was = keyOf(effective());
    if (p && p.provider) {
      setProvider(p.provider, p.model);
      /* اختيار موديل معناه «استخدمه هو»: الوضع بيبقى مثبّت، ولو وقع بيقولك بدل ما يبدّل في السكات. */
      try { if (root.nvSetMode) { nvSetMode('single'); } } catch (e) {}
      /* المثبّت على الموبايل بيغيّر درجة الدماغ نفسها، وإلا كان التثبيت كلام على الشاشة بس. */
      if (p.provider === 'local') {
        var b = root.NovaBrain;
        var oldTier = null;
        try { oldTier = localStorage.getItem('aiBrainTier'); } catch (e) {}
        try {
          if (!b || typeof b.setTier !== 'function') {
            throw new Error('جسر الموديلات المحلية غير متاح في النسخة الحالية.');
          }
          localStorage.setItem('aiBrainTier', p.model || 'auto');
          var accepted = b.setTier(p.model || 'auto');
          if (accepted === false) {
            throw new Error('نوفا رفضت اختيار الموديل. راجع قائمة الموديلات وحالة الملف ثم حاول تاني.');
          }
        } catch (e) {
          try {
            if (oldTier === null) { localStorage.removeItem('aiBrainTier'); }
            else { localStorage.setItem('aiBrainTier', oldTier); }
          } catch (restoreError) {}
          var why = (e && e.message) ? e.message : String(e || 'سبب غير معروف');
          if (typeof addStep === 'function') { addStep('تعذر تغيير الموديل: ' + why); }
          if (root.nvSay) { nvSay('تعذر تغيير الموديل: ' + why); }
          save(was ? parse(was) : null);
          return;
        }
      }
    } else {
      clear();
      try { if (root.nvSetMode) { nvSetMode('auto'); } } catch (e) {}
    }
    close();
    try {
      var t = p ? ('من دلوقتي: ' + labelOf(p) + '.') : 'رجعت للتلقائي: المختار الأول وبعده الباقي.';
      if (typeof addStep === 'function') { addStep(t); }
      if (root.nvSay) { nvSay(t); }
    } catch (e) {}
    if (was !== keyOf(effective())) { try { if (root.nvLog) { nvLog('pin', 'now ' + (keyOf(effective()) || 'auto')); } } catch (e) {} }
  }

  function sheet() {
    close();
    var wrap = el('div', 'position:fixed;inset:0;background:rgba(2,6,23,.72);z-index:60;display:flex;align-items:flex-end');
    wrap.id = 'nvPinSheet';
    wrap.onclick = function (ev) { if (ev.target === wrap) { close(); } };
    var card = el('div', 'width:100%;max-height:78vh;overflow:auto;background:#0f172a;border-top:1px solid #334155;border-radius:18px 18px 0 0;padding:14px 14px 18px;color:#e2e8f0');
    card.appendChild(el('div', 'font-size:16px;font-weight:700;margin:0 0 2px', 'مين يرد؟'));
    card.appendChild(el('div', 'font-size:12px;color:#94a3b8;margin:0 0 12px', 'اختيارك بيتحفظ على طول. اللي مختاره دلوقتي معلّم بـ ✓.'));
    var list = entries();
    list.forEach(function (e) {
      var row = el('button', 'display:block;width:100%;text-align:right;padding:12px;margin:0 0 8px;border:0;border-radius:14px;color:#fff;font-size:15px;font-weight:600;background:' + (e.on ? '#2563eb' : '#1e293b'));
      row.type = 'button';
      row.appendChild(el('div', '', (e.on ? '✓ ' : '') + e.label));
      row.appendChild(el('div', 'font-size:12px;font-weight:400;color:#94a3b8;margin-top:3px', e.sub));
      row.onclick = function () {
        var parts = String(e.key).split(':');
        pick({ provider: parts[0], model: parts[1] || '' });
      };
      card.appendChild(row);
    });
    var auto = el('button', 'display:block;width:100%;text-align:right;padding:12px;margin:6px 0 0;border:1px solid #334155;border-radius:14px;color:#e2e8f0;font-size:15px;background:transparent', 'تلقائي — المختار الأول وبعده الباقي');
    auto.type = 'button';
    auto.onclick = function () { pick(null); };
    card.appendChild(auto);
    card.appendChild(el('div', 'font-size:12px;color:#94a3b8;margin:10px 0 0', 'الموديل المحلي مش بيشارك في وضع «اتنين مع بعض»: على موبايل ٨ جيجا هو أبطأ من السحابة، فوجوده في السباق بيحرق بطارية من غير ما يفوز.'));
    wrap.appendChild(card);
    document.body.appendChild(wrap);
  }

  /* ===== سطر الوجهة: قبل الإرسال، مش بعده ===== */
  function dest() {
    try {
      if (typeof OFF !== 'undefined' && OFF.on) {
        return 'بدون نت: الرد من الموبايل أو الكتب، ومفيش حاجة بتطلع من التليفون.';
      }
      var pin = effective();
      var mode = (root.nvMode ? root.nvMode() : 'auto');
      var order = [];
      try { order = (typeof buildOrder === 'function') ? buildOrder() : []; } catch (e) { order = []; }
      if (pin && pin.provider === 'local') {
        /* الوعد بالسكوت بيتقال بشرط واحد: مفيش مزوّد جاهز ياخد الدور لو المحلي وقع. طالما فيه بديل،
           السطر بيسمّيه بدل ما يوعد بحاجة مش مضمونة. */
        if (!localReady()) {
          return 'الموديل المحلي مش منزّل. ' + (order.length ? ('الرسالة هتتبعت لـ ' + provLabel(order[0]) + ' (سحابي).') : 'الرسالة مش هتتبعت لحد.');
        }
        var s = 'الرد من الموبايل: ' + localLabel(pin.model) + '.';
        if (order.length) { s += ' لو وقع، هيتبعت لـ ' + provLabel(order[0]) + ' (سحابي).'; }
        else { s += ' مفيش حاجة بتطلع من التليفون.'; }
        return s;
      }
      if (!order.length) { return 'مفيش مزود جاهز، فالرسالة مش هتتبعت لحد.'; }
      var first = order[0], second = order[1];
      if (mode === 'group' && second) {
        return 'هيتبعت لـ ' + provLabel(first) + ' و' + provLabel(second) + ' في نفس الوقت (سحابي) — أول رد بيفوز.';
      }
      var out = 'هيتبعت لـ ' + provLabel(first) + ' (سحابي).';
      if (mode === 'single') { out += ' ولو فشل، بيقولك.'; }
      else if (second) { out += ' ولو فشل: ' + provLabel(second) + '.'; }
      return out;
    } catch (e) { return ''; }
  }

  function paint() {
    try { hook(); } catch (e) {}
    try {
      var line = document.getElementById('nvDest');
      if (line) {
        var t = dest();
        line.textContent = t;
        line.style.display = t ? 'block' : 'none';
      }
    } catch (e) {}
    try { if (document.getElementById('nvPinRow')) { paintRow(); } } catch (e) {}
  }

  /* ===== صف الإعدادات ===== */
  function paintRow() {
    var box = document.getElementById('nvPinRow');
    if (!box) { return; }
    var now = document.getElementById('nvPinNow');
    if (now) { now.textContent = labelOf(effective()); }
    var list = entries();
    var wrap = document.getElementById('nvPinList');
    if (!wrap) { return; }
    wrap.innerHTML = '';
    list.forEach(function (e) {
      var b = el('button', 'display:block;width:100%;text-align:right;padding:11px 12px;margin:5px 0;border:0;border-radius:12px;color:#fff;font-size:14px;background:' + (e.on ? '#2563eb' : '#334155'), (e.on ? '✓ ' : '') + e.label);
      b.type = 'button';
      b.onclick = function () {
        var parts = String(e.key).split(':');
        pick({ provider: parts[0], model: parts[1] || '' });
      };
      wrap.appendChild(b);
    });
    var auto = el('button', 'display:block;width:100%;text-align:right;padding:11px 12px;margin:5px 0;border:1px solid #334155;border-radius:12px;color:#e2e8f0;font-size:14px;background:transparent', 'تلقائي (مفيش تثبيت)');
    auto.type = 'button';
    auto.onclick = function () { pick(null); };
    wrap.appendChild(auto);
  }

  function row() {
    var body = document.querySelector('#settings .sbody');
    if (!body) { return; }
    if (document.getElementById('nvPinRow')) { paintRow(); return; }
    var card = el('div', '');
    card.className = 'card';
    card.id = 'nvPinRow';
    var f = el('div', '');
    f.className = 'fld';
    f.appendChild(el('label', '', 'الموديل اللي يرد'));
    var now = el('div', 'font-size:13px;color:#93c5fd;margin:6px 0', labelOf(effective()));
    now.id = 'nvPinNow';
    f.appendChild(now);
    var list = el('div', '');
    list.id = 'nvPinList';
    f.appendChild(list);
    f.appendChild(el('div', 'font-size:12px;color:#94a3b8;margin-top:6px', 'تثبيت موديل بيخلي نوفا تسأله هو الأول. لو وقع، الرد بيقولك مين رد بدله — مش بتبدّل في السكات.'));
    card.appendChild(f);
    var modeRow = document.getElementById('nvModeRow');
    var anchor = modeRow || (document.getElementById('provider') && document.getElementById('provider').closest ? document.getElementById('provider').closest('.card') : null);
    if (anchor && anchor.parentNode) { anchor.parentNode.insertBefore(card, anchor.nextSibling); } else { body.appendChild(card); }
    paintRow();
  }

  /* الملف ده بيتحمّل قبل ما openSettings تتعريف في الصفحة، فالربط بيحصل أول مرة تتاح فيه — مش مرة
     واحدة وقت التحميل. من غير كده الصف مكانش هيتضاف أبدًا. */
  function hook() {
    if (typeof root.openSettings !== 'function' || root.openSettings.__nvPin) { return false; }
    var oo = root.openSettings;
    root.openSettings = function () {
      var r = oo.apply(this, arguments);
      try { row(); paint(); } catch (e) {}
      return r;
    };
    root.openSettings.__nvPin = 1;
    return true;
  }

  root.NovaPin = {
    get: effective,
    set: setProvider,
    clear: clear,
    key: keyOf,
    label: labelOf,
    provLabel: provLabel,
    entries: entries,
    sheet: sheet,
    pick: pick,
    close: close,
    dest: dest,
    paint: paint,
    row: row,
    hook: hook,
    localReady: localReady,
    localLabel: localLabel
  };

  try { setTimeout(function () { try { hook(); paint(); } catch (e) {} }, 1200); } catch (e) {}
})(typeof window !== 'undefined' ? window : globalThis);
