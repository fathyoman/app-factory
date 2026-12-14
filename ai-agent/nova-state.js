/*
 * nova-state.js — قواعد الذات. كل السلوك هنا، في JS، لأن ده اللي بيتختبر فعلًا.
 *
 * الكوتلن بقى طبقة تخزين بس: بيقرا نص وبيحفظ نص. مفيش قرار في الكوتلن، عشان أول ما الشغل
 * يدخل الريبو ما يكونش فيه منطق مالوش اختبار بيشتغل هنا.
 *
 * الشكل (JSON):
 *   { first_met_at, last_seen_at, last_user_at, last_spoke_at, open_count, persona_revision, moments: [{at, kind, text}] }
 *
 * واجهة:
 *   NovaState.empty()
 *   NovaState.parse(text) / stringify(state)
 *   NovaState.seen(state, now)
 *   NovaState.moment(state, kind, text, now)     (بيرفض الأسرار والفلوس والطويل)
 *   NovaState.forgetThread(state)
 *   NovaState.openThread(state)
 *   NovaState.withRevision(state, rev)
 *   NovaState.refused(text)
 */
(function (root) {
  'use strict';

  var MAX_MOMENTS = 12;
  var MAX_TEXT = 140;
  var KINDS = ['user', 'nova', 'task_ok', 'task_fail', 'promise', 'note'];

  var SECRET = /(\b(?:\d[ -]?){13,19}\b)|password|passcode|\bpin\b|\botp\b|cvv|cvc|api[ _-]?key|secret|token|private key|seed phrase|recovery code|كلمة السر|كلمه السر|الرقم السري|باسورد|رمز التحقق|كود التحقق/i;
  var MONEY = /(ادفع|دفع|تحويل|رصيد|شراء|اشتري|اشتر|فاتورة|اشتراك مدفوع|pay|purchase|buy|transfer|checkout|wallet|top up|شحن الرصيد)/i;

  function num(v) { return typeof v === 'number' && isFinite(v) ? v : 0; }

  function empty() {
    return { first_met_at: 0, last_seen_at: 0, last_user_at: 0, last_spoke_at: 0, open_count: 0, persona_revision: '', moments: [], goals: [] };
  }

  /* الهمزات والتشكيل بيتشالوا قبل المطابقة، زي IntentRouter.normalize. */
  function norm(text) {
    return String(text || '')
      .replace(/[\u064B-\u0652\u0640]/g, '')
      .replace(/[أإآٱ]/g, 'ا')
      .replace(/ى/g, 'ي')
      .replace(/ة/g, 'ه');
  }

  function refused(text) {
    var t = norm(text);
    return SECRET.test(t) || MONEY.test(t);
  }

  function parse(text) {
    if (!text || typeof text !== 'string') return empty();
    var o;
    try { o = JSON.parse(text); } catch (e) { return empty(); }
    if (!o || typeof o !== 'object') return empty();
    var moments = [];
    if (Array.isArray(o.moments)) {
      for (var i = 0; i < o.moments.length; i++) {
        var m = o.moments[i];
        if (!m || typeof m.text !== 'string' || !m.text.trim()) continue;
        moments.push({
          at: num(m.at),
          kind: KINDS.indexOf(m.kind) >= 0 ? m.kind : 'note',
          text: m.text.trim()
        });
      }
    }
    return {
      first_met_at: num(o.first_met_at),
      last_seen_at: num(o.last_seen_at),
      last_user_at: num(o.last_user_at),
      last_spoke_at: num(o.last_spoke_at),
      open_count: Math.max(0, Math.floor(num(o.open_count))),
      persona_revision: String(o.persona_revision || '').slice(0, 40),
      moments: moments.slice(-MAX_MOMENTS),
      /* الطموح في نفس الملف، مش ملف تاني: نفس الكاتب، نفس البوابة، ونفس النسخة الاحتياطية.
         التحقق من شكل الأهداف في nova-goals.js. */
      goals: Array.isArray(o.goals) ? o.goals : []
    };
  }

  function stringify(state) {
    var s = parse(JSON.stringify(state || {}));
    return JSON.stringify(s);
  }

  function seen(state, now) {
    var s = parse(JSON.stringify(state || {}));
    now = num(now) || Date.now();
    if (!s.first_met_at) s.first_met_at = now;
    s.last_seen_at = now;
    s.open_count = s.open_count + 1;
    return s;
  }

  function moment(state, kind, text, now) {
    var s = parse(JSON.stringify(state || {}));
    now = num(now) || Date.now();
    var t = String(text || '').replace(/\s+/g, ' ').trim().slice(0, MAX_TEXT);
    if (!t || refused(t)) return s;
    var k = KINDS.indexOf(kind) >= 0 ? kind : 'note';
    s.moments = s.moments.concat([{ at: now, kind: k, text: t }]).slice(-MAX_MOMENTS);
    if (!s.first_met_at) s.first_met_at = now;
    if (k === 'user') { s.last_user_at = now; s.last_seen_at = now; }
    if (k === 'nova') s.last_spoke_at = now;
    return s;
  }

  function openThread(state) {
    var s = state || empty();
    var ms = s.moments || [];
    for (var i = ms.length - 1; i >= 0; i--) {
      if (ms[i].kind === 'promise' || ms[i].kind === 'task_fail') return ms[i];
    }
    return null;
  }

  function forgetThread(state) {
    var s = parse(JSON.stringify(state || {}));
    s.moments = [];
    s.last_user_at = 0;
    s.last_spoke_at = 0;
    return s;
  }

  /* الطموح بيتكتب من nova-goals.js وبيرجع هنا. */
  function withGoals(state, goals) {
    var s = parse(JSON.stringify(state || {}));
    s.goals = Array.isArray(goals) ? goals : [];
    return s;
  }

  function withRevision(state, rev) {
    var s = parse(JSON.stringify(state || {}));
    s.persona_revision = String(rev || '').slice(0, 40);
    return s;
  }

  var api = {
    MAX_MOMENTS: MAX_MOMENTS, MAX_TEXT: MAX_TEXT, KINDS: KINDS,
    empty: empty, parse: parse, stringify: stringify, seen: seen, moment: moment,
    openThread: openThread, forgetThread: forgetThread, withRevision: withRevision, withGoals: withGoals, refused: refused
  };
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
  if (root) root.NovaState = api;
})(typeof window !== 'undefined' ? window : (typeof globalThis !== 'undefined' ? globalThis : this));
