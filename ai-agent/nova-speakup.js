/* Speaking first, at a moment that means something.
 *
 * Not notifications: one sentence, once, when a thing he asked for is about to be missed or has just
 * come due. The decision is pure so it can be tested: given the candidates, what was already said and
 * the time, either one line comes out or nothing does. Quiet hours and a cooldown are rules here, not
 * hopes, and an item is never announced twice.
 */
(function (root) {
  'use strict';

  var QUIET_FROM = 23;      // 23:00 local
  var QUIET_TO = 7;         // 07:00 local
  var SOON_MS = 30 * 60 * 1000;
  var COOLDOWN_MS = 20 * 60 * 1000;
  var SAID_MAX = 40;

  function hour(now) { return new Date(Number(now) || Date.now()).getHours(); }

  function quiet(now) {
    var h = hour(now);
    return h >= QUIET_FROM || h < QUIET_TO;
  }

  /* The line for one item, in his language, with the fact it is built from. */
  function lineFor(item, now) {
    var due = Number(item.dueAt) || 0;
    var text = String(item.text || '').trim();
    if (!text) { return ''; }
    if (!due) { return 'فاكر إنك قلت: ' + text; }
    var mins = Math.round((due - now) / 60000);
    if (mins < -1) { return 'فات معاد: ' + text; }
    if (mins <= 1) { return 'دلوقتي معاد: ' + text; }
    return 'بعد ' + mins + ' دقيقة: ' + text;
  }

  /* One line to say now, or null. */
  function pick(items, state, now) {
    now = Number(now) || Date.now();
    state = state || {};
    if (quiet(now)) { return null; }
    var lastAt = Number(state.lastAt) || 0;
    if (lastAt && now - lastAt < COOLDOWN_MS) { return null; }
    var said = state.said || {};
    var best = null, bestKey = null;
    (items || []).forEach(function (it) {
      if (!it || !it.id || said[it.id]) { return; }
      var due = Number(it.dueAt) || 0;
      if (!due) { return; }
      if (due - now > SOON_MS) { return; }
      var overdue = due < now - 60000;
      var key = (overdue ? 0 : 1) * 1e15 + due;
      if (bestKey === null || key < bestKey) { bestKey = key; best = it; }
    });
    if (!best) { return null; }
    var line = lineFor(best, now);
    if (!line) { return null; }
    return { id: best.id, line: line, why: (Number(best.dueAt) < now ? 'overdue' : 'due soon') };
  }

  /* The new state after saying [item]: when, and what has been said, bounded. */
  function mark(state, item, now) {
    now = Number(now) || Date.now();
    state = state || {};
    var said = {};
    Object.keys(state.said || {}).forEach(function (k) { said[k] = state.said[k]; });
    if (item && item.id) { said[item.id] = now; }
    var keys = Object.keys(said);
    if (keys.length > SAID_MAX) {
      keys.sort(function (a, b) { return said[a] - said[b]; });
      keys.slice(0, keys.length - SAID_MAX).forEach(function (k) { delete said[k]; });
    }
    return { lastAt: now, said: said };
  }

  root.NovaSpeakUp = {
    pick: pick, mark: mark, quiet: quiet, lineFor: lineFor,
    limits: function () { return { soonMs: SOON_MS, cooldownMs: COOLDOWN_MS, quietFrom: QUIET_FROM, quietTo: QUIET_TO }; }
  };
})(typeof window !== 'undefined' ? window : globalThis);
