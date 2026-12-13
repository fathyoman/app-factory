/* Tool result contract v3, page side.
 *
 * One object for every tool, built from what the tool already returns. Nothing here changes a tool:
 * this reads the return value and says what it is evidence of.
 *
 * The three rules, from the review:
 *   SUCCESS requires evidence of the exact effect claimed.
 *   DISPATCHED requires evidence of the handoff itself.
 *   A callback or a JSON shape proves neither.
 *
 * So: a tool earns "succeeded" by being listed below with an evidence kind, never by returning a
 * non-empty string. A tool that is not listed and is not a read returns UNKNOWN, which is the honest
 * answer and the to-do list for the migration.
 *
 * Off by default: NVContract.enabled() reads localStorage['aiContract']. When it is off, result()
 * returns null and runTool behaves exactly as it does today.
 */
(function () {
  'use strict';

  var V = 3;

  /* state letters: S succeeded, D dispatched, R drafted, F failed, P needs_permission,
     C needs_confirmation, X refused, U unavailable, T timeout, K cancelled, N unknown */
  var STATE = {
    S: 'succeeded', D: 'dispatched', R: 'drafted', F: 'failed', P: 'needs_permission',
    C: 'needs_confirmation', X: 'refused', U: 'unavailable', T: 'timeout', K: 'cancelled', N: 'unknown'
  };

  /* Per tool: state, evidence checker, verdict, what checked it, handle prefix, capability.
     Only what the code can back is claimed; the rest is left to the default. */
  var C = {
    /* ---- phone ---- */
    open_app:          { s: 'D', h: 'pkg', ck: 'foreground', v: 'unverifiable', cb: 'bridge', cap: 'cap.phone' },
    phone_task:        { s: 'D', h: 'agent', ck: 'agent_state', v: 'unverifiable', cb: 'bridge', cap: 'cap.phone' },
    notify:            { s: 'D', h: 'notification', ck: 'none', v: 'unverifiable', cb: 'bridge', cap: 'cap.phone' },
    toast:             { s: 'D', h: 'ui', ck: 'none', v: 'unverifiable', cb: 'bridge', cap: 'cap.phone' },
    speak:             { s: 'D', h: 'ui', ck: 'none', v: 'unverifiable', cb: 'bridge', cap: 'cap.phone' },
    play_music:        { s: 'D', h: 'ui', ck: 'none', v: 'unverifiable', cb: 'bridge', cap: 'cap.phone' },
    stop_music:        { s: 'D', h: 'ui', ck: 'none', v: 'unverifiable', cb: 'bridge', cap: 'cap.phone' },
    set_volume:        { s: 'S', ck: 'read_back', v: 'self', cb: 'bridge', cap: 'cap.phone' },
    flashlight:        { s: 'S', ck: 'read_back', v: 'self', cb: 'bridge', cap: 'cap.phone' },
    add_place_alert:   { s: 'N', ck: 'none', v: 'unverifiable', cb: 'none', cap: 'cap.phone' },
    device_info:       { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.phone' },
    now:               { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.phone' },
    net_check:         { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.phone' },

    /* ---- reminders and tasks ---- */
    schedule_reminder: { s: 'D', h: 'reminder', ck: 'alarm_armed', v: 'unverifiable', cb: 'bridge', cap: 'cap.reminders' },
    cancel_reminder:   { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.reminders' },
    list_reminders:    { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.reminders' },
    add_task:          { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.reminders' },
    list_tasks:        { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.reminders' },
    complete_task:     { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.reminders' },
    add_routine:       { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.routines' },
    list_routines:     { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.routines' },
    remove_routine:    { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.routines' },

    /* ---- notes, knowledge, decisions ---- */
    save_note:         { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.notes' },
    list_notes:        { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.notes' },
    kb_add:            { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.notes' },
    kb_search:         { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.notes' },
    decision_add:      { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.notes' },
    decision_search:   { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.notes' },
    save_skill:        { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.skills' },
    study_doc:         { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.books' },

    /* ---- files ---- */
    create_file:       { s: 'S', ck: 'file_stat', v: 'self', cb: 'tool', cap: 'cap.files' },
    read_file:         { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.files' },
    voice_note:        { s: 'S', ck: 'file_stat', v: 'self', cb: 'tool', cap: 'cap.messaging' },
    backup_data:       { s: 'S', ck: 'file_stat', v: 'self', cb: 'tool', cap: 'cap.backup' },
    restore_data:      { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.backup' },

    /* ---- messaging: a draft, never a send ---- */
    send_whatsapp:     { s: 'R', h: 'outbox', ck: 'row_state', v: 'unverifiable', cb: 'outbox', cap: 'cap.messaging' },
    send_sms:          { s: 'R', h: 'outbox', ck: 'row_state', v: 'unverifiable', cb: 'outbox', cap: 'cap.messaging' },
    send_email:        { s: 'R', h: 'outbox', ck: 'row_state', v: 'unverifiable', cb: 'outbox', cap: 'cap.messaging' },
    share_text:        { s: 'D', h: 'ui', ck: 'none', v: 'unverifiable', cb: 'bridge', cap: 'cap.messaging' },
    copy_text:         { s: 'D', h: 'ui', ck: 'none', v: 'unverifiable', cb: 'bridge', cap: 'cap.messaging' },
    open_link:         { s: 'D', h: 'ui', ck: 'none', v: 'unverifiable', cb: 'bridge', cap: 'cap.messaging' },
    /* Blocked by Play policy (reading another app's notifications), so it cannot run at all. */
    whatsapp_summary:  { s: 'U', ck: 'none', v: 'unverifiable', cb: 'none', cap: 'cap.messaging' },

    /* ---- internet ---- */
    search_web:        { s: 'S', ck: 'http_status', v: 'self', cb: 'tool', cap: 'cap.net' },
    open_url:          { s: 'S', ck: 'http_status', v: 'self', cb: 'tool', cap: 'cap.net' },
    research:          { s: 'S', ck: 'http_status', v: 'self', cb: 'tool', cap: 'cap.net' },
    link_check:        { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.net' },

    /* ---- work ---- */
    project_new:       { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.work' },
    project_task:      { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.work' },
    project_status:    { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.work' },
    project_log:       { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.work' },
    time_log:          { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.work' },
    time_report:       { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.work' },
    weekly_report:     { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.work' },

    /* ---- review, worship, health, maths, security ---- */
    card_add:          { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.review' },
    card_next:         { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.review' },
    tasbeeh:           { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.worship' },
    wird_log:          { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.worship' },
    hifz_log:          { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.worship' },
    muhasaba:          { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.worship' },
    adhan:             { s: 'S', ck: 'http_status', v: 'self', cb: 'tool', cap: 'cap.worship' },
    health_log:        { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.health' },
    asset_add:         { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.health' },
    asset_list:        { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.health' },
    lab_log:           { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.health' },
    calc:              { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.math' },
    stats_summary:     { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.math' },
    monte_carlo:       { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.math' },
    decision_matrix:   { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.math' },
    compare_text:      { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.math' },
    redact_text:       { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.security' },
    secret_scan:       { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.security' },

    /* ---- capabilities, self, build ---- */
    capabilities:      { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.self' },
    self_check:        { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.self' },
    morning_summary:   { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.self' },
    build_app:         { s: 'D', h: 'run', ck: 'build_status', v: 'unverifiable', cb: 'bridge', cap: 'cap.build' }
  };

  var handleExtract = {
    open_app: function (args, raw) {
      var p = String((args && (args.package_name || args.app)) || '');
      if (/^[a-z][a-z0-9_]*(\.[a-z0-9_]+)+$/.test(p)) return p;
      var m = /\(([a-z][a-z0-9_]*(?:\.[a-z0-9_]+)+)\)/.exec(String(raw || ''));
      return m ? m[1] : '';
    },
    schedule_reminder: function (args, raw) {
      var m = /رقمه\s+(\d+)/.exec(String(raw || ''));
      return m ? m[1] : '';
    },
    build_app: function (args) { return String((args && args.slug) || ''); },
    phone_task: function (args) { return String((args && (args.id || args.task_id)) || ''); }
  };

  function enabled() {
    try { return localStorage.getItem('aiContract') === '1'; } catch (e) { return false; }
  }

  function classOf(name) {
    var c = C[name];
    if (c) return c;
    /* Unlisted reads are still reads: the returned value is the effect claimed. Unlisted writes are
       not: they get UNKNOWN, which is the migration list. */
    var kind = '';
    try { kind = (typeof gateKind === 'function') ? gateKind(name) : ''; } catch (e) { kind = ''; }
    if (kind === 'read') return { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.self' };
    return { s: 'N', ck: 'none', v: 'unverifiable', cb: 'none', cap: 'cap.self' };
  }

  function verifierFor(name, cls) { return cls.cb === 'tool' ? ('tool:' + name) : 'central-verifier'; }

  function build(name, args, raw, ctx) {
    var cls = classOf(name);
    var now = Date.now();
    var callId = (ctx && ctx.callId) || ('c-' + now + '-' + Math.floor(Math.random() * 1e6));
    var started = (ctx && ctx.startedAt) || now;
    var out = {
      v: V, call_id: callId, capability_id: cls.cap, tool: name,
      state: STATE[cls.s], started_at: started, ended_at: now,
      effect: { summary: String(raw == null ? '' : raw).slice(0, 400), data: {} },
      evidence: null, pending: null,
      verification: { verdict: cls.v, checker: cls.ck, verifier: verifierFor(name, cls), checked_by: cls.cb },
      error: null, gate: {}, side_effects: []
    };

    if (ctx && ctx.threw) {
      out.state = STATE.F;
      out.error = { code: 'exception', message: String((ctx && ctx.error) || raw || '').slice(0, 200), retryable: false };
      out.verification = { verdict: 'unverifiable', checker: 'none', verifier: 'central-verifier', checked_by: 'none' };
      return out;
    }

    /* A missing permission is a blocker, not an outcome. */
    if (/NEED_PERMISSION|محتاج إذن/.test(String(raw || ''))) {
      out.state = STATE.P;
      out.error = { code: 'permission_denied', message: String(raw || '').slice(0, 200), retryable: true };
      out.verification = { verdict: 'unverifiable', checker: 'none', verifier: 'central-verifier', checked_by: 'none' };
      return out;
    }

    /* The bridge is missing: nothing was attempted. */
    if (String(raw || '').indexOf('الجسر غير متاح') >= 0) {
      out.state = STATE.U;
      out.error = { code: 'bridge_missing', message: String(raw || ''), retryable: false };
      return out;
    }

    if (out.state === STATE.S) {
      out.evidence = { kind: cls.ck === 'none' ? 'read_back' : cls.ck, ref: String(raw || '').slice(0, 120) };
    }

    if (out.state === STATE.D) {
      var ref = '';
      try { ref = handleExtract[name] ? handleExtract[name](args, raw) : ''; } catch (e) { ref = ''; }
      if (!ref) {
        /* No handle means no promise to check: the honest answer is UNKNOWN, not dispatched. */
        out.state = STATE.N;
        out.effect.summary = String(raw || '').slice(0, 300) +
          (String(raw || '').indexOf('مش تأكيد') >= 0 ? '' : ' (no handle returned, so nothing can check it)');
        return out;
      }
      out.pending = { handle: cls.h + ':' + ref, deadline_at: 0, deadline_owner: 'verifier' };
      out.evidence = { kind: 'dispatch', ref: cls.h + ':' + ref };
    }

    return out;
  }

  /* The contract's own validity rules, mirrored so the page can refuse to send a bad result. */
  function validate(o) {
    if (!o || typeof o !== 'object') return { ok: false, why: 'not an object' };
    if (o.v !== V) return { ok: false, why: 'version' };
    if (!o.call_id || !o.tool) return { ok: false, why: 'identity' };
    if (o.state === 'succeeded' && !o.evidence) return { ok: false, why: 'succeeded without evidence' };
    if (o.state === 'dispatched') {
      if (!o.pending || !o.pending.handle) return { ok: false, why: 'dispatched without a handle' };
      if (!o.evidence) return { ok: false, why: 'dispatched without evidence' };
    }
    if (o.state === 'failed' && !o.error) return { ok: false, why: 'failed without an error' };
    if (o.state === 'refused' && o.error && o.error.retryable) return { ok: false, why: 'refused may not be retryable' };
    if (o.state === 'needs_confirmation' &&
        (!o.verification || o.verification.verdict !== 'unverifiable' || o.verification.checked_by !== 'none')) {
      return { ok: false, why: 'needs_confirmation must be unverifiable/none' };
    }
    return { ok: true, why: '' };
  }

  function result(name, args, raw, ctx) {
    if (!enabled()) return null;
    ctx = ctx || {};
    /* A repeat-skipped or dry-run call is not a result: the tool did not run. */
    if (ctx.skipped) return null;
    return build(name, args, raw, ctx);
  }

  var api = { VERSION: V, STATE: STATE, CLASSES: C, enabled: enabled, classOf: classOf, result: result, validate: validate };
  if (typeof window !== 'undefined') { window.NVContract = api; }
  if (typeof module !== 'undefined' && module.exports) { module.exports = api; }
})();
