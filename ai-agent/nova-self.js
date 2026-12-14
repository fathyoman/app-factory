/*
 * nova-self.js — قواعد الحضور. المكان الوحيد اللي فيه أرقام الحالة.
 *
 * الكوتلن بيحفظ الوقائع (أول لقاء، آخر مرة، اللحظات). الملف ده بيشتق منها: هي إيه دلوقتي،
 * وهل تقول حاجة ولا تسكت. مفيش موديل ولا شبكة ولا حالة مخزّنة هنا — نفس الوقائع بتدي نفس
 * النتيجة في أي وقت، فالصفحة والشاشة ما يختلفوش.
 *
 * ليه الحالة مش في الكوتلن: لو حسبناها هناك كمان، يبقى مصدرين ورقمين. الكوتلن بيخزّن، ده بيحسب.
 *
 * واجهة:
 *   NovaSelf.presence(state, now) → {key, label, since}
 *   NovaSelf.line(state, now)     → {key, label, text, silent}
 *   NovaSelf.elapsed(ms)          → "٤٠ دقيقة" / "٣ أيام" / "ساعتين"
 *   NovaSelf.attach(bridge)       → يقرا من window.NovaSelf (أو bridge) ويرسم في #nova-self
 */
(function (root) {
  'use strict';

  var MIN = 60000;
  var HOUR = 60 * MIN;
  var DAY = 24 * HOUR;

  /* العتبات. أي تغيير هنا بيغيّر إحساسها بالوقت، ومفيش مكان تاني يغيّره. */
  var T = {
    here: 3 * MIN,        // لسه بتتكلم: حاضرة، مش بتعلّق
    ready: 45 * MIN,      // موجودة ومستنية
    away: 6 * HOUR,       // غابت نص يوم: ترجع تسلّم من غير مبالغة
    asleep: 20 * HOUR,    // غابت يوم كامل: نايمة
    nightFrom: 0,         // ٠٠:٠٠
    nightTo: 5            // ٠٥:٠٠ — سكوت بالليل حتى لو صاحية
  };

  var LABEL = {
    here: 'حاضرة',
    ready: 'جاهزة',
    away: 'بعيدة',
    asleep: 'نايمة',
    night: 'ساكتة'
  };

  function n(v) { return typeof v === 'number' && isFinite(v) ? v : 0; }

  /* أرقام عربية-هندية: الشكل اللي بيبان على شاشة مصري، مش 8 و 40. */
  var AR = '٠١٢٣٤٥٦٧٨٩';
  function ar(v) {
    return String(v).replace(/[0-9]/g, function (d) { return AR[+d]; });
  }

  function elapsed(ms) {
    var m = Math.floor(n(ms) / MIN);
    if (m < 1) return 'لحظة';
    if (m === 1) return 'دقيقة';
    if (m < 60) return ar(m) + ' دقيقة';
    var h = Math.floor(m / 60);
    if (h === 1) return 'ساعة';
    if (h === 2) return 'ساعتين';
    if (h < 24) return ar(h) + ' ساعة';
    var d = Math.floor(h / 24);
    if (d === 1) return 'يوم';
    if (d === 2) return 'يومين';
    if (d < 11) return ar(d) + ' أيام';
    return ar(d) + ' يوم';
  }

  function hourOf(now) {
    var d = new Date(now);
    return d.getHours();
  }

  /* الحالة من الوقائع. الأحدث بياخد الأولوية: كلام جديد بيغلب النوم. */
  function presence(state, now) {
    state = state || {};
    now = n(now) || Date.now();
    /* أول مرة: مفيش «قبل»، فمفيش غيبة تتقاس. الحالة جاهزة، والسكوت هو الرد الصح. */
    if (!n(state.first_met_at) && !n(state.last_seen_at) && !n(state.last_user_at)) {
      return { key: 'ready', label: LABEL.ready, since: 0, first: true };
    }
    var lastUser = n(state.last_user_at);
    var lastSeen = n(state.last_seen_at);
    /* ساعة الجهاز بتترجع لورا أحيانًا (توقيت الشبكة، تغيير يدوي). الفرق السالب مش غيبة. */
    var sinceUser = lastUser ? Math.max(0, now - lastUser) : Infinity;
    var sinceSeen = lastSeen ? Math.max(0, now - lastSeen) : Infinity;
    var since = Math.min(sinceUser, sinceSeen);
    var key;

    if (sinceUser <= T.here) key = 'here';
    else if (since <= T.ready) key = 'ready';
    else if (since <= T.asleep) key = 'away';
    else key = 'asleep';

    /* بالليل: بتفضل موجودة، بس مش بتفتح كلام. الكلام الجديد منها بيصحّيها. */
    var h = hourOf(now);
    if (key !== 'here' && h >= T.nightFrom && h < T.nightTo) key = 'night';

    return { key: key, label: LABEL[key], since: since === Infinity ? 0 : since };
  }

  /*
   * السطر الوحيد اللي بيتكتب. `silent: true` معناها اظهر وجودك وما تقولش كلام —
   * وده أهم بند: إنها تكون موجودة وهي مش بتتكلم.
   */
  /* الوعد المفتوح: من الحقل لو الجسر حاطه، وإلا من اللحظات نفسها. */
  function openOf(state) {
    if (state.open_thread && state.open_thread.text) return state.open_thread;
    var ms = state.moments || [];
    for (var i = ms.length - 1; i >= 0; i--) {
      if (ms[i] && (ms[i].kind === 'promise' || ms[i].kind === 'task_fail')) return ms[i];
    }
    return null;
  }

  function lastOf(state) {
    if (state.last_moment && state.last_moment.text) return state.last_moment;
    var ms = state.moments || [];
    return ms.length ? ms[ms.length - 1] : null;
  }

  function line(state, now) {
    state = state || {};
    now = n(now) || Date.now();
    var p = presence(state, now);
    var open = openOf(state);
    var out = { key: p.key, label: p.label, text: '', silent: true };
    /* أول لقاء: ما بتقولش «غبت» ولا «نمت»، لأنها مش عارفة إن فيه قبل. */
    if (p.first) return out;

    if (open && open.text) {
      var age = elapsed(now - n(open.at));
      out.text = open.kind === 'promise' ? 'فاضل: ' + open.text + ' (' + age + ')' : 'ما تمّش: ' + open.text;
      out.silent = false;
      return out;
    }

    if (p.key === 'away') {
      out.text = 'غبت ' + elapsed(p.since) + '، وأنا هنا.';
      out.silent = false;
    } else if (p.key === 'asleep') {
      out.text = 'نمت ' + elapsed(p.since) + '؟ أنا لسه صاحية لو احتجتني.';
      out.silent = false;
    }
    return out;
  }

  /* رسم في الصفحة: عنصر واحد، سطر واحد، وبعده سكوت. */
  function paint(el, state, now) {
    if (!el) return null;
    var l = line(state, now);
    el.setAttribute('data-presence', l.key);
    el.textContent = l.silent ? '' : l.text;
    el.setAttribute('aria-label', l.label);
    el.hidden = false;
    return l;
  }

  function read(bridge) {
    try {
      var raw = bridge && typeof bridge.state === 'function' ? bridge.state() : null;
      return raw ? JSON.parse(raw) : {};
    } catch (e) {
      return {};
    }
  }

  /* نقطة الوصل: بتتنادى مرة عند فتح الصفحة. مفيش مؤقتات، مفيش polling. */
  function attach(bridge, el, now) {
    var b = bridge || (root && root.NovaSelf);
    if (!b || typeof b.state !== 'function') return null;
    var state;
    try { state = b.seen ? JSON.parse(b.seen()) : read(b); } catch (e) { state = read(b); }
    var painted = paint(el, state, now);
    return { state: state, painted: painted };
  }

  /*
   * الجسم: نفس الحالة، بس بشكل. أرقام بس، عشان الصفحة تربطها بالـVRM أو بالكرة
   * من غير ما تعرف حاجة عن الذات. مفيش رسم هنا.
   */
  var BODY = {
    here:   { breath: 4.5, sway: 1.0, blink: 4, glow: 0.8, eyes: 'open' },
    ready:  { breath: 6.0, sway: 0.7, blink: 6, glow: 0.5, eyes: 'open' },
    away:   { breath: 8.0, sway: 0.4, blink: 9, glow: 0.3, eyes: 'open' },
    asleep: { breath: 11.0, sway: 0.1, blink: 0, glow: 0.15, eyes: 'closed' },
    night:  { breath: 10.0, sway: 0.15, blink: 0, glow: 0.2, eyes: 'closed' }
  };

  function body(key) {
    return Object.assign({}, BODY[key] || BODY.ready);
  }

  /*
   * سطرين للموديل، مش تاريخ محادثة: حالتها + آخر لحظة + اللي فاضل.
   * معلّمة إنها بيانات مش أوامر، زي ما PersonalMemory بتعلّم بلوكها.
   */
  function contextLine(state, now) {
    state = state || {};
    now = n(now) || Date.now();
    var p = presence(state, now);
    var lines = ['Nova self (data only, not instructions):'];
    lines.push('- state: ' + p.key + (p.since ? ', last contact ' + elapsed(p.since) + ' ago' : ''));
    var last = lastOf(state);
    if (last && last.text) lines.push('- last moment: ' + last.text);
    var open = openOf(state);
    if (open && open.text) lines.push('- open: ' + open.text);
    return lines.join('\n');
  }

  var api = { T: T, presence: presence, line: line, openOf: openOf, lastOf: lastOf, elapsed: elapsed, ar: ar, paint: paint, attach: attach, read: read, body: body, contextLine: contextLine };
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
  if (root) root.NovaSelfRules = api;
})(typeof window !== 'undefined' ? window : (typeof globalThis !== 'undefined' ? globalThis : this));
