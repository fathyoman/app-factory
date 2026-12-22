/* Model modes: Single, Auto, Group — plus the pin, and the rule that a phone tool runs once per request.
 *
 * The pin is a concrete model the owner picked (`aiModelPin`: "local", "local:1.7b",
 * "gemini:gemini-flash-latest", "groq"). It is a reordering, not a fourth mode: the caller puts the
 * pinned provider first in `order`, and every mode then does what it always did. A pin whose model is
 * gone falls back to the provider's own default instead of asking for a name the service retired.
 *
 * Single: the first provider in the order — the pin, when there is one — and nobody else. If it fails,
 *         it says so. No silent switching, because a silent switch is how a user ends up reading a
 *         different model's answer and never knowing. The turn's repair step and the phone's own model
 *         still catch the failure, and both announce themselves in the reply.
 * Auto:   the pin first, then the others in order (this is what buildOrder already does). One answer,
 *         from whichever provider got there.
 * Group:  two different providers get the same question at once and the first usable answer wins; the
 *         other one is not shown and the turn does not wait for it. This replaced "the longer answer
 *         wins", which was not a rule about quality — length says nothing about being right — and
 *         waiting for both made a group turn as slow as its slowest model for no measured gain.
 *         What a race buys is the faster of the two; what it does not buy is the better of the two.
 *
 * The guard: in Group the same question reaches more than one model, so a tool the model asks for
 * must not run twice. toolOnce() is keyed by the request id and the tool call, and the first
 * caller wins.
 */
