/* Structured trace for NovaCore stages.
   Records carry no message text, no model output, no tokens and no personal data:
   only the module, the operation id, the stage, a duration, a result code, an error class
   and the recovery action. No IO, no storage. */
(function (root) {
  'use strict';

  var RESULTS = ['ok', 'skipped', 'failed'];
  var seq = 0;

  function clamp(value, max) {
    var s = String(value == null ? '' : value);
    return s.length > max ? s.slice(0, max) : s;
  }

  function create(nowMs) {
    seq += 1;
    var op = 'op-' + seq;
    var startedAt = typeof nowMs === 'number' && isFinite(nowMs) ? nowMs : Date.now();
    var records = [];
    return Object.freeze({
      op: op,
      startedAt: startedAt,
      record: function (entry) {
        var e = entry || {};
        var at = typeof e.at === 'number' && e.at >= 0 ? e.at : 0;
        var rec = Object.freeze({
          ts: new Date(startedAt + at).toISOString(),
          module: clamp(e.module || 'nova-core', 40),
          op: op,
          stage: clamp(e.stage || 'unknown', 40),
          duration_ms: Math.round(at * 100) / 100,
          result: RESULTS.indexOf(e.result) >= 0 ? e.result : 'ok',
          error_class: e.error_class ? clamp(e.error_class, 40) : null,
          recovery: e.recovery ? clamp(e.recovery, 120) : null
        });
        records.push(rec);
        return rec;
      },
      records: function () { return Object.freeze(records.slice()); }
    });
  }

  root.NovaTrace = Object.freeze({ create: create, RESULTS: Object.freeze(RESULTS.slice()) });
})(typeof globalThis !== 'undefined' ? globalThis : this);
