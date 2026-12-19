/* The order the model tiers are shown in.
 *
 * The tier that is running comes first, because it is the answer to "which one is this phone using".
 * Then the ones whose file is already on the phone, so the list does not make him scroll past three
 * downloads to find the one he already has. Everything else keeps its own order, and nothing is
 * hidden: a tier that is not downloaded is still offered.
 */
(function (root) {
  'use strict';

  function sort(tiers, chosen) {
    var list = (tiers || []).filter(function (t) { return t && t.tier; });
    var first = [], installed = [], rest = [];
    list.forEach(function (t) {
      if (t.tier === chosen) { first.push(t); }
      else if (t.installed) { installed.push(t); }
      else { rest.push(t); }
    });
    return first.concat(installed).concat(rest);
  }

  /* One row's extra label: whether its file is on the phone, or how big the download is. */
  function badge(t) {
    if (!t) { return ''; }
    if (t.installed) { return 'متزّل'; }
    return t.sizeLabel ? ('مش متزّل · ' + t.sizeLabel) : 'مش متزّل';
  }

  root.NovaTiers = { sort: sort, badge: badge };
})(typeof window !== 'undefined' ? window : globalThis);