(function (root) {
  'use strict';

  var MODES = ['single', 'auto', 'group'];
  var GROUP_MAX = 2;
  var MIN_ANSWER = 12;      // shorter than this is not an answer worth choosing

  function normMode(m) {
    m = String(m || '').toLowerCase();
    return MODES.indexOf(m) >= 0 ? m : 'auto';
  }

  /* Which providers this mode will actually call, in order. `order` is buildOrder()'s result. */
  function plan(mode, order) {
    var m = normMode(mode);
    var list = (order || []).filter(function (p, i, a) { return p && a.indexOf(p) === i; });
    if (m === 'single') { return list.slice(0, 1); }
    if (m === 'group') { return list.slice(0, GROUP_MAX); }
    return list;
  }

  /* ===== التثبيت =====
   * المفتاح المخزّن: «المزود» أو «المزود:الموديل». الموديل ممكن يكون فاضي (معناه موديل المزود
   * الافتراضي)، و«local:1.7b» معناه درجة معيّنة من دماغ الموبايل. أي مزود مش في القايمة بيرجع null،
   * والتنضيف بيمسحه بدل ما التطبيق يحاول يستخدم حاجة مش موجودة. */
  var PIN_PROVIDERS = ['local', 'gemini', 'groq', 'openrouter', 'pollinations', 'custom'];

  function parsePin(s) {
    var raw = String(s == null ? '' : s).trim();
    if (!raw) { return null; }
    var i = raw.indexOf(':');
    var prov = (i < 0 ? raw : raw.slice(0, i)).toLowerCase();
    var model = i < 0 ? '' : raw.slice(i + 1).trim();
    if (PIN_PROVIDERS.indexOf(prov) < 0) { return null; }
    return { provider: prov, model: model };
  }

  function pinKey(p) {
    if (!p || !p.provider || PIN_PROVIDERS.indexOf(p.provider) < 0) { return ''; }
    return p.model ? (p.provider + ':' + p.model) : p.provider;
  }

  /* ===== المسابقة =====
   * أول رد صالح بيفوز، والباقي بيتساب. `ask` بيرجع {ok, text} وممكن يرفض. القرار بيتاخد على الرد
   * نفسه (مش على اسم الموديل): مزودين مختلفين ممكن يكونوا نفس الموديل ورا عنوانين.
   * اللي بيترجع: الفايز، كل اللي وصل لحد لحظة الفوز، الزمن اللي المستخدم استناه، وعدد النداءات اللي
   * اتبعتت. الزمن والعدد بيتقاسوا بالساعة الحقيقية عشان الاختبار يقدر يورّي الفرق مش يقول إنه موجود. */
  function race(items, ask, opts) {
    var list = (items || []).filter(function (x, i, a) { return x && a.indexOf(x) === i; });
    var min = (opts && typeof opts.minAnswer === 'number') ? opts.minAnswer : MIN_ANSWER;
    var t0 = Date.now();
    var usable = function (r) { return !!(r && r.ok && typeof r.text === 'string' && r.text.trim().length >= min); };
    /* لكل مزوّد وحدة إلغاء خاصة بيه. أول ما حد يرد، الباقي بيتلغى فعلًا (مش بس بيتساب):
       الطلب اللي فضل شغال كان بيكمّل على النت وعلى حساب المستخدم بعد ما الرد وصل، وده كان
       بيخلّي «اتنين مع بعض» أغلى من اللازم وممكن يوصّل رد تاني لشاشة محدش مستنيه. */
    var ctls = [];
    return new Promise(function (resolve) {
      var settled = false, pending = list.length, answers = [];
      var done = Object.create(null);
      var abortOthers = function (winnerItem) {
        var aborted = 0;
        ctls.forEach(function (c) {
          if (!c || c.item === winnerItem) { return; }
          try { if (!c.ctl.signal.aborted) { c.ctl.abort(); aborted++; } } catch (e) {}
        });
        return aborted;
      };
      var finish = function (winner, aborted) {
        if (settled) { return; }
        settled = true;
        /* «شغال» يعني طلب لسه ماردّش ومش ملغي — مش معناه «اللي مش فايز». */
        var live = ctls.filter(function (c) { return c && !done[c.item] && !c.ctl.signal.aborted; }).length;
        resolve({ winner: winner, answers: answers, ms: Date.now() - t0, calls: list.length, aborted: aborted || 0, live: live });
      };
      if (!pending) { finish(null, 0); return; }
      list.forEach(function (item) {
        var ctl = null;
        try { ctl = new AbortController(); } catch (e) { ctl = null; }
        var entry = ctl ? { item: item, ctl: ctl } : { item: item, ctl: { signal: { aborted: false }, abort: function () {} } };
        ctls.push(entry);
        var p;
        try { p = Promise.resolve(ask(item, entry.ctl)); } catch (e) { p = Promise.reject(e); }
        p.then(function (r) {
          done[item] = 1;
          answers.push({ item: item, res: r });
          if (settled) { return; }
          if (usable(r)) { finish({ item: item, res: r }, abortOthers(item)); return; }
          if (--pending === 0) { finish(null, 0); }
        }, function (e) {
          done[item] = 1;
          var why = String((e && e.message) || e);
          /* الملغي مش فشل: الخاسر بيتلغى لأنه خسر، ومش بيتحسب في رسالة الفشل. */
          if (e && (e.name === 'AbortError' || why === '__nvAbort')) { return; }
          answers.push({ item: item, res: { ok: false, text: '', err: why } });
          if (settled) { return; }
          if (--pending === 0) { finish(null, 0); }
        });
      });
    });
  }

  /* One execution per request per tool call. */
  var seen = Object.create(null);
  var seenCount = 0;

  function toolOnce(requestId, callKey) {
    var k = String(requestId || '') + '\u0001' + String(callKey || '');
    if (seen[k]) { return false; }
    seen[k] = 1;
    seenCount++;
    /* bounded: a long session must not grow this map forever */
    if (seenCount > 500) { seen = Object.create(null); seenCount = 0; seen[k] = 1; }
    return true;
  }

  /* One execution, two answers. toolOnce() says who won the race; runOnce() is what the other
     caller waits on, so both models of a Group turn see the same tool result instead of the second
     one running the tool again or getting nothing. Keyed like toolOnce, kept for the request, and a
     failure clears the slot so a retry can happen. */
  var running = Object.create(null);
  var runningCount = 0;

  function runOnce(requestId, callKey, fn) {
    var k = String(requestId || '') + '\u0001' + String(callKey || '');
    if (running[k]) { return running[k]; }
    var p;
    try { p = Promise.resolve(fn()); } catch (e) { p = Promise.reject(e); }
    running[k] = p;
    runningCount++;
    if (runningCount > 500) { running = Object.create(null); runningCount = 0; running[k] = p; }
    p.then(null, function () { if (running[k] === p) { delete running[k]; } });
    return p;
  }

  function forget(requestId) {
    var pre = String(requestId || '') + '\u0001';
    Object.keys(seen).forEach(function (k) { if (k.indexOf(pre) === 0) { delete seen[k]; } });
    Object.keys(running).forEach(function (k) { if (k.indexOf(pre) === 0) { delete running[k]; } });
    return true;
  }

  function reset() { seen = Object.create(null); seenCount = 0; running = Object.create(null); runningCount = 0; return true; }

  root.NovaModes = {
    modes: function () { return MODES.slice(); },
    norm: normMode,
    plan: plan,
    race: race,
    parsePin: parsePin,
    pinKey: pinKey,
    pinProviders: function () { return PIN_PROVIDERS.slice(); },
    toolOnce: toolOnce,
    runOnce: runOnce,
    forget: forget,
    reset: reset,
    limits: function () { return { groupMax: GROUP_MAX, minAnswer: MIN_ANSWER }; }
  };
})(typeof window !== 'undefined' ? window : globalThis);
