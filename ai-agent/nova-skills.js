/* Which skill, if any, answers this message.
 *
 * The phone's index picks a skill for the turn; this is the same decision in the page, so a build
 * without that bridge, or a message it does not match, still reaches his own skills instead of
 * silently carrying none. One skill by default, two at most, and nothing at all when the words do
 * not really point at one: a skill injected on a wrong guess is worse than none.
 */
(function (root) {
  'use strict';

  var STOP = {};
  ('من في على عن الى إلى ايه إيه ازاي إزاي كيف هو هي هما انا أنا عايز عاوز ممكن يا و او أو ' +
   'ده دا دي كده كدا ليه ليش امتى إمتى فين إيه؟ عشان علشان بس كمان تاني قولي قوللي').split(/\s+/)
    .forEach(function (w) { if (w) { STOP[w] = 1; } });

  function words(text) {
    return String(text == null ? '' : text).toLowerCase()
      .replace(/[\u064B-\u065F\u0670]/g, '')            // harakat
      .replace(/[^\u0621-\u064A0-9a-z\s]/g, ' ')
      .split(/\s+/)
      .filter(function (w) { return w.length > 2 && !STOP[w]; });
  }

  /* How many of the message's content words appear in the skill's own words. */
  function score(text, skill) {
    var hay = words((skill && skill.name || '') + ' ' + (skill && skill.text || '')).join(' ');
    if (!hay) { return 0; }
    var seen = {}, n = 0;
    words(text).forEach(function (w) {
      if (seen[w]) { return; }
      seen[w] = 1;
      if (hay.indexOf(w) >= 0) { n++; }
    });
    return n;
  }

  function pick(text, skills, opts) {
    opts = opts || {};
    var max = Number(opts.max) > 0 ? Number(opts.max) : 1;
    var min = Number(opts.min) > 0 ? Number(opts.min) : 2;
    var scored = (skills || [])
      .filter(function (s) { return s && s.id; })
      .map(function (s) { return { s: s, n: score(text, s) }; })
      .filter(function (x) { return x.n >= min; });
    scored.sort(function (a, b) {
      return b.n - a.n || String(a.s.name || '').length - String(b.s.name || '').length;
    });
    return scored.slice(0, max).map(function (x) { return x.s; });
  }

  root.NovaSkills = { pick: pick, score: score, words: words, min: 2 };
})(typeof window !== 'undefined' ? window : globalThis);
