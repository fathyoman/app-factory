/* Nova voice layer: one owner of "is it still speaking".
 *
 * Job: play audio parts back to back with no gaps, and emit exactly one "finished"
 * signal per utterance, decided by the audio clock (or by the platform engine's own
 * state). Nothing else in the app may decide that speech ended.
 *
 * Rules this file exists to enforce:
 *   1. "Finished" is never derived from the text stream. A stream that ends early
 *      cannot clip the tail, because the stream has no say here.
 *   2. A timer is only ever a nudge. Before it reports finished it asks the audio
 *      clock; if the clock disagrees it goes back to waiting.
 *   3. One utterance has one finish. Stop is not a finish, and it says so.
 *
 * Session model, because a reply is spoken sentence by sentence:
 *   Voice.begin()            open an utterance
 *   Voice.push(text, synth)  add a sentence (prefetches, chains gaplessly)
 *   Voice.end()              no more sentences; finish fires when the audio ends
 *   Voice.stop(reason)       abandon the utterance now
 * A push with no open session opens one and auto-ends it after a short idle, so a
 * one-shot call still gets exactly one finish.
 *
 * No dependency on the page: the audio context, reporting and platform hooks are
 * injected or read from the global scope.
 */
(function (root) {
  'use strict';

  var LEAD = 0.06;         // seconds of lead before the first buffer
  var FADE_IN = 0.008;     // seconds, start of the utterance
  var FADE_OUT = 0.008;    // seconds, every part that is not the last
  /* 120ms of true silence after the last part, not 30. The clock that decides "finished" cannot see
     the phone's own output latency, and on a device that reports none (a WebView usually reports 0)
     the finish landed on the audio clock's end while the speaker was still playing the last 100-200ms.
     Fathy heard it as "الصوت بيشتغل بس ما تكملش الجملة للآخر". The silence is inside the buffer, so
     the words are over before the clock says the utterance is. */
  /* الأرقام دي قابلة للضبط من الصفحة عبر window.NV_VOICE_TIMING (مللي ثانية أو ثواني)، عشان التحديث
     الصغير يقدر يظبّط التوقيت من غير APK. المنطق نفسه ما بيتغيّرش: نفس الأسماء ونفس الأماكن، بس
     القيمة بتيجي من برّه لو موجودة. أي رقم غريب أو خارج المدى بيتجاهل. */
  function timingOverride(name, dflt, lo, hi) {
    var v = 0;
    try { var o = root.NV_VOICE_TIMING; if (o && typeof o === 'object') { v = Number(o[name]); } } catch (e) { v = 0; }
    if (!isFinite(v) || v <= 0) { return dflt; }
    if (v > 10) { v = v / 1000; }          /* مللي ثانية من الصفحة، ثواني هنا */
    if (v < lo || v > hi) { return dflt; }
    return v;
  }
  var TAIL = timingOverride('tail', 0.120, 0.02, 0.5);   // seconds of true silence after the last part
  /* Floor for that same finish, for the same reason: the platform's number is a hint, not a promise. */
  var SETTLE_PAD = timingOverride('settlePad', 0.150, 0.05, 1.0);
  var POLL_MS = 50;
  var IDLE_END_MS = 450;   // no more pushes within this window => utterance ends
  var ENGINE_MIN_TRUE_MS = 2600;
  var SUSPEND_GRACE_MS = 1500;   // a suspended context gets this long to come back before it ends the utterance

  var ctx = null, out = null;
  var gen = 0;
  var report = function () {};
  var lastReason = '';

  var S = null;            // current session
  var sources = [];

  function setReport(fn) { if (typeof fn === 'function') { report = fn; } }

  function ensure() {
    if (!ctx) {
      var AC = root.AudioContext || root.webkitAudioContext;
      if (!AC) { throw new Error('no-audiocontext'); }
      try { ctx = new AC({ latencyHint: 0.08 }); } catch (e) { ctx = new AC(); }
    }
    if (!out || out.ctx !== ctx) {
      var g = ctx.createGain();
      g.gain.value = 0.9;
      g.connect(ctx.destination);
      out = g; out.ctx = ctx;
    }
    return ctx;
  }

  function killSources() {
    for (var i = 0; i < sources.length; i++) {
      try { sources[i].onended = null; sources[i].stop(); } catch (e) {}
    }
    sources = [];
  }

  function fade(g, fi, fo) {
    var q;
    for (q = 0; q < fi; q++) { var w1 = q / fi; g[q] *= w1 * w1; }
    for (q = 0; q < fo; q++) { var w2 = q / fo; g[g.length - 1 - q] *= w2 * w2; }
  }

  /* Schedule one PCM part. Returns the audio-clock time at which it ends. */
  function schedule(pcm, sr, isLast, session) {
    ensure();
    var s = session || S;
    if (!s) { return 0; }
    var rate = (sr >= 8000 && sr <= 48000) ? sr : 24000;
    var g = new Float32Array(pcm.length);
    g.set(pcm);
    var fi = Math.min(g.length >> 1, Math.round(FADE_IN * rate));
    /* آخر مقطع بيتلاشى زيه زي اللي في النص (٢٦ ديسمبر). قبل كده كانت مدة التلاشي بتتحسب صفر
       لو ده آخر مقطع، فالصوت كان بيخلص على عيّنة كاملة الارتفاع وبعدها سكوت مفاجئ —
       discontinuity بتتسمع «وش»/طقة في آخر الرد بالظبط. اللي في النص كان متلاشي،
       فكان الوش في الآخر بس.
       التلاشي ٨ مللي (١٩٢ عيّنة على ٢٤ كيلو) على آخر عيّنات الصوت، والصمت ١٢٠ مللي بعده
       زي ما هو — الكلمة الأخيرة مابتتقطعش. */
    var fo = Math.min(g.length >> 1, Math.round(FADE_OUT * rate));
    fade(g, fi, fo);
    var pad = isLast ? Math.round(TAIL * rate) : 0;
    var b = ctx.createBuffer(1, g.length + pad, rate);
    b.getChannelData(0).set(g);
    var src = ctx.createBufferSource();
    src.buffer = b;
    src.connect(out);
    var t = Math.max(ctx.currentTime + LEAD, s.endT || 0);
    src.start(t);
    s.endT = t + b.duration;
    s.lastSrc = src;
    s.parts++;
    sources.push(src);
    src.onended = function () {
      var i = sources.indexOf(src);
      if (i >= 0) { sources.splice(i, 1); }
    };
    return s.endT;
  }

  function newSession(why) {
    return {
      gen: ++gen,
      endT: 0, parts: 0, lastSrc: null, startedAt: 0,
      closed: false, settled: false, idle: 0, waiter: null, why: why || 'speak'
    };
  }

  /* How long the device holds a scheduled buffer before it is heard. The audio clock says when a
   * buffer was handed to the output, not when it reached the speaker, so a finish taken straight
   * from currentTime lands early by exactly this much: the app then takes the mic back and stops
   * playback, and the last 20-200ms of the reply (the tail of the last word) is never heard. */
  function outputDelay() {
    var d = 0;
    try { d = Number(ctx.outputLatency) || 0; } catch (e) { d = 0; }
    if (!d) { try { d = Number(ctx.baseLatency) || 0; } catch (e) { d = 0; } }
    return d > 0 ? Math.min(d, 0.5) : 0;    // a bogus value must not hang the finish
  }

  /* Resolve once the audio clock has passed the session's scheduled end. */
  function armWaiter(s) {
    if (s.waiter) { return; }
    s.waiter = new Promise(function (resolve) {
      var poll = 0;
      function settle(reason) {
        if (s.settled) { return; }
        s.settled = true;
        clearTimeout(poll);
        try { if (s.lastSrc) { s.lastSrc.onended = null; } } catch (e) {}
        s.reason = reason;
        lastReason = reason;
        if (S === s) { S = null; }
        resolve(reason);
      }
      function check() {
        if (s.settled) { return; }
        if (s.gen !== gen) { settle('superseded'); return; }
        if (!s.closed) { poll = setTimeout(check, POLL_MS); return; }
        if (!ctx) { settle('no-ctx'); return; }
        if (ctx.state !== 'running') {
          /* A context that drops out for a moment (a focus change, the screen dimming) is not the
             end of the utterance: try to resume and keep waiting. Only a context that stays down
             for SUSPEND_GRACE_MS is treated as the end. */
          if (!s.suspendedAt) { s.suspendedAt = Date.now(); }
          try { ctx.resume().catch(function () {}); } catch (e) {}
          if (Date.now() - s.suspendedAt > SUSPEND_GRACE_MS) { settle('suspended'); return; }
          poll = setTimeout(check, POLL_MS);
          return;
        }
        s.suspendedAt = 0;
        if (!s.parts) { settle('no-audio'); return; }
        /* The finish is the clock's end plus whatever the device holds, and never less than the
           floor: an early finish takes the mic back and stops playback over the last word. */
        if (ctx.currentTime >= s.endT + Math.max(outputDelay(), SETTLE_PAD) - 0.012) { settle('clock'); return; }
        poll = setTimeout(check, POLL_MS);
      }
      s.settleFn = settle;
      check();
    });
  }

  /* آخر ٢٠٠ مللي من الكلام: قريبة من نهايتها، فإيقافها هنا هو القطع نفسه. */
  var TAIL_GRACE = timingOverride('tailGrace', 0.200, 0.0, 1.0);
  function begin(why) {
    /* A new utterance replacing an old one is an interrupt only while the old one still has
       something left to say. When the old one is in its last 200ms, stop('replaced') was stopping
       its sources and the phone played that as the last word being cut — intermittently, exactly
       when the next segment started on time. Settle it as finished and let its audio play out. */
    var nearEnd = !!(S && !S.settled && S.endT && ctx && ctx.currentTime >= S.endT - TAIL_GRACE);
    if (nearEnd) {
      var prev = S;
      S = null;
      if (typeof prev.settleFn === 'function') { prev.settleFn('clock'); } else { prev.settled = true; }
    }
    stop('replaced', nearEnd);
    S = newSession(why);
    ensure();
    if (ctx.state !== 'running') { ctx.resume().catch(function () {}); }
    armWaiter(S);
    return S;
  }

  function close(s) {
    if (!s || s.closed) { return; }
    s.closed = true;
    clearTimeout(s.idle);
  }

  /* Add one sentence. synth(text, index) -> Float32Array | {pcm,sr} | null */
  function push(text, synth, opts) {
    opts = opts || {};
    var s = opts.session || S;
    if (!s) { s = begin('implicit'); }
    /* A late part from a superseded utterance must never land on the current one. */
    if (s.settled || s.gen !== gen) { return Promise.resolve(false); }
    clearTimeout(s.idle);
    if (!s.startedAt) { s.startedAt = Date.now(); }
    var index = s.parts;
    var done = Promise.resolve()
      .then(function () { return synth(text, index); })
      .then(function (audio) {
        if (s.settled || s.gen !== gen) { return false; }
        if (!audio) { throw new Error('empty-audio'); }
        var pcm = audio.pcm || audio;
        var sr = audio.sr || opts.sampleRate || 24000;
        var isLast = !!opts.last;
        schedule(pcm, sr, isLast, s);
        if (isLast) { close(s); }
        else { s.idle = setTimeout(function () { close(s); }, IDLE_END_MS); }
        return true;
      });
    done.catch(function () {});
    return done;
  }

  function end() {
    if (!S) { return Promise.resolve('no-session'); }
    var s = S;
    close(s);
    return s.waiter;
  }

  /* A platform engine (the phone's own voice) speaks outside this layer's clock, so the layer has
   * to hold the utterance open while it does. Without a hold, isSpeaking() answers false while the
   * phone is still talking, and every caller that asks "are we still speaking?" decides the reply
   * is over and cuts the last sentence: sqFinish() returns the mic, and the mic opening stops the
   * engine. The engine reports its own completion, and release() reports that as the finish.
   */
  function hold(why) {
    var s = begin(why || 'engine');
    s.parts = 1;              // an engine utterance is one part: it must not settle as 'no-audio'
    return s;
  }

  /* The engine said it finished: close the held utterance and report the finish exactly once. */
  function release(reason) {
    var s = S;
    if (!s || s.settled) { return false; }
    close(s);
    if (typeof s.settleFn === 'function') { s.settleFn(reason || 'engine'); }
    return true;
  }

  /* Speak a whole text in one call: chunk, synthesize, finish once. */
  function say(opts) {
    opts = opts || {};
    var s = begin('say');
    var chunks = (opts.chunks && opts.chunks.length) ? opts.chunks : [opts.text || ''];
    var chain = Promise.resolve();
    chunks.forEach(function (c, i) {
      chain = chain.then(function () {
        if (s.settled || s.gen !== gen) { return false; }
        return push(c, opts.synth, { last: i === chunks.length - 1, sampleRate: opts.sampleRate, session: s });
      });
    });
    chain.then(function () { close(s); }).catch(function (e) {
      report(friendly(e));
      close(s);
    });
    return s.waiter.then(function (reason) {
      return { reason: reason, playedMs: s.startedAt ? Math.min(Date.now() - s.startedAt, Math.round(s.endT * 1000)) : 0, parts: s.parts };
    });
  }

  /* Platform TTS (Android native voice): ask the engine itself, never guess a duration. */
  function speakEngine(engine, text) {
    var s = begin('engine');
    s.parts = 1;
    return Promise.resolve()
      .then(function () { return engine.start(text || ''); })
      .then(function () {
        return new Promise(function (resolve) {
          var t0 = Date.now(), started = false, poll = 0;
          function settle(reason) {
            if (s.settled) { return; }
            s.settled = true; s.reason = reason; lastReason = reason;
            clearTimeout(poll);
            if (S === s) { S = null; }
            resolve(reason);
          }
          function check() {
            if (s.settled) { return; }
            if (s.gen !== gen) { settle('superseded'); return; }
            var now = false;
            try { now = !!engine.isSpeaking(); } catch (e) { now = false; }
            if (now) { started = true; }
            if (started && !now) { settle('engine'); return; }
            if (!started && Date.now() - t0 > ENGINE_MIN_TRUE_MS) { settle('engine-never-started'); return; }
            poll = setTimeout(check, 90);
          }
          check();
        });
      })
      .then(function (reason) {
        if (reason === 'engine-never-started') {
          report('صوت الموبايل ما اشتغلش خالص. جرب زرار اختبار الصوت في الإعدادات، وتأكد إن صوت الميديا مش مكتوم.');
        }
        return { reason: reason, playedMs: Date.now() - (s.startedAt || Date.now()) };
      });
  }

  function stop(reason, keepAudio) {
    gen++;
    if (!keepAudio) { killSources(); }
    if (S) {
      var s = S;
      S = null;
      s.closed = true;
      clearTimeout(s.idle);
      if (!s.settled && typeof s.settleFn === 'function') {
        s.settleFn(reason || 'stopped');
      } else if (!s.settled) {
        s.settled = true; s.reason = reason || 'stopped';
      }
    }
    lastReason = reason || 'stopped';
  }

  function friendly(e) {
    var m = (e && e.message) || String(e || '');
    if (/no-audiocontext/.test(m)) { return 'المتصفح ده مش بيدعم تشغيل الصوت.'; }
    if (/empty-audio/.test(m)) { return 'الصوت رجع فاضي.'; }
    return m.slice(0, 120);
  }

  root.Voice = {
    begin: begin,
    push: push,
    end: end,
    hold: hold,
    release: release,
    say: say,
    speakEngine: speakEngine,
    schedule: function (pcm, sr, isLast) { return schedule(pcm, sr, isLast, S); },
    stop: stop,
    isSpeaking: function () { return !!(S && !S.settled); },
    setReport: setReport,
    lastReason: function () { return lastReason; },
    _clock: function () { return ctx ? ctx.currentTime : 0; },
    _state: function () { return ctx ? ctx.state : 'none'; },
    _endT: function () { return S ? S.endT : 0; }
  };
})(typeof window !== 'undefined' ? window : globalThis);
