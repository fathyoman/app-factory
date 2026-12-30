/* Nova mic layer: one owner of the microphone.
 *
 * Job: open and close the mic, and emit exactly one transcript event per capture, with a reason
 * attached when there is none. Nothing else in the app may start a capture or decide that a
 * capture failed.
 *
 * Rules this file exists to enforce:
 *   1. One state machine: idle -> opening -> listening -> transcribing -> idle. Every transition is
 *      reported, so a silent failure cannot stay silent.
 *   2. One transcript event per capture. A late result from a capture that was already closed is
 *      dropped, never delivered to the next one.
 *   3. The mic never opens while the voice layer is speaking, and that check lives here, once,
 *      instead of in three retry loops with three different delays.
 *   4. MicQuiet is driven by the state machine, not by timers: muted on the way into `opening`,
 *      restored on every way out, including errors.
 *   5. Engines are pluggable backends. The page registers them; this file decides when they run.
 *
 * Backend contract:
 *   { name, available(): bool, start(handlers), stop(), busy?(): bool }
 *   handlers = { onResult(text, meta), onError(reason, detail), onEnd() }
 */
(function (root) {
  'use strict';

  var ST = { IDLE: 'idle', OPENING: 'opening', LISTENING: 'listening', TRANSCRIBING: 'transcribing' };

  var backends = {};
  var order = [];
  var state = ST.IDLE;
  var gen = 0;
  var current = null;          // { backend, gen }
  var listeners = { state: [], transcript: [], error: [] };
  var speakCheck = function () { return false; };
  var quiet = { mute: function () {}, restore: function () {} };
  var report = function () {};
  /* One line per distinct failure. The same reason repeated on every retry filled the chat with
     dozens of identical lines while the real problem was one held microphone (30 December). */
  var lastSaid = '', lastSaidAt = 0;
  function say(line) {
    var now = Date.now();
    if (line === lastSaid && (now - lastSaidAt) < 10000) { return; }
    lastSaid = line; lastSaidAt = now;
    report(line);
  }
  var lastError = '';
  var openTimeoutMs = 4000;
  var openTimer = 0;

  function setState(s, detail) {
    if (state === s) { return; }
    var from = state;
    state = s;
    fire('state', { from: from, to: s, detail: detail || '' });
  }

  function fire(kind, payload) {
    var list = listeners[kind] || [];
    for (var i = 0; i < list.length; i++) {
      try { list[i](payload); } catch (e) { /* a listener must never break the layer */ }
    }
  }

  function on(kind, fn) {
    if (!listeners[kind]) { listeners[kind] = []; }
    listeners[kind].push(fn);
  }

  function register(backend) {
    if (!backend || !backend.name) { return; }
    if (!backends[backend.name]) { order.push(backend.name); }
    backends[backend.name] = backend;
  }

  function pick(preferred) {
    if (preferred && backends[preferred] && available(backends[preferred])) { return backends[preferred]; }
    for (var i = 0; i < order.length; i++) {
      var b = backends[order[i]];
      if (available(b)) { return b; }
    }
    return null;
  }

  function available(b) {
    try { return !!(b && b.available && b.available()); } catch (e) { return false; }
  }

  function reasonFor(code, detail) {
    switch (code) {
      case 'no-backend': return 'مفيش محرك تفريغ جاهز على الموبايل دلوقتي.';
      case 'no-permission': return 'الميكروفون مش مسموح. فعّل صلاحية الميكروفون من إعدادات التطبيق.';
      case 'engine-busy': return 'محرك التفريغ مشغول. استنى ثانية وجرب تاني.';
      case 'open-timeout': return 'الميكروفون ما فتحش. جرب تاني.';
      case 'no-speech': return 'مسمعتش كلام واضح. جرب تاني.';
      case 'engine-failed': return 'التفريغ فشل' + (detail ? (': ' + detail) : '.');
      case 'while-speaking': return 'لسه بتكلم. استنى لما أخلص.';
      default: return detail || 'حصلت مشكلة في الميكروفون.';
    }
  }

  function fail(code, detail) {
    var why = reasonFor(code, detail);
    lastError = why;
    cleanup(true);
    setState(ST.IDLE, why);
    fire('error', { code: code, reason: why, detail: detail || '' });
    fire('transcript', { ok: false, code: code, reason: why });
    say(why);
  }

  function cleanup(keepError) {
    clearTimeout(openTimer);
    openTimer = 0;
    /* Whoever this capture was, it is not the current one any more. Bumping the generation here is
       what makes a late onOpen/onResult/onError from it a no-op: before this, a capture that had
       already been declared failed (open timeout) still delivered its transcript afterwards, and a
       second onResult from the same capture was delivered as a second utterance.
       The backend is told to stop as well. Without that the engine kept the microphone open while
       the layer was back at idle, and the next open() started a second capture on a device that was
       still held by the first. */
    gen++;
    var c = current;
    current = null;
    try { if (c && c.backend && c.backend.stop) { c.backend.stop(); } } catch (e) {}
    try { quiet.restore(); } catch (e) {}
  }

  /* Open the mic. Returns true if a capture was started. */
  function open(opts) {
    opts = opts || {};
    if (state !== ST.IDLE) {
      /* One capture at a time: a second request is refused, not queued behind the first. */
      fire('error', { code: 'engine-busy', reason: reasonFor('engine-busy') });
      return false;
    }
    if (speakCheck()) {
      fail('while-speaking');
      return false;
    }
    var b = pick(opts.engine);
    if (!b) { fail('no-backend'); return false; }
    if (b.busy && b.busy()) { fail('engine-busy'); return false; }

    var my = ++gen;
    current = { backend: b, gen: my };
    try { quiet.mute(); } catch (e) {}
    setState(ST.OPENING, b.name);
    openTimer = setTimeout(function () {
      if (my === gen && state === ST.OPENING) { fail('open-timeout'); }
    }, opts.openTimeoutMs || openTimeoutMs);

    try {
      b.start({
        onOpen: function () {
          if (my !== gen) { return; }
          clearTimeout(openTimer); openTimer = 0;
          if (state === ST.OPENING) { setState(ST.LISTENING, b.name); }
        },
        onResult: function (text, meta) {
          if (my !== gen) { return; }   /* a late result from a closed capture is dropped */
          clearTimeout(openTimer); openTimer = 0;
          setState(ST.TRANSCRIBING, b.name);
          var t = String(text || '').trim();
          cleanup();
          setState(ST.IDLE, 'result');
          if (!t) { fail('no-speech'); return; }
          fire('transcript', { ok: true, text: t, meta: meta || {} });
        },
        onError: function (code, detail) {
          if (my !== gen) { return; }
          fail(code || 'engine-failed', detail);
        },
        onEnd: function () {
          if (my !== gen) { return; }
          if (state === ST.LISTENING || state === ST.OPENING) { fail('no-speech'); }
        }
      });
    } catch (e) {
      fail('engine-failed', (e && e.message) || String(e));
      return false;
    }
    return true;
  }

  /* Ask the capture to finish and transcribe. */
  function close(reason) {
    if (state !== ST.LISTENING && state !== ST.OPENING) { return false; }
    var c = current;
    setState(ST.TRANSCRIBING, reason || 'stop');
    try { if (c && c.backend.stop) { c.backend.stop(); } } catch (e) {}
    /* The backend answers through onResult or onError. If it says nothing at all, the guard
     * below turns that into a spoken reason instead of a silent stuck state. */
    var my = c ? c.gen : gen;
    setTimeout(function () {
      if (my === gen && state === ST.TRANSCRIBING) { fail('engine-failed', 'no answer from the engine'); }
    }, 12000);
    return true;
  }

  /* Abandon the capture without delivering anything. */
  function abort(reason) {
    cleanup();
    setState(ST.IDLE, reason || 'aborted');
  }

  root.Mic = {
    ST: ST,
    register: register,
    on: on,
    open: open,
    close: close,
    abort: abort,
    state: function () { return state; },
    isOpen: function () { return state === ST.LISTENING || state === ST.OPENING; },
    setSpeakCheck: function (fn) { if (typeof fn === 'function') { speakCheck = fn; } },
    setQuiet: function (q) { if (q && q.mute && q.restore) { quiet = q; } },
    setReport: function (fn) { if (typeof fn === 'function') { report = fn; } },
    lastError: function () { return lastError; },
    _gen: function () { return gen; }
  };
})(typeof window !== 'undefined' ? window : globalThis);
