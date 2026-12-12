/* Nova local planner: the morning summary text, the routine check and the resume plan,
 * all decided on the phone with no network and no model.
 *
 * Why this file exists: the morning summary and the daily routines used to depend on a
 * provider call. Opened offline, the routine was skipped and the summary was an error.
 * The three things in here are pure functions over data the page already stores locally
 * (tasks, reminders, routines, notes), so they give the same answer on a plane as on wifi.
 *
 * Rules this file enforces:
 *   1. No network, no model, no timers. Everything is computed from the arguments.
 *   2. A routine runs by itself only when every one of its steps is a local read.
 *      Anything that leaves the phone, or needs the model, is handed to the user.
 *   3. A resume re-reads local state only. It never re-runs a write, a send, or UI control.
 *   4. Nothing is invented: a fact that is not in the arguments is not in the text.
 */
(function (root) {
  'use strict';

  var WEEK = ['الأحد', 'الاثنين', 'الثلاثاء', 'الأربعاء', 'الخميس', 'الجمعة', 'السبت'];
  var MONTH = ['يناير', 'فبراير', 'مارس', 'أبريل', 'مايو', 'يونيو', 'يوليو', 'أغسطس', 'سبتمبر', 'أكتوبر', 'نوفمبر', 'ديسمبر'];

  var STALE_ROUTINE_MIN = 360;          // a routine more than 6h late is not replayed
  var LATE_ROUTINE_MIN = 120;           // 2h late: say it is late, still run it
  var CP_TTL_MS = 24 * 3600 * 1000;     // a checkpoint older than a day is not offered
  var CP_MAX_STEPS = 20;
  var SPEECH_MAX = 600;
  var NOTIFY_MAX = 160;

  /* The only tools a resume may run on its own: local storage reads, no network, no writes. */
  var LOCAL_READ = { list_tasks: 1, list_reminders: 1, list_routines: 1, list_notes: 1, now: 1 };

  function pad2(n) { return (n < 10 ? '0' : '') + n; }
  function asDate(v) { return v instanceof Date ? v : new Date(Number(v) || 0); }
  function dateKey(v) {
    var d = asDate(v);
    return d.getFullYear() + '-' + pad2(d.getMonth() + 1) + '-' + pad2(d.getDate());
  }
  function minutesOfDay(v) { var d = asDate(v); return d.getHours() * 60 + d.getMinutes(); }
  function clock(m) { return pad2(Math.floor(m / 60)) + ':' + pad2(m % 60); }
  function parseHM(s) {
    var m = /^(\d{1,2}):(\d{2})$/.exec(String(s == null ? '' : s).trim());
    if (!m) { return null; }
    var h = Number(m[1]), mi = Number(m[2]);
    if (h > 23 || mi > 59) { return null; }
    return h * 60 + mi;
  }
  function dateLine(v) {
    var d = asDate(v);
    return WEEK[d.getDay()] + ' ' + d.getDate() + ' ' + MONTH[d.getMonth()] + ' ' + d.getFullYear();
  }
  function greeting(v) {
    var h = asDate(v).getHours();
    return (h >= 4 && h < 12) ? 'صباح الخير' : 'مساء الخير';
  }
  function trimTo(s, n) {
    s = String(s == null ? '' : s);
    return s.length > n ? s.slice(0, n - 1) + '…' : s;
  }
  function count(n, one, two, many) {
    if (n === 0) { return 'مفيش ' + many; }
    if (n === 1) { return one; }
    if (n === 2) { return two; }
    return n + ' ' + many;
  }
  function clean(s) { return String(s == null ? '' : s).replace(/\s+/g, ' ').trim(); }

  /* ---- the morning summary text ---- */
  function brief(input) {
    var o = input || {};
    var now = asDate(o.now || Date.now());
    var today = dateKey(now);
    var tasks = (o.tasks || []).filter(function (t) { return t && !t.done && clean(t.title || t.text); });
    var reminders = (o.reminders || []).filter(function (r) { return r && r.at; });
    var todays = reminders.filter(function (r) { return dateKey(new Date(r.at)) === today; })
      .sort(function (a, b) { return a.at - b.at; });
    var due = dueRoutines(o.routines || [], now);
    var open = due.filter(function (r) { return !r.stale; });

    var parts = [greeting(now) + '، النهارده ' + dateLine(now) + '.'];

    if (tasks.length) {
      var top = tasks.slice(0, 3).map(function (t) { return clean(t.title || t.text); });
      var line = 'عندك ' + (tasks.length === 1 ? 'مهمة واحدة مفتوحة' : (tasks.length === 2 ? 'مهمتين مفتوحتين' : tasks.length + ' مهام مفتوحة')) + ': ' + top.join('، ') + '.';
      var overdue = tasks.filter(function (t) {
        var at = t.due ? new Date(t.due).getTime() : NaN;
        return isFinite(at) && at < now.getTime();
      }).length;
      if (overdue) { line += ' منهم ' + count(overdue, 'واحدة متأخرة', 'اتنين متأخرين', 'متأخرين') + '.'; }
      parts.push(line);
    } else {
      parts.push('مفيش مهام مفتوحة.');
    }

    if (todays.length) {
      parts.push('تذكيرات النهارده: ' + todays.slice(0, 3).map(function (r) {
        return clock(minutesOfDay(new Date(r.at))) + ' ' + clean(r.title || r.body);
      }).join('، ') + '.');
    } else {
      parts.push('مفيش تذكيرات النهارده.');
    }

    if (open.length) {
      parts.push('روتين مستني النهارده: ' + open.slice(0, 2).map(function (r) {
        return r.time + ' ' + clean(r.prompt);
      }).join('، ') + '.');
    }

    if (o.weather) {
      parts.push('الطقس: ' + clean(o.weather).replace(/\.+$/, '') + '.');
    } else if (o.includeWeather) {
      parts.push('الطقس مش متاح من غير نت.');
    }

    var speech = trimTo(parts.join(' '), SPEECH_MAX);
    var notify = tasks.length
      ? greeting(now) + '، عندك ' + count(tasks.length, 'مهمة واحدة', 'مهمتين', 'مهام') +
        ' و' + count(todays.length, 'تذكير واحد', 'تذكيرين', 'تذكيرات') + ' النهارده.' +
        ' أولها: ' + clean(tasks[0].title || tasks[0].text) + '.'
      : greeting(now) + '، مفيش مهام مفتوحة النهارده.' +
        (todays.length ? ' عندك ' + count(todays.length, 'تذكير واحد', 'تذكيرين', 'تذكيرات') + '.' : '');
    notify = trimTo(notify, NOTIFY_MAX);

    return {
      key: today,
      speech: speech,
      notify: notify,
      counts: { tasks: tasks.length, reminders: todays.length, routines: open.length }
    };
  }

  /* ---- routines: which ones are due, and can they run without the user ---- */
  function dueRoutines(routines, now) {
    now = asDate(now);
    var today = dateKey(now), cur = minutesOfDay(now), out = [];
    (routines || []).forEach(function (r, i) {
      if (!r) { return; }
      var m = parseHM(r.time);
      if (m === null) { return; }
      if (r.done === today) { return; }
      if (cur < m) { return; }
      out.push({
        index: i,
        time: clock(m),
        prompt: clean(r.prompt),
        late: (cur - m) >= LATE_ROUTINE_MIN,
        stale: (cur - m) >= STALE_ROUTINE_MIN
      });
    });
    return out.sort(function (a, b) { return parseHM(a.time) - parseHM(b.time); });
  }

  /* Anything that leaves the phone, or could delete something, never runs on its own. */
  var NEEDS_PERMISSION = /(ابعت|أبعت|رسالة|رسايل|واتس|كلم|اتصل|امسح|احذف|أمسح|اشتري|اشتر|حوّل|حول|نزّل|ثبّت|شارك|انشر|افتح تطبيق)/;

  function routinePlan(prompt) {
    var p = clean(prompt);
    if (!p) { return { auto: false, steps: [], why: 'الروتين فاضي' }; }
    if (NEEDS_PERMISSION.test(p)) {
      return { auto: false, steps: [{ tool: 'model', kind: 'needs-approval' }], why: 'فيه خطوة محتاجة إذنك أو خارجة من الموبايل' };
    }
    var steps = [];
    if (/ملخص\s*الصبح|ملخص الصبح/.test(p)) { steps.push({ tool: 'morning_summary', kind: 'local' }); }
    if (/مهام|المهام/.test(p)) { steps.push({ tool: 'list_tasks', kind: 'local' }); }
    if (/تذكير|التذكيرات/.test(p)) { steps.push({ tool: 'list_reminders', kind: 'local' }); }
    if (/روتين/.test(p)) { steps.push({ tool: 'list_routines', kind: 'local' }); }
    if (/ملاحظات|الملاحظات/.test(p)) { steps.push({ tool: 'list_notes', kind: 'local' }); }
    if (/الساعة|الوقت/.test(p)) { steps.push({ tool: 'now', kind: 'local' }); }
    if (!steps.length) {
      return { auto: false, steps: [{ tool: 'model', kind: 'needs-model' }], why: 'مفيش خطوة محلية معروفة في الروتين' };
    }
    var seen = {};
    steps = steps.filter(function (s) {
      if (seen[s.tool]) { return false; }
      seen[s.tool] = 1;
      return true;
    });
    return { auto: true, steps: steps, why: '' };
  }

  /* ---- resume after the app was closed mid-task ---- */
  function checkpoint(prev, event, now, request) {
    now = Number(now) || Date.now();
    var req = clean(request).slice(0, 200);
    var cp = (prev && prev.at && (now - prev.at) < CP_TTL_MS && prev.request === req) ? prev : null;
    if (!cp) { cp = { at: now, request: req, steps: [] }; }
    var ev = event || {};
    if (ev.name) {
      cp.steps.push({ name: String(ev.name), kind: String(ev.kind || ''), ok: ev.ok !== false, at: now });
      if (cp.steps.length > CP_MAX_STEPS) { cp.steps = cp.steps.slice(-CP_MAX_STEPS); }
    }
    cp.at = now;
    return cp;
  }

  function resumePlan(cp, now) {
    now = Number(now) || Date.now();
    if (!cp || !cp.steps || !cp.steps.length || !cp.at) { return null; }
    if ((now - cp.at) > CP_TTL_MS) { return null; }
    var safe = [], blocked = [], failed = [];
    cp.steps.forEach(function (s) {
      if (!s || !s.name) { return; }
      if (s.ok === false) { if (failed.indexOf(s.name) < 0) { failed.push(s.name); } return; }
      if (s.kind === 'read' && LOCAL_READ[s.name]) {
        if (safe.indexOf(s.name) < 0) { safe.push(s.name); }
        return;
      }
      if (blocked.indexOf(s.name) < 0) { blocked.push(s.name); }
    });
    if (!safe.length && !blocked.length && !failed.length) { return null; }
    var t = 'آخر مهمة وقفت قبل ما التطبيق يتقفل: ' + trimTo(cp.request || 'من غير نص', 120) + '.';
    if (safe.length) { t += ' هعيد قراءة الحاجات المحلية بس: ' + safe.join('، ') + '.'; }
    if (blocked.length) { t += ' الخطوات دي محتاجة إذنك ومش هعملها لوحدي: ' + blocked.join('، ') + '.'; }
    if (failed.length) { t += ' خطوات فشلت قبل كده: ' + failed.join('، ') + '.'; }
    return { safe: safe, blocked: blocked, failed: failed, text: t, ageMs: now - cp.at };
  }

  /* ---- the once-a-day gate for the morning summary ---- */
  function shouldMorning(lastKey, now, atMinutes) {
    now = asDate(now);
    var at = Number(atMinutes);
    if (!isFinite(at)) { return false; }
    if (String(lastKey || '') === dateKey(now)) { return false; }
    return minutesOfDay(now) >= at;
  }

  root.NovaLocal = {
    dateKey: dateKey,
    dateLine: dateLine,
    greeting: greeting,
    clock: clock,
    parseHM: parseHM,
    brief: brief,
    dueRoutines: dueRoutines,
    routinePlan: routinePlan,
    checkpoint: checkpoint,
    resumePlan: resumePlan,
    shouldMorning: shouldMorning,
    localReads: LOCAL_READ
  };
})(typeof window !== 'undefined' ? window : globalThis);
