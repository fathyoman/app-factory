/*
 * nova-quiet.js — السكوت. أصعب بند وأهمه.
 *
 * القاعدة اللي بيحميها الملف ده: **السكوت هو الحالة الافتراضية، والكلام استثناء له سبب.**
 * الشاشة بتفضل حيّة (تنفّس، وهج، سطر حضور) من غير ما تنطق. مفيش ترحيب مكرر، مفيش
 * «أنا هنا لو احتجتني» كل ما الصفحة تعيد الرسم، ومفيش موديل بيتنده وهو مش محتاج.
 *
 * كل الدوال هنا نقية: بتاخد وقائع ووقت وترجع قرار. مفيش مؤقتات ولا تخزين جوّا الملف.
 *
 * واجهة:
 *   NovaQuiet.openSession(state, now, opts)   → {greet, text, reason}
 *   NovaQuiet.say(session, text, now)         → {ok, session}   (بيسكّتها بعد ما تتكلم)
 *   NovaQuiet.heartbeat(session, now)         → {repaint, key, at}
 *   NovaQuiet.afterReply(session, now)        → session         (بعد أي رد: سكوت تاني)
 */
(function (root) {
  'use strict';

  var MIN = 60000;

  /* أقل مدة بين جملتين من غير سبب: لو قالت حاجة، مش هتقول تانية قبل كده. */
  var SPEAK_GAP = 10 * MIN;
  /* أقصى عدد جمل من غير ما صاحب الجهاز يتكلم. بعد كده تسكت لحد ما هو يبدأ. */
  var MAX_UNPROMPTED = 1;

  function n(v) { return typeof v === 'number' && isFinite(v) ? v : 0; }

  function fresh() {
    return { greeted: false, said: 0, lastSaidAt: 0, lastBeatAt: 0 };
  }

  /*
   * قرار الفتح. الترحيب مسموح مرة واحدة في الجلسة، وبرضو لازم تكون غابت غيبة تستاهل.
   * السطر نفسه بييجي من NovaSelfRules.line — الملف ده بيقول «تنطق ولا لأ»، مش «تقول إيه».
   */
  function openSession(state, now, opts) {
    state = state || {};
    opts = opts || {};
    now = n(now) || Date.now();
    var line = opts.line || null;
    var session = opts.session || fresh();
    if (session.greeted) return { greet: false, text: '', reason: 'already-greeted' };
    if (!line) return { greet: false, text: '', reason: 'nothing-to-say' };
    if (line.silent) return { greet: false, text: '', reason: 'silent' };
    if (!line.text) return { greet: false, text: '', reason: 'nothing-to-say' };
    /* سطر الوعد المفتوح مسموح حتى لو قريبة: هو سبب، مش تحية. */
    var isOpenThread = !!(state.open_thread && state.open_thread.text);
    if (!isOpenThread && opts.awayOk === false) return { greet: false, text: '', reason: 'not-away' };
    return { greet: true, text: line.text, reason: isOpenThread ? 'open-thread' : 'returned' };
  }

  /* أي كلام جديد: بيتسجل، والجلسة بتقفل باب الترحيب. */
  function say(session, text, now) {
    session = session || fresh();
    var t = String(text || '').trim();
    if (!t) return { ok: false, session: session };
    var next = {
      greeted: true,
      said: n(session.said) + 1,
      lastSaidAt: n(now) || Date.now(),
      lastBeatAt: n(session.lastBeatAt)
    };
    return { ok: true, session: next };
  }

  /*
   * دقة القلب: الشاشة بتفضل حيّة من غير كلام. الرد هنا بيقول «عيد الرسم ولا لأ» —
   * مرة كل دقيقة بالكتير، عشان تليفون ضعيف ما يسخنش من Breathing.
   */
  function heartbeat(session, now) {
    session = session || fresh();
    now = n(now) || Date.now();
    var last = n(session.lastBeatAt);
    if (last && now - last < MIN) return { repaint: false, key: 'wait', at: last };
    return { repaint: true, key: 'beat', at: now };
  }

  /* بعد أي رد (منها أو من صاحبها): سكوت تاني. مش بنترجم الرد لترحيب جديد. */
  function afterReply(session, now) {
    session = session || fresh();
    return {
      greeted: true,
      said: n(session.said),
      lastSaidAt: n(session.lastSaidAt),
      lastBeatAt: n(now) || Date.now()
    };
  }

  /* هل مسموح لها تبدأ كلام من غير ما حد يسأل؟ */
  function maySpeakUnprompted(session, now) {
    session = session || fresh();
    now = n(now) || Date.now();
    if (n(session.said) >= MAX_UNPROMPTED) return false;
    if (session.lastSaidAt && now - session.lastSaidAt < SPEAK_GAP) return false;
    return true;
  }

  var api = {
    SPEAK_GAP: SPEAK_GAP,
    MAX_UNPROMPTED: MAX_UNPROMPTED,
    fresh: fresh,
    openSession: openSession,
    say: say,
    heartbeat: heartbeat,
    afterReply: afterReply,
    maySpeakUnprompted: maySpeakUnprompted
  };
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
  if (root) root.NovaQuiet = api;
})(typeof window !== 'undefined' ? window : (typeof globalThis !== 'undefined' ? globalThis : this));
