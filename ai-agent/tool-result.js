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

  var V = 4;

  /* state letters: S succeeded, D dispatched, R drafted, F failed, P needs_permission,
     C needs_confirmation, X refused, U unavailable, T timeout, K cancelled, N unknown */
  var STATE = {
    S: 'succeeded', D: 'dispatched', R: 'drafted', F: 'failed', P: 'needs_permission',
    C: 'needs_confirmation', X: 'refused', U: 'unavailable', T: 'timeout', K: 'cancelled', N: 'unknown',
    /* Never attempted. A repeat in the same task, or a call the guard stopped before it started.
       Not a failure, and not an outcome: nothing happened. */
    Q: 'skipped'
  };

  /* Per tool: state, evidence checker, verdict, what checked it, handle prefix, capability.
     Only what the code can back is claimed; the rest is left to the default. */
  var C = {
    /* ---- v125: أدوات الموديل الجديدة. الخطيرة بتسأل الأول، فالأثر الحقيقي بيحصل على تأكيده. ---- */
    list_apps:         { s: 'S', ck: 'read_back', v: 'self', cb: 'bridge', cap: 'cap.phone' },
    check_engine:      { s: 'S', ck: 'read_back', v: 'self', cb: 'bridge', cap: 'cap.phone' },
    see_toggle:        { s: 'S', ck: 'read_back', v: 'self', cb: 'bridge', cap: 'cap.phone' },
    apply_update:      { s: 'D', h: 'pkg', ck: 'pkg', v: 'unverifiable', cb: 'bridge', cap: 'cap.phone' },
    download_model:    { s: 'D', h: 'installer', ck: 'job', v: 'unverifiable', cb: 'bridge', cap: 'cap.phone' },
    download_library:  { s: 'D', h: 'installer', ck: 'job', v: 'unverifiable', cb: 'bridge', cap: 'cap.phone' },
    self_repair:       { s: 'D', h: 'agent', ck: 'agent_state', v: 'unverifiable', cb: 'bridge', cap: 'cap.phone' },
    /* ---- phone ---- */
    open_app:          { s: 'D', h: 'pkg', ck: 'foreground', v: 'unverifiable', cb: 'bridge', cap: 'cap.phone' },
    /* الاتصال: شاشة الاتصال بتتفتح بالرقم جاهز، والمكالمة نفسها مش بتخرج من هنا — هو اللي يدوس. */
    call_contact:      { s: 'D', h: 'ui', ck: 'none', v: 'unverifiable', cb: 'bridge', cap: 'cap.phone' },
    /* الكاميرا: تطبيق الكاميرا بيتفتح؛ دليل الصورة هو الصورة نفسها، مش النداء. */
    take_photo:        { s: 'D', h: 'ui', ck: 'none', v: 'unverifiable', cb: 'bridge', cap: 'cap.phone' },
    phone_task:        { s: 'D', h: 'agent', ck: 'agent_state', v: 'unverifiable', cb: 'bridge', cap: 'cap.phone' },
    /* الإقران من الشات: بيتغيّر حالة الجهاز، والدليل هو حالة الإقران نفسها (pairStatusJson). */
    connect_phone:     { s: 'D', h: 'agent', ck: 'agent_state', v: 'unverifiable', cb: 'bridge', cap: 'cap.phone' },
    phone_control:     { s: 'D', h: 'agent', ck: 'agent_state', v: 'unverifiable', cb: 'bridge', cap: 'cap.phone' },
    notify:            { s: 'D', h: 'notification', ck: 'none', v: 'unverifiable', cb: 'bridge', cap: 'cap.phone' },
    toast:             { s: 'D', h: 'ui', ck: 'none', v: 'unverifiable', cb: 'bridge', cap: 'cap.phone' },
    speak:             { s: 'D', h: 'ui', ck: 'none', v: 'unverifiable', cb: 'bridge', cap: 'cap.phone' },
    play_music:        { s: 'D', h: 'ui', ck: 'none', v: 'unverifiable', cb: 'bridge', cap: 'cap.phone' },
    stop_music:        { s: 'D', h: 'ui', ck: 'none', v: 'unverifiable', cb: 'bridge', cap: 'cap.phone' },
    set_volume:        { s: 'S', ck: 'read_back', v: 'self', cb: 'bridge', cap: 'cap.phone' },
    /* إعدادات التطبيق من الشات: القيمة بتتقرا تاني بعد الكتابة، والدليل هو المخزَّن نفسه. */
    set_setting:       { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.self' },
    flashlight:        { s: 'S', ck: 'read_back', v: 'self', cb: 'bridge', cap: 'cap.phone' },
    add_place_alert:   { s: 'N', ck: 'none', v: 'unverifiable', cb: 'none', cap: 'cap.phone' },
    /* تعبئة فورم في تطبيق تاني: كل كتابة بموافقة، والنص اللي اتكتب مش بيتقرا تاني للتحقق. */
    fill_form:         { s: 'D', h: 'ui', ck: 'none', v: 'unverifiable', cb: 'bridge', cap: 'cap.phone' },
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
    /* حقيقة بتتكتب في الذاكرة المحلية، وبتتقري من نفس الجسر بعدها. */
    fact_add:          { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.notes' },
    list_notes:        { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.notes' },
    /* قراءة الشاشة: قراءة بحتة، وبس من صفحة التطبيق نفسه. مفيش Accessibility. */
    inspect_screen:    { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.notes' },
    /* بحث في ذاكرة الموبايل: قراءة بحتة، ومفيش أي حاجة بتطلع بره الجهاز. */
    recall:            { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.notes' },
    kb_add:            { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.notes' },
    kb_search:         { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.notes' },
    decision_add:      { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.notes' },
    decision_search:   { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.notes' },
    save_skill:        { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.skills' },
    /* أداة بتتصنع وتتحفظ في نفس الصفحة، وبتتقري من السجل بعدها. مش كتابة بره التطبيق. */
    make_tool:         { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.self' },
    my_tools:          { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.self' },
    study_doc:         { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.books' },
    /* بحث في كتب سلمى: قراءة بحتة من قاعدة على الجهاز. مفيش كتابة ومفيش نت. */
    salma_search:      { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.books' },

    /* ---- files ---- */
    create_file:       { s: 'S', ck: 'file_stat', v: 'self', cb: 'tool', cap: 'cap.files' },
    read_file:         { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.files' },
    /* Storage: the scan is a read; the delete is a write whose effect is checked by the file being gone. */
    nova_storage_scan: { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.files' },
    nova_storage_delete_candidate: { s: 'S', ck: 'file_stat', v: 'self', cb: 'tool', cap: 'cap.files' },
    voice_note:        { s: 'S', ck: 'file_stat', v: 'self', cb: 'tool', cap: 'cap.messaging' },
    backup_data:       { s: 'S', ck: 'file_stat', v: 'self', cb: 'tool', cap: 'cap.backup' },
    restore_data:      { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.backup' },

    /* ---- messaging: a draft, never a send ---- */
    send_whatsapp:     { s: 'R', h: 'outbox', ck: 'row_state', v: 'unverifiable', cb: 'outbox', cap: 'cap.messaging' },
    send_sms:          { s: 'R', h: 'outbox', ck: 'row_state', v: 'unverifiable', cb: 'outbox', cap: 'cap.messaging' },
    send_email:        { s: 'R', h: 'outbox', ck: 'row_state', v: 'unverifiable', cb: 'outbox', cap: 'cap.messaging' },
    /* رسالة بتخرج من الموبايل: مش قابلة للتراجع، ومصدر التحقق هو رد تليجرام نفسه. */
    send_telegram:     { s: 'R', h: 'outbox', ck: 'row_state', v: 'unverifiable', cb: 'outbox', cap: 'cap.messaging' },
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
    day_digest:        { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.self' },
    capabilities:      { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.self' },
    self_check:        { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.self' },
    // selfmap: reading her own map is a read, and it is checked by reading it back.
    selfmap:          { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.self' },
    morning_summary:   { s: 'S', ck: 'read_back', v: 'self', cb: 'tool', cap: 'cap.self' },
    /* No run id comes back from the tool, only a slug, and a slug is not something the build's own
       status can be asked about. Until the answer carries a run id, this makes no promise. */
    build_app:         { s: 'N', ck: 'none', v: 'unverifiable', cb: 'none', cap: 'cap.build' }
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
    phone_task: function (args) { return String((args && (args.id || args.task_id)) || ''); }
  };

  /* One source of truth: the app's own flag, asked through the bridge. The page can only switch the
     contract off (a kill switch), never on. Off-device, with no bridge, the localStorage flag stands
     in for the app's setting so the tests can run. */
  function enabled() {
    try {
      if (typeof window !== 'undefined' && window.NovaContract && typeof window.NovaContract.enabled === 'function') {
        if (window.NovaContract.enabled() !== true) return false;
        return localStorage.getItem('aiContract') !== '0';
      }
      return localStorage.getItem('aiContract') === '1';
    } catch (e) { return false; }
  }

  /* Tools that change something. A sentence from one of these is not evidence that it changed. */
  var WRITES = {
    save_note: 1, fact_add: 1, add_task: 1, complete_task: 1, add_routine: 1, remove_routine: 1,
    cancel_reminder: 1, kb_add: 1, decision_add: 1, save_skill: 1, project_new: 1,
    project_task: 1, project_log: 1, time_log: 1, restore_data: 1, build_app: 1,
    create_file: 1, voice_note: 1, backup_data: 1, health_log: 1, asset_add: 1,
    make_tool: 1, my_tools: 1, nova_storage_delete_candidate: 1
  };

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

  /* What a tool answered, as text. An object used to become "[object Object]" the moment anything
     asked it for a string, which then read as a successful answer from a success-classed tool. */
  function textOf(o) {
    if (o == null) return '';
    if (typeof o !== 'object') return String(o);
    var keys = ['summary', 'message', 'why', 'error', 'reason', 'text', 'detail'];
    for (var i = 0; i < keys.length; i++) {
      var v = o[keys[i]];
      if (typeof v === 'string' && v.length) return v;
    }
    try { return JSON.stringify(o).slice(0, 400); } catch (e) { return ''; }
  }

  function isTypedRefusal(o) {
    if (!o || typeof o !== 'object') return false;
    var st = String(o.state || o.status || '').toLowerCase();
    if (o.refused === true || st === 'refused') return true;
    if (o.ok === false) return /refus|denied|blocked|forbidden|مرفوض|رفض|ممنوع/.test(textOf(o));
    return false;
  }

  function build(name, args, raw, ctx) {
    var cls = classOf(name);
    var obj = (raw && typeof raw === 'object') ? raw : null;
    var text = textOf(raw);
    var now = Date.now();
    var callId = (ctx && ctx.callId) || ('c-' + now + '-' + Math.floor(Math.random() * 1e6));
    var started = (ctx && ctx.startedAt) || now;
    var out = {
      v: V, call_id: callId, capability_id: cls.cap, tool: name,
      state: STATE[cls.s], started_at: started, ended_at: now,
      effect: { summary: String(text == null ? '' : text).slice(0, 400), data: {} },
      evidence: null, pending: null,
      verification: { verdict: cls.v, checker: cls.ck, verifier: verifierFor(name, cls), checked_by: cls.cb },
      error: null, gate: {}, side_effects: []
    };

    /* A path that never reached the tool still produces a record: what happened to the call is a
       fact, even when the fact is that nothing was attempted. */
    if (ctx && ctx.state === 'skipped') {
      out.state = STATE.Q;
      out.effect.summary = String((ctx && ctx.reason) || text || 'not attempted').slice(0, 300);
      out.verification = { verdict: 'unverifiable', checker: 'none', verifier: 'central-verifier', checked_by: 'none' };
      return out;
    }
    if (ctx && ctx.state === 'dry') {
      out.state = STATE.R;
      out.effect.summary = String(text || 'dry run: nothing was written').slice(0, 300);
      out.verification = { verdict: 'unverifiable', checker: 'none', verifier: 'central-verifier', checked_by: 'none' };
      return out;
    }
    if (ctx && ctx.state === 'refused') {
      out.state = STATE.X;
      out.error = { code: String((ctx && ctx.code) || 'gate_refused'), message: text.slice(0, 200), retryable: false };
      out.verification = { verdict: 'unverifiable', checker: 'none', verifier: 'central-verifier', checked_by: 'none' };
      return out;
    }

    if (ctx && ctx.threw) {
      out.state = STATE.F;
      out.error = { code: 'exception', message: String((ctx && ctx.error) || text || '').slice(0, 200), retryable: false };
      out.verification = { verdict: 'unverifiable', checker: 'none', verifier: 'central-verifier', checked_by: 'none' };
      return out;
    }

    /* A typed refusal: the tool answered an object that says it refused. This is the shape that used
       to fall through to the success return, because the object became a string first. */
    if (isTypedRefusal(obj)) {
      out.state = STATE.X;
      out.error = { code: String(obj.code || 'user_refused'), message: text.slice(0, 200), retryable: false };
      out.verification = { verdict: 'unverifiable', checker: 'none', verifier: 'central-verifier', checked_by: 'none' };
      return out;
    }

    /* A typed failure: ok:false and not a refusal. */
    if (obj && obj.ok === false) {
      out.state = STATE.F;
      out.error = { code: String(obj.code || 'failed'), message: text.slice(0, 200), retryable: obj.retryable === true };
      out.verification = { verdict: 'unverifiable', checker: 'none', verifier: 'central-verifier', checked_by: 'none' };
      return out;
    }

    /* The app's own refusal, in the tool's return text. A refusal must never fall through to a
       success return just because the tool answered a sentence instead of throwing. */
    if (/المستخدم رفض|رفضت|مرفوض|مش مسموح|غير مسموح|ممنوع تنفيذ/.test(text)) {
      out.state = STATE.X;
      out.error = { code: 'user_refused', message: text.slice(0, 200), retryable: false };
      out.verification = { verdict: 'unverifiable', checker: 'none', verifier: 'central-verifier', checked_by: 'none' };
      return out;
    }

    /* A missing permission is a blocker, not an outcome. */
    if (/NEED_PERMISSION|محتاج إذن/.test(text)) {
      out.state = STATE.P;
      out.error = { code: 'permission_denied', message: text.slice(0, 200), retryable: true };
      out.verification = { verdict: 'unverifiable', checker: 'none', verifier: 'central-verifier', checked_by: 'none' };
      return out;
    }

    /* The bridge is missing: nothing was attempted. */
    if (text.indexOf('الجسر غير متاح') >= 0) {
      out.state = STATE.U;
      out.error = { code: 'bridge_missing', message: text, retryable: false };
      return out;
    }

    if (out.state === STATE.S) {
      /* A read verifies itself: the value it returned is the effect claimed. A write does not.
         Without a probe behind the claim, the honest state is unknown, not success. */
      /* A read verifies itself: the value it returned IS the effect claimed. A write never does,
         whatever its own prose says about itself. The guard's own read/write classification decides;
         when the caller passes none, a known write is refused anyway. */
      var readish = (ctx && ctx.kind) ? (ctx.kind === 'read') : (cls.ck === 'read_back' && !WRITES[name]);
      if (cls.cb === 'tool' && !readish) {
        out.state = STATE.N;
        out.effect.summary = text.slice(0, 260) +
          ' (no probe can confirm this write, so it is not claimed as done)';
        out.verification = { verdict: 'unverifiable', checker: 'none', verifier: 'central-verifier', checked_by: 'none' };
        return out;
      }
      out.evidence = { kind: cls.ck === 'none' ? 'read_back' : cls.ck, ref: text.slice(0, 120) };
    }

    if (out.state === STATE.D) {
      var ref = '';
      try { ref = handleExtract[name] ? handleExtract[name](args, text) : ''; } catch (e) { ref = ''; }
      if (!ref) {
        /* No handle means no promise to check: the honest answer is UNKNOWN, not dispatched. */
        out.state = STATE.N;
        out.effect.summary = text.slice(0, 300) +
          (text.indexOf('مش تأكيد') >= 0 ? '' : ' (no handle returned, so nothing can check it)');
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
    if (o.state === 'skipped' && o.error && o.error.retryable) return { ok: false, why: 'skipped may not be retryable' };
    if (o.state === 'needs_confirmation' &&
        (!o.verification || o.verification.verdict !== 'unverifiable' || o.verification.checked_by !== 'none')) {
      return { ok: false, why: 'needs_confirmation must be unverifiable/none' };
    }
    return { ok: true, why: '' };
  }

  function result(name, args, raw, ctx) {
    if (!enabled()) return null;
    ctx = ctx || {};
    /* A repeat-skipped call is still a record: it says nothing was attempted, which is a different
       fact from a failure and must not be confused with one. */
    if (ctx.skipped) ctx = Object.assign({}, ctx, { state: 'skipped' });
    return build(name, args, raw, ctx);
  }

  var api = { VERSION: V, STATE: STATE, CLASSES: C, enabled: enabled, classOf: classOf, result: result, validate: validate };
  if (typeof window !== 'undefined') { window.NVContract = api; }
  if (typeof module !== 'undefined' && module.exports) { module.exports = api; }
})();
