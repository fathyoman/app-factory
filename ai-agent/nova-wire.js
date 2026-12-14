/*
 * nova-wire.js — نقطة الوصل الوحيدة. الصفحة بتعمل سطرين، وده بيعمل الباقي.
 *
 * الهدف: أقل عدد لمسات في `index.html` (الملف الكبير اللي بيتعدّل كتير). الصفحة بتضيف
 * سكربت واحد وبتنادي `NovaWire.boot(el)`، وبعدها بتنادي هوك عند كل دور. كل القرار في
 * الموديولات التانية، والملف ده بيرتّبهم وبيتكلم مع الجسر `window.NovaSelf`.
 *
 * لو الجسر مش موجود (متصفح عادي، أو نسخة قديمة)، كل حاجة بترجع null وبتسكت. مفيش استثناء.
 */
(function (root) {
  'use strict';

  var W = null; // آخر حالة مقروءة
  var session = null;

  function bridge() { return (root && root.NovaSelf) || null; }

  function read() {
    var b = bridge();
    if (!b || typeof b.read !== 'function') return null;
    try {
      var raw = b.read();
      return raw ? root.NovaState.parse(raw) : root.NovaState.empty();
    } catch (e) {
      return null;
    }
  }

  function write(state) {
    var b = bridge();
    if (!b || typeof b.write !== 'function') return false;
    try { return !!b.write(root.NovaState.stringify(state)); } catch (e) { return false; }
  }

  /* بيتنادى مرة عند فتح الصفحة. بيرجّع السطر اللي اترسم، أو null. */
  function boot(el, now) {
    if (!root || !root.NovaState || !root.NovaSelfRules) return null;
    now = now || Date.now();
    var before = read();
    if (!before) return null;
    /* السطر بيتحسب على الحالة *قبل* ما نسجّل الحضور، وإلا الغيبة تتمسح في نفس اللحظة. */
    var line = root.NovaSelfRules.line(before, now);
    var state = root.NovaState.seen(before, now);
    write(state);
    W = state;
    session = root.NovaQuiet.fresh();
    var opened = root.NovaQuiet.openSession(before, now, { line: line, session: session });
    var painted = root.NovaSelfRules.paint(el, before, now);
    if (opened.greet) session = root.NovaQuiet.say(session, opened.text, now).session;
    return { state: state, line: line, greet: opened, painted: painted, body: root.NovaSelfRules.body(line.key) };
  }

  function record(kind, text, now) {
    if (!root || !root.NovaState) return null;
    now = now || Date.now();
    var state = W || read();
    if (!state) return null;
    W = root.NovaState.moment(state, kind, text, now);
    write(W);
    return W;
  }

  function onUserTurn(text, now) { return record('user', text, now); }
  function onNovaReply(text, now) {
    var s = record('nova', text, now);
    if (session) session = root.NovaQuiet.afterReply(session, now || Date.now());
    return s;
  }
  function onPromise(text, now) { return record('promise', text, now); }
  function onTaskFailed(text, now) { return record('task_fail', text, now); }
  function onTaskDone(text, now) { return record('task_ok', text, now); }

  /* ---------- الطموح ---------- */

  function goals() {
    var state = W || read();
    return state && root.NovaGoals ? root.NovaGoals.parse(JSON.stringify(state.goals || [])) : [];
  }

  function saveGoals(next) {
    if (!root || !root.NovaState) return null;
    var state = W || read();
    if (!state) return null;
    W = root.NovaState.withGoals(state, next);
    write(W);
    return W.goals;
  }

  /* طموح جديد. بيرجع القايمة بعد المحاولة، حتى لو اترفض. */
  function createGoal(spec, now) {
    if (!root || !root.NovaGoals) return [];
    return saveGoals(root.NovaGoals.create(goals(), spec, now || Date.now())) || [];
  }

  /* خطوة اتعملت. بتتسجل لحظة كمان، عشان الخيط يبان في الذات. */
  function tickGoal(id, index, text, now) {
    if (!root || !root.NovaGoals) return [];
    var t = now || Date.now();
    var next = saveGoals(root.NovaGoals.tick(goals(), id, index, t)) || [];
    if (text) record('task_ok', text, t);
    return next;
  }

  /*
   * لما تكون فاضية: بتاخد خطوة واحدة بس، أو null. القيود كلها في NovaGoals.nextIdle.
   * الملف ده مش بيشغّل موديل — بيرجّع الشغل للصفحة، والصفحة تنادي المحلي.
   */
  function idleTick(ctx, now) {
    if (!root || !root.NovaGoals) return null;
    return root.NovaGoals.nextIdle(goals(), ctx, now || Date.now());
  }

  /*
   * التركيب في صفحة موجودة: مش بنضيف عنصر تاني لو الصفحة عندها شريط حالة أصلًا
   * (nova-lifecycle.js بيحط `#nova-lifecycle-status`). بنقعد جنبه، ومش بنلمس حالته:
   * هو مسؤول عن «الآن جوّه التطبيق»، وإحنا مسؤولين عن «بقالها قد إيه».
   */
  function mount(doc, now) {
    doc = doc || (root && root.document);
    if (!doc) return null;
    var el = doc.getElementById('nova-self');
    if (!el) {
      el = doc.createElement('span');
      el.id = 'nova-self';
      el.setAttribute('role', 'status');
      el.setAttribute('aria-live', 'polite');
      el.style.cssText = 'font-size:11px;color:#9aa0a6;padding:4px 8px;white-space:nowrap';
      var anchor = doc.getElementById('nova-lifecycle-status') || doc.querySelector('header b');
      if (anchor && anchor.parentNode) anchor.parentNode.insertBefore(el, anchor.nextSibling);
      else if (doc.body) doc.body.appendChild(el);
    }
    return boot(el, now);
  }

  /* اللي بيتحط في أول الـsystem prompt. سطرين، معلّمين إنهم بيانات. */
  function context(now) {
    if (!root || !root.NovaSelfRules) return '';
    var state = W || read();
    if (!state) return '';
    return root.NovaSelfRules.contextLine(state, now || Date.now());
  }

  /* إعادة رسم سطر الحضور من غير ما تقول حاجة جديدة. */
  function paint(el, now) {
    if (!root || !root.NovaSelfRules) return null;
    var state = W || read();
    return state ? root.NovaSelfRules.paint(el, state, now || Date.now()) : null;
  }

  var api = {
    boot: boot, record: record, onUserTurn: onUserTurn, onNovaReply: onNovaReply,
    onPromise: onPromise, onTaskFailed: onTaskFailed, onTaskDone: onTaskDone,
    context: context, paint: paint,
    goals: goals, createGoal: createGoal, tickGoal: tickGoal, idleTick: idleTick, mount: mount,
    state: function () { return W; },
    session: function () { return session; }
  };
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
  if (root) root.NovaWire = api;
})(typeof window !== 'undefined' ? window : (typeof globalThis !== 'undefined' ? globalThis : this));
