/* Provider-independent lifecycle for Nova's local presence and chat readiness. */
(function (root) {
  'use strict';

  function resolve(input) {
    var s = input || {};
    if (s.visible && s.ready && s.active) { return 'active'; }
    if (s.visible && s.ready) { return 'ready'; }
    if (s.visible || s.backgroundPresence) { return 'presence'; }
    return 'stopped';
  }

  var labels = { presence: 'نوفا حاضرة', ready: 'نوفا جاهزة', active: 'نوفا نشطة', stopped: 'نوفا متوقفة' };
  function create(options) {
    var o = options || {};
    if (root.document && !root.document.getElementById('nova-lifecycle-status')) {
      var title = root.document.querySelector('header b');
      if (title && title.parentNode) {
        var badge = root.document.createElement('span');
        badge.id = 'nova-lifecycle-status'; badge.setAttribute('role', 'status'); badge.setAttribute('aria-live', 'polite');
        badge.style.cssText = 'font-size:11px;color:#9aa0a6;border:1px solid #3c4043;border-radius:12px;padding:4px 8px;white-space:nowrap';
        badge.textContent = labels.presence; title.parentNode.insertBefore(badge, title.nextSibling);
      }
    }
    var state = { visible: true, ready: false, active: false, phase: 'presence', updatedAt: Date.now() };
    function backgroundPresence() {
      try { return !!(o.backgroundPresence && o.backgroundPresence()); } catch (_) { return false; }
    }
    function snapshot() {
      return { phase: state.phase, label: labels[state.phase], updatedAt: state.updatedAt,
        source: 'حالة الشاشة وتجهيز التطبيق؛ حضور الخلفية من إعداد خدمة نوفا على الهاتف' };
    }
    function update(patch) {
      Object.keys(patch || {}).forEach(function (key) { state[key] = !!patch[key]; });
      state.phase = resolve({ visible: state.visible, ready: state.ready, active: state.active, backgroundPresence: backgroundPresence() });
      state.updatedAt = Date.now();
      if (typeof o.onChange === 'function') { o.onChange(snapshot()); }
      return snapshot();
    }
    function visibilityChanged() {
      var visible = !root.document || root.document.visibilityState !== 'hidden';
      update({ visible: visible, active: visible && state.active });
    }
    if (root.document && root.document.addEventListener) { root.document.addEventListener('visibilitychange', visibilityChanged); }
    return {
      ready: function () { return update({ ready: true }); },
      active: function (value) { return update({ active: !!value }); },
      refresh: visibilityChanged,
      snapshot: snapshot,
      destroy: function () {
        if (root.document && root.document.removeEventListener) { root.document.removeEventListener('visibilitychange', visibilityChanged); }
      }
    };
  }
  root.NovaLifecycle = { resolve: resolve, create: create, labels: labels };
})(typeof window !== 'undefined' ? window : globalThis);
