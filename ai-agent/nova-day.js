/* The day's context: what already happened today, short and bounded, so Nova does not make him say it
 * again. Only today's events, oldest first, the newest N when there are more, and nothing invented:
 * an empty day is an empty string, not a sentence about a day that did not happen.
 */
(function (root) {
  'use strict';

  var MAX_LINES = 12;
  var MAX_CHARS = 140;

  function dayStart(now) {
    var d = new Date(Number(now) || Date.now());
    d.setHours(0, 0, 0, 0);
    return d.getTime();
  }

  function today(events, now) {
    var from = dayStart(now);
    return (events || []).filter(function (e) {
      return e && Number(e.ts) >= from && String(e.text == null ? '' : e.text).trim();
    }).sort(function (a, b) { return Number(a.ts) - Number(b.ts); });
  }

  function digest(events, opts) {
    opts = opts || {};
    var now = opts.now || Date.now();
    var max = Number(opts.max) > 0 ? Number(opts.max) : MAX_LINES;
    var rows = today(events, now);
    if (!rows.length) { return ''; }
    var kept = rows.length > max ? rows.slice(rows.length - max) : rows;
    var lines = kept.map(function (e) {
      var who = e.who === 'user' ? 'فتحي' : 'أنا';
      var text = String(e.text).replace(/\s+/g, ' ').trim();
      if (text.length > MAX_CHARS) { text = text.slice(0, MAX_CHARS - 1) + '…'; }
      return '- ' + who + ': ' + text;
    });
    var head = 'اللي حصل النهاردة (من الأقدم للأحدث)';
    if (rows.length > kept.length) { head += '، آخر ' + kept.length + ' من ' + rows.length; }
    return head + ':\n' + lines.join('\n');
  }

  /* Add one event to the day's list. Yesterday is dropped at the first event of a new day, the list
     stays bounded, and the text is cut so one long reply cannot push the rest out. */
  function remember(list, event, opts) {
    opts = opts || {};
    var now = Number(opts.now) || Date.now();
    var max = Number(opts.max) > 0 ? Number(opts.max) : 40;
    var from = dayStart(now);
    var kept = (list || []).filter(function (e) { return e && Number(e.ts) >= from; });
    var text = String((event && event.text) == null ? '' : event.text).replace(/\s+/g, ' ').trim().slice(0, 300);
    if (text) {
      kept.push({ ts: Number(event && event.ts) || now, who: (event && event.who) === 'user' ? 'user' : 'model', text: text });
    }
    return kept.slice(-max);
  }

  root.NovaDay = { digest: digest, today: today, dayStart: dayStart, remember: remember };
})(typeof window !== 'undefined' ? window : globalThis);
