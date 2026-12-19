/* Honest state: what Nova can and cannot do right now, from facts the page already holds.
 *
 * Every line is a claim with a source, and a missing thing is said before the attempt instead of
 * after the failure. The order is fixed so the sentence reads the same way every time, and a caller
 * can ask only for what is missing. Nothing here guesses: a value that was not passed in is not
 * reported as true.
 */
(function (root) {
  'use strict';

  function fact(ok, text, key) {
    return { ok: !!ok, text: String(text || ''), key: String(key || '') };
  }

  function describe(s) {
    s = s || {};
    var lines = [];
    lines.push(fact(s.providerName,
      s.providerName ? ('المزوّد الشغال: ' + s.providerName) : 'مفيش مزوّد شغال: مفيش مفتاح لمزوّد',
      'provider'));
    lines.push(fact(s.online,
      s.online ? 'النت موجود' : 'مفيش نت: الردود من الموبايل والكتب بس',
      'network'));
    lines.push(fact(s.speaker,
      s.speaker ? 'الصوت شغال على الجهاز' : 'الصوت مش جاهز على الجهاز ده',
      'speaker'));
    lines.push(fact(s.mic,
      s.mic ? 'الميك متاح' : 'الميك مش متاح: مش هقدر أسمعك',
      'mic'));
    lines.push(fact(s.localModel,
      s.localModel ? 'الموديل المحلي موجود' : 'الموديل المحلي مش منزّل',
      'local'));
    var n = Number(s.memory);
    lines.push(fact(n > 0,
      n > 0 ? ('ذاكرتي فيها ' + n + ' رسالة') : 'ذاكرتي فاضية',
      'memory'));
    return lines;
  }

  function sentence(s) {
    return describe(s).map(function (l) { return l.text; }).join('. ') + '.';
  }

  /* What is missing, by key, so a caller can say it before it tries the thing that needs it. */
  function missing(s) {
    return describe(s).filter(function (l) { return !l.ok; }).map(function (l) { return l.key; });
  }

  /* What each tool needs before it can work at all. A tool whose need is missing says so instead of
     running and failing, so the sentence comes before the attempt rather than after it. */
  var NEEDS = {
    speak: ['speaker'],
    search_web: ['network'],
    open_url: ['network'],
    link_check: ['network'],
    research: ['network'],
    net_check: ['network'],
    voice_note: ['network'],
    start_voice: ['mic'],
    brain_ask: ['local']
  };

  /* The sentence to say instead of running [tool], or '' when nothing it needs is missing. */
  function blocker(tool, facts) {
    var needs = NEEDS[String(tool || '')];
    if (!needs || !needs.length) { return ''; }
    var gone = describe(facts).filter(function (l) { return needs.indexOf(l.key) >= 0 && !l.ok; });
    if (!gone.length) { return ''; }
    return 'مش هينفع أعمل كده دلوقتي: ' + gone.map(function (l) { return l.text; }).join('، ') + '.';
  }

  root.NovaState = { describe: describe, sentence: sentence, missing: missing, blocker: blocker, needs: function () { return NEEDS; } };
})(typeof window !== 'undefined' ? window : globalThis);
