/* Provider-independent lifecycle for Nova's local presence and chat readiness.
   The four states come from three real signals and nothing else: whether the page is on screen,
   whether the app finished getting ready, and whether the background service on the phone is on.
   A snapshot names the signals that actually answered, so no state is a name on its own, and the
   phase recorded before the app closed is kept so a new open knows where it came from. */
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
  var STORE_KEY = 'novaLifecycleLast';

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
    var presence = { on: false, known: false };
    function readLast() {
      try {
        if (!o.storage) { return null; }
        var raw = o.storage.getItem(STORE_KEY);
        if (!raw) { return null; }
        var p = JSON.parse(raw);
        if (!p || typeof p.phase !== 'string' || !labels[p.phase]) { return null; }
        return { phase: p.phase, label: labels[p.phase], updatedAt: Number(p.updatedAt) || 0 };
      } catch (_) { return null; }
    }
    /* What the previous session ended on. Read once, at open, and never overwritten by this session,
       so "last" keeps meaning last time and the live phase stays its own fact. */
    var last = readLast();
    function readPresence() {
      var v = null;
      try { v = typeof o.backgroundPresence === 'function' ? o.backgroundPresence() : null; } catch (_) { v = null; }
      if (v && typeof v === 'object') { return { on: !!v.on, known: v.known !== false }; }
      if (typeof v === 'boolean') { return { on: v, known: true }; }
      return { on: false, known: false };
    }
    function sourceText() {
      var parts = ['الشاشة'];
      parts.push(state.ready ? 'تجهيز التطبيق' : 'التطبيق لسه بيتجهز');
      if (presence.known) { parts.push(presence.on ? 'خدمة نوفا على الهاتف شغالة' : 'خدمة نوفا على الهاتف مقفولة'); }
      else { parts.push('خدمة نوفا مش متاحة في النسخة دي'); }
      return parts.join('، ');
    }
    function snapshot() {
      return { phase: state.phase, label: labels[state.phase], updatedAt: state.updatedAt, source: sourceText(),
        presence: { on: presence.on, known: presence.known },
        lastPhase: last ? last.phase : null, lastLabel: last ? last.label : null, lastSeenAt: last ? last.updatedAt : 0 };
    }
    function settle() {
      presence = readPresence();
      state.phase = resolve({ visible: state.visible, ready: state.ready, active: state.active, backgroundPresence: presence.on });
      state.updatedAt = Date.now();
      try { if (o.storage) { o.storage.setItem(STORE_KEY, JSON.stringify({ phase: state.phase, updatedAt: state.updatedAt })); } } catch (_) {}
      if (typeof o.onChange === 'function') { o.onChange(snapshot()); }
      return snapshot();
    }
    function update(patch) {
      Object.keys(patch || {}).forEach(function (key) { state[key] = !!patch[key]; });
      return settle();
    }
    function visibilityChanged() {
      var visible = !root.document || root.document.visibilityState !== 'hidden';
      update({ visible: visible, active: visible && state.active });
    }
    if (root.document && root.document.addEventListener) { root.document.addEventListener('visibilitychange', visibilityChanged); }
    settle();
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
