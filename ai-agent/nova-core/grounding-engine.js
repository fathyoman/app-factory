/* Facts passed to a model carry a source and capture time; stale readings are omitted. */
(function (root) {
  'use strict';

  function localClock(now) {
    var at = Number(now);
    if (!Number.isFinite(at)) { return null; }
    return Object.freeze({ value: new Date(at).toLocaleString('ar-EG'), source: 'ساعة الجهاز', capturedAt: at });
  }

  function format(observation, now, maxAgeMs) {
    if (!observation || typeof observation.value !== 'string' || !observation.value.trim() ||
        typeof observation.source !== 'string' || !observation.source.trim() ||
        !Number.isFinite(observation.capturedAt) || !Number.isFinite(now)) { return ''; }
    var age = now - observation.capturedAt;
    var limit = Number.isFinite(maxAgeMs) && maxAgeMs >= 0 ? maxAgeMs : 60000;
    if (age < 0 || age > limit) { return ''; }
    return 'سياق لحظي: ' + observation.value + ' (المصدر: ' + observation.source + '؛ التقط قبل ' + Math.floor(age / 1000) + ' ثانية).';
  }

  root.NovaGrounding = Object.freeze({ localClock: localClock, format: format });
})(typeof globalThis !== 'undefined' ? globalThis : this);

