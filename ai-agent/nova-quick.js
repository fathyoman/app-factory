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
      intent: 'battery',
      re: /^(?:البطاريه|الشحن|نسبه البطاريه|البطاريه كام|الشحن كام|البطاريه فيها كام)(?: يا نوفا)?$/,
      answer: function (d, f) {
        if (!f || typeof f.battery !== 'number') { return null; }
        return 'البطارية ' + Math.round(f.battery) + ' في المية' + (f.charging ? ' وبتتشحن.' : '.');
      }
    },
    {
      intent: 'network',
      re: /^(?:النت|الشبكه|الواي فاي|الوايفاي|النت شغال)(?: كام| ايه| عندي| حالا)?(?: يا نوفا)?$/,
      answer: function (d, f) {
        if (!f || !f.network) { return null; }
        var n = String(f.network);
        if (n === 'wifi') { return 'متوصل على واي فاي' + (f.wifiName ? (' (' + f.wifiName + ')') : '') + '.'; }
        if (n === 'mobile') { return 'متوصل على بيانات الموبايل.'; }
        if (n === 'none') { return 'مفيش نت دلوقتي.'; }
        return 'الشبكة: ' + n + '.';
      }
    },
    {
      intent: 'storage',
      re: /^(?:المساحه|الذاكره|التخزين|فاضل مساحه|المساحه الفاضيه)(?: كام| ايه| فاضل منها كام)?(?: يا نوفا)?$/,
      answer: function (d, f) {
        if (!f || typeof f.freeGB !== 'number') { return null; }
        return 'فاضل ' + f.freeGB.toFixed(1) + ' جيجا' + (typeof f.totalGB === 'number' ? (' من ' + f.totalGB.toFixed(1) + ' جيجا.') : '.');
      }
    },
    {
      intent: 'device',
      re: /^(?:معلومات الجهاز|نوع الموبايل|الموبايل ايه|اصدار الاندرويد)(?: ايه| كام)?(?: يا نوفا)?$/,
      answer: function (d, f) {
        if (!f || !f.device) { return null; }
        return 'الجهاز ' + f.device + '.';
      }
    },
    {
      intent: 'alarm',
      re: /^(?:المنبه|المنبهات|عندي منبه|المنبهات المضبوطه|فيه منبه)(?: كام| ايه| مضبوط امتى)?(?: يا نوفا)?$/,
      answer: function (d, f) {
        if (!f) { return null; }
        if (!f.alarm) { return 'مفيش منبه مضبوط.'; }
        return 'المنبه الجاي ' + f.alarm + '.';
      }
    },
    {
      intent: 'day',
      re: /^(?:النهارده|اليوم)(?: يوم| احنا في يوم| في يوم)(?: ايه| كام)?(?: يا نوفا)?$/,
      answer: function (d) { return 'النهارده ' + DAYS[d.getUTCDay()] + '.'; }
    }
  ];

  /* Returns {intent, answer} or null. Never a guess: a near miss is not a command. */
  function match(text, nowMs, offsetMin, facts) {
    var t = norm(text);
    if (!t) { return null; }
    for (var i = 0; i < PATTERNS.length; i++) {
      var p = PATTERNS[i];
      if (p.re.test(t) || (p.also && p.also.test(t))) {
        var d = localNow(nowMs, offsetMin);
        var a = null;
        try { a = p.answer(d, facts); } catch (e) { a = null; }
        if (a) { return { intent: p.intent, answer: a }; }
      }
    }
    return null;
  }

  function digits(s) {
    return String(s || '').replace(/[\u0660-\u0669]/g, function (c) { return String(c.charCodeAt(0) - 0x0660); });
  }

  /* حسابات بسيطة: «كام ١٢ في ٧»، «١٢ زايد ٧»، «٢٠٪ من ٣٠٠». مفيش تنفيذ كود ولا eval. */
  function arith(text) {
    var t = digits(norm(text)).trim();
    /* the percent sign is punctuation, so norm removes it: read the raw text for that one */
    var raw = digits(String(text == null ? '' : text)).replace(/\s+/g, ' ').trim();
    var m = raw.match(/^(?:كام\s+)?(\d+(?:\.\d+)?)\s*(?:في الميه|بالميه|%)\s*من\s*(\d+(?:\.\d+)?)$/);
    if (m) { return { intent: 'percent', value: (Number(m[1]) * Number(m[2])) / 100 }; }
    m = t.match(/^(?:كام\s+)?(\d+(?:\.\d+)?)\s*(?:في الميه|بالميه)\s*من\s*(\d+(?:\.\d+)?)$/);
    if (m) { return { intent: 'percent', value: (Number(m[1]) * Number(m[2])) / 100 }; }
    m = t.match(/^(?:كام\s+)?(\d+(?:\.\d+)?)\s*(?:في|×)\s*(\d+(?:\.\d+)?)$/);
    if (m) { return { intent: 'multiply', value: Number(m[1]) * Number(m[2]) }; }
    m = t.match(/^(?:كام\s+)?(\d+(?:\.\d+)?)\s*(?:زايد|\+)\s*(\d+(?:\.\d+)?)$/);
    if (m) { return { intent: 'add', value: Number(m[1]) + Number(m[2]) }; }
    m = t.match(/^(?:كام\s+)?(\d+(?:\.\d+)?)\s*(?:ناقص|-)\s*(\d+(?:\.\d+)?)$/);
    if (m) { return { intent: 'subtract', value: Number(m[1]) - Number(m[2]) }; }
    /* norm folds ى to ي, so "على" arrives as "علي" */
    m = t.match(/^(?:كام\s+)?(\d+(?:\.\d+)?)\s*(?:علي|على|÷)\s*(\d+(?:\.\d+)?)$/);
    if (m && Number(m[2]) !== 0) { return { intent: 'divide', value: Number(m[1]) / Number(m[2]) }; }
    return null;
  }

  root.NovaQuick = {
    norm: norm,
    match: match,
    arith: arith,
    intents: function () { return PATTERNS.map(function (p) { return p.intent; }); }
  };
})(typeof window !== 'undefined' ? window : globalThis);
