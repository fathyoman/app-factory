/* Model modes: Single, Auto, Group — and the rule that a phone tool runs once per request.
 *
 * Single: the chosen provider only. If it fails, it says so. No silent switching, because a silent
 *         switch is how a user ends up reading a different model's answer and never knowing.
 * Auto:   the chosen provider first, then the others in order (this is what buildOrder already
 *         does). One answer, from whichever provider got there.
 * Group:  two different providers answer the same question in parallel. Fixed rules pick between
 *         them: a failed or empty answer is discarded, and among the rest the longer one wins,
 *         ties going to the provider that came first. Two names can be the same model behind
 *         different endpoints, which is why the choice is made on the answer and not on the name.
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

  /* Pick one answer from what came back. Fixed rules, no scoring model. */
  function choose(results) {
    var ok = (results || []).filter(function (r) {
      return r && r.ok && typeof r.text === 'string' && r.text.trim().length >= MIN_ANSWER;
    });
    if (!ok.length) { return { pick: null, reason: 'none' }; }
    if (ok.length === 1) { return { pick: ok[0], reason: 'one' }; }
    var best = ok[0];
    for (var i = 1; i < ok.length; i++) {
      if (ok[i].text.trim().length > best.text.trim().length) { best = ok[i]; }
    }
    var tie = ok.filter(function (r) { return r.text.trim().length === best.text.trim().length; });
    if (tie.length > 1) { return { pick: ok[0], reason: 'tie-first' }; }
    return { pick: best, reason: 'longest' };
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
    choose: choose,
    toolOnce: toolOnce,
    runOnce: runOnce,
    forget: forget,
    reset: reset,
    limits: function () { return { groupMax: GROUP_MAX, minAnswer: MIN_ANSWER }; }
  };
})(typeof window !== 'undefined' ? window : globalThis);
