/* Egyptian quick commands: answered from the phone, before any model is called.
 *
 * Some questions have an answer the app already has: the clock, the date, the day. Sending those to
 * a model costs a round trip, a network failure and a few seconds for something the phone knows
 * exactly. This file recognises a small, closed set of phrasings and answers them locally.
 *
 * Rules this file exists to enforce:
 *   1. A match must be the whole question, not a word inside it. "الساعة كام" is a command;
 *      "فاتح الساعة كام في الفيديو" is a question about a video and goes to the model.
 *   2. Nothing here has a side effect. No opening apps, no sending, no spending: a wrong local
 *      answer is a wasted sentence, a wrong local action is a problem. Commands with effects stay
 *      where they already are, behind their own confirmation.
 *   3. The answer is built from a clock passed in, so it is testable and never guesses.
 *
 * Egyptian spelling drifts (الساعه / الساعة, إيه / ايه, دلوقتي / دلوقت), so the text is normalised
 * before matching: diacritics removed, alef forms folded, ة folded to ه, ى folded to ي.
 */
(function (root) {
  'use strict';

  function norm(s) {
    var t = String(s == null ? '' : s);
    t = t.replace(/[\u064B-\u0652\u0670\u0640]/g, '');        // diacritics, tatweel
    t = t.replace(/[\u0623\u0625\u0622\u0671]/g, '\u0627');     // أ إ آ ٱ -> ا
    t = t.replace(/\u0629/g, '\u0647');                          // ة -> ه
    t = t.replace(/\u0649/g, '\u064A');                          // ى -> ي
    t = t.replace(/[\u060C\u061B\u061F\u066B\u066C\u06D4]/g, ' '); // Arabic comma, semicolon, question mark
    t = t.replace(/[^\u0600-\u06FF\s0-9]/g, ' ');                // punctuation, latin marks
    t = t.replace(/\s+/g, ' ').trim();
    return t;
  }

  var DAYS = ['الأحد', 'الاثنين', 'الثلاثاء', 'الأربعاء', 'الخميس', 'الجمعة', 'السبت'];
  var MONTHS = ['يناير', 'فبراير', 'مارس', 'أبريل', 'مايو', 'يونيو', 'يوليو', 'أغسطس', 'سبتمبر', 'أكتوبر', 'نوفمبر', 'ديسمبر'];

  function two(n) { return (n < 10 ? '0' : '') + n; }

  /* Which day is it where he is. `offsetMin` is his UTC offset in minutes (Cairo = 120). */
  function localNow(nowMs, offsetMin) {
    var off = (Number(offsetMin) || 0) * 60000;
    return new Date(Number(nowMs) + off);
  }

  var PATTERNS = [
    {
      intent: 'time',
      re: /^(?:الساعه|الوقت|وقت)(?: كام| ايه| دلوقتي| دلوقت|الان|الان| عندك)?(?: يا نوفا)?$/,
      also: /^(?:كام الساعه|الساعه كام|قولي الساعه|قوليلي الساعه|الساعه كام دلوقتي)$/,
      answer: function (d) { return 'الساعة ' + d.getUTCHours() % 12 + ':' + two(d.getUTCMinutes()) + '، ' + d.getUTCHours() % 12 + ' و' + d.getUTCMinutes() + ' دقيقة.'; }
    },
    {
      intent: 'date',
      re: /^(?:النهارده|اليوم|التاريخ|تاريخ النهارده|تاريخ اليوم)(?: كام| ايه| ايه النهارده)?(?: يا نوفا)?$/,
      answer: function (d) { return 'النهارده ' + DAYS[d.getUTCDay()] + ' ' + d.getUTCDate() + ' ' + MONTHS[d.getUTCMonth()] + ' ' + d.getUTCFullYear() + '.'; }
    },
    {
      intent: 'day',
      re: /^(?:النهارده|اليوم)(?: يوم| احنا في يوم| في يوم)(?: ايه| كام)?(?: يا نوفا)?$/,
      answer: function (d) { return 'النهارده ' + DAYS[d.getUTCDay()] + '.'; }
    }
  ];

  /* Returns {intent, answer} or null. Never a guess: a near miss is not a command. */
  function match(text, nowMs, offsetMin) {
    var t = norm(text);
    if (!t) { return null; }
    for (var i = 0; i < PATTERNS.length; i++) {
      var p = PATTERNS[i];
      if (p.re.test(t) || (p.also && p.also.test(t))) {
        var d = localNow(nowMs, offsetMin);
        return { intent: p.intent, answer: p.answer(d) };
      }
    }
    return null;
  }

  root.NovaQuick = {
    norm: norm,
    match: match,
    intents: function () { return PATTERNS.map(function (p) { return p.intent; }); }
  };
})(typeof window !== 'undefined' ? window : globalThis);
