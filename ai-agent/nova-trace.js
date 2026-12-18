/* One trace per request: from the microphone to the last letter of the spoken reply.
 *
 * The app already knows each stage separately (the mic, the model pick, the tool call, the voice
 * tail counter). Kept apart they answer "did it work?" and leave "where did it go wrong?" to
 * guesswork. A trace puts them on one id so a single line can say: heard at 0ms, model picked at
 * 12ms, first word at 900ms, answered at 2100ms, spoken 4.2 of 4.2s.
 *
 * Rules this file exists to enforce:
 *   1. No chat text, no audio, no keys. A trace holds names, times, counts and short reasons. The
 *      diagnostic log is a local file on his phone; it must never become a copy of his messages.
 *   2. Bounded: the last TRACE_MAX traces, each with at most STAGE_MAX stages. Old ones fall off.
 *   3. One request, one id. A stage that arrives without a trace is dropped, not invented.
 *   4. Times are milliseconds from the request start, measured on one clock.
 */
(function (root) {
  'use strict';

  var TRACE_MAX = 40;
  var STAGE_MAX = 24;
  var REASON_MAX = 120;

  var traces = [];
  var seq = 0;
  var current = null;
  var clock = function () { return Date.now(); };

  function setClock(fn) { if (typeof fn === 'function') { clock = fn; } }

  function now() {
    try { return Number(clock()) || 0; } catch (e) { return 0; }
  }

  function clean(v) {
    var s = String(v == null ? '' : v);
    /* A reason is a label, not a message: cut it and drop anything that looks like a key or a URL. */
    s = s.replace(/https?:\/\/\S+/g, '[url]').replace(/\b[A-Za-z0-9_-]{24,}\b/g, '[key]');
    return s.length > REASON_MAX ? s.slice(0, REASON_MAX) + '…' : s;
  }

  /* Start a trace. kind is 'voice' | 'typed' | 'tool' | 'system'. */
  function start(kind, meta) {
    var t = {
      id: 't' + (++seq),
      kind: clean(kind || 'request'),
      at: now(),
      t0: now(),
      stages: [],
      done: false,
      outcome: ''
    };
    if (meta && typeof meta === 'object') {
      Object.keys(meta).forEach(function (k) {
        if (k === 'id' || k === 'stages') { return; }
        t[k] = clean(meta[k]);
      });
    }
    traces.push(t);
    while (traces.length > TRACE_MAX) { traces.shift(); }
    current = t;
    return t;
  }

  function mark(t, name, extra) {
    if (!t || t.done) { return false; }
    if (t.stages.length >= STAGE_MAX) { return false; }
    var st = { name: clean(name), ms: Math.max(0, now() - t.t0) };
    if (extra && typeof extra === 'object') {
      Object.keys(extra).forEach(function (k) {
        var v = extra[k];
        if (typeof v === 'number' && isFinite(v)) { st[k] = v; }
        else if (typeof v === 'boolean') { st[k] = v; }
        else { st[k] = clean(v); }
      });
    }
    t.stages.push(st);
    return true;
  }

  /* The voice tail counter lands here, so "the reply was cut" is a stage of the same trace and not
     a number in another panel. */
  function tail(t, played, total) {
    played = Number(played) || 0;
    total = Number(total) || 0;
    if (total <= 0) { return false; }
    var short = total - played > 0.15;
    return mark(t, 'spoken', { played: Math.round(played * 1000), total: Math.round(total * 1000), cut: short });
  }

  function end(t, outcome, extra) {
    if (!t || t.done) { return false; }
    t.done = true;
    t.outcome = clean(outcome || 'done');
    t.totalMs = Math.max(0, now() - t.t0);
    if (extra && typeof extra === 'object') {
      Object.keys(extra).forEach(function (k) { t[k] = clean(extra[k]); });
    }
    if (current === t) { current = null; }
    return true;
  }

  /* One line a person can read. Arabic, because that is who reads it. */
  function line(t) {
    if (!t) { return ''; }
    var parts = [];
    for (var i = 0; i < t.stages.length; i++) {
      var s = t.stages[i];
      var bit = s.name + ' ' + s.ms + 'ms';
      if (typeof s.cut === 'boolean') { bit += s.cut ? ' (اتقطع)' : ' (كامل)'; }
      parts.push(bit);
    }
    var head = t.id + ' ' + t.kind + (t.outcome ? (' → ' + t.outcome) : '');
    var body = parts.join(' ← ');
    return head + (body ? (': ' + body) : '') + (t.done ? (' | ' + t.totalMs + 'ms') : '');
  }

  function list(n) {
    var out = traces.slice();
    if (n > 0) { out = out.slice(-n); }
    return out;
  }

  /* Export for a bug report: the lines only. Nothing else lives here, so there is nothing to redact
     beyond what clean() already removed. */
  function dump(n) {
    return list(n).map(line).join('\n');
  }

  function clear() { traces = []; current = null; return true; }

  root.NovaTrace = {
    start: start,
    mark: mark,
    tail: tail,
    end: end,
    line: line,
    list: list,
    dump: dump,
    clear: clear,
    current: function () { return current; },
    setClock: setClock,
    limits: function () { return { traces: TRACE_MAX, stages: STAGE_MAX, reason: REASON_MAX }; }
  };
})(typeof window !== 'undefined' ? window : globalThis);
