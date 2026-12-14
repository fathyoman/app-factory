/*
 * nova-goals.js — طموح نوفا: أهداف هي اختارتها، مش مهام صاحب الجهاز.
 *
 * الفرق مهم ومقصود:
 *   - مهمة صاحب الجهاز: هو قالها، بتتحفظ في PersonalMemory، وبتتنفّذ لما يطلب.
 *   - طموحها: هي اللي كتبته (أو اقترحته واتأكد)، بيقعد بين الجلسات، وبتشتغل عليه
 *     لما تكون فاضية. مش بيتقدم لصاحب الجهاز كإنه طلبه.
 *
 * كل القرار هنا، في JS، عشان بيتختبر. الكوتلن بيحفظ نص واحد بس (نفس ملف الذات).
 *
 * واجهة:
 *   NovaGoals.create(goals, {title, why, steps}, now)  → goals | نفس اللي دخل
 *   NovaGoals.tick(goals, id, index, now)              → goals
 *   NovaGoals.progress(goal)                           → {done, total, ratio}
 *   NovaGoals.nextIdle(goals, ctx, now)                → {goal, step, index} | null
 *   NovaGoals.parse / stringify / empty / retire
 */
(function (root) {
  'use strict';

  var MAX_GOALS = 5;
  var MAX_STEPS = 6;
  var MAX_TITLE = 80;
  var MAX_WHY = 160;
  var MAX_STEP = 120;

  /* عمل واحد من غير ما صاحب الجهاز يتكلم: مش أكتر من ٣ في اليوم، وبينهم نص ساعة. */
  var IDLE_COOLDOWN = 30 * 60000;
  var IDLE_PER_DAY = 3;

  var SECRET = /(\b(?:\d[ -]?){13,19}\b)|password|passcode|\bpin\b|\botp\b|cvv|cvc|api[ _-]?key|secret|token|private key|seed phrase|recovery code|كلمة السر|كلمه السر|الرقم السري|باسورد|رمز التحقق|كود التحقق/i;
  var MONEY = /(ادفع|دفع|فلوس|تحويل|رصيد|شراء|اشتري|اشتر|فاتورة|اشتراك مدفوع|pay|purchase|buy|transfer|checkout|wallet|top up|شحن الرصيد)/i;

  function num(v) { return typeof v === 'number' && isFinite(v) ? v : 0; }
  function txt(v, max) { return String(v == null ? '' : v).replace(/\s+/g, ' ').trim().slice(0, max); }
  /* نفس فكرة IntentRouter.normalize: الهمزات والتشكيل بيتشالوا قبل المطابقة،
     وإلا «أشتري» تفوت و«اشتري» تتقفل. */
  function norm(t) {
    return String(t || '')
      .replace(/[\u064B-\u0652\u0640]/g, '')
      .replace(/[أإآٱ]/g, 'ا')
      .replace(/ى/g, 'ي')
      .replace(/ة/g, 'ه');
  }

  function refused(t) { var n = norm(t); return SECRET.test(n) || MONEY.test(n); }

  function empty() { return []; }

  function parse(json) {
    var arr;
    try { arr = typeof json === 'string' ? JSON.parse(json) : json; } catch (e) { return []; }
    if (!Array.isArray(arr)) return [];
    var out = [];
    for (var i = 0; i < arr.length && out.length < MAX_GOALS; i++) {
      var g = arr[i];
      if (!g || typeof g !== 'object') continue;
      var title = txt(g.title, MAX_TITLE);
      if (!title) continue;
      var steps = [];
      if (Array.isArray(g.steps)) {
        for (var j = 0; j < g.steps.length && steps.length < MAX_STEPS; j++) {
          var s = g.steps[j];
          if (!s || typeof s !== 'object') continue;
          var st = txt(s.text, MAX_STEP);
          if (!st) continue;
          steps.push({ text: st, done: !!s.done, doneAt: num(s.doneAt), local: s.local !== false });
        }
      }
      out.push({
        id: String(g.id || ('g' + (i + 1))),
        title: title,
        why: txt(g.why, MAX_WHY),
        steps: steps,
        createdAt: num(g.createdAt),
        lastWorkedAt: num(g.lastWorkedAt),
        attempts: Math.max(0, Math.floor(num(g.attempts))),
        retired: !!g.retired
      });
    }
    return out;
  }

  function stringify(goals) { return JSON.stringify(parse(goals)); }

  function find(goals, id) {
    for (var i = 0; i < goals.length; i++) if (goals[i].id === id) return i;
    return -1;
  }

  /* طموح جديد. بيرجع نفس اللي دخل لو اترفض، عشان الصفحة ما تحتاجش تعرف السبب. */
  function create(goals, spec, now) {
    goals = parse(goals);
    spec = spec || {};
    now = num(now) || Date.now();
    var title = txt(spec.title, MAX_TITLE);
    var why = txt(spec.why, MAX_WHY);
    if (!title || refused(title) || refused(why)) return goals;
    if (goals.length >= MAX_GOALS) return goals;
    for (var i = 0; i < goals.length; i++) {
      if (!goals[i].retired && goals[i].title === title) return goals;
    }
    var steps = [];
    var raw = Array.isArray(spec.steps) ? spec.steps : [];
    for (var j = 0; j < raw.length && steps.length < MAX_STEPS; j++) {
      var st = txt(raw[j] && raw[j].text !== undefined ? raw[j].text : raw[j], MAX_STEP);
      if (!st || refused(st)) continue;
      steps.push({ text: st, done: false, doneAt: 0, local: !(raw[j] && raw[j].local === false) });
    }
    if (!steps.length) return goals;
    goals.push({
      id: 'g' + now.toString(36) + goals.length,
      title: title, why: why, steps: steps,
      createdAt: now, lastWorkedAt: 0, attempts: 0, retired: false
    });
    return goals;
  }

  function tick(goals, id, index, now) {
    goals = parse(goals);
    now = num(now) || Date.now();
    var i = find(goals, id);
    if (i < 0) return goals;
    var g = goals[i];
    var k = Math.floor(num(index));
    if (k < 0 || k >= g.steps.length) return goals;
    if (!g.steps[k].done) {
      g.steps[k] = { text: g.steps[k].text, done: true, doneAt: now, local: g.steps[k].local };
    }
    g.lastWorkedAt = now;
    g.attempts = g.attempts + 1;
    if (progress(g).done === g.steps.length) g.retired = true;
    return goals;
  }

  function progress(goal) {
    var steps = (goal && goal.steps) || [];
    var done = 0;
    for (var i = 0; i < steps.length; i++) if (steps[i].done) done++;
    return { done: done, total: steps.length, ratio: steps.length ? done / steps.length : 0 };
  }

  function retire(goals, id) {
    goals = parse(goals);
    var i = find(goals, id);
    if (i >= 0) goals[i].retired = true;
    return goals;
  }

  /* الخطوة الجاية اللي ممكن تتعمل. أول خطوة مش متعملة، وبس. */
  function nextStep(goal) {
    var steps = (goal && goal.steps) || [];
    for (var i = 0; i < steps.length; i++) if (!steps[i].done) return { step: steps[i], index: i };
    return null;
  }

  /*
   * سياسة الفراغ. بترجع خطوة واحدة أو null. القيود كلها هنا، في مكان واحد:
   *   - مفيش شغل لو صاحب الجهاز بيتكلم (أو الشاشة مفتوحة على محادثة).
   *   - مفيش شغل من غير موديل محلي جاهز.
   *   - أوفلاين: بس الخطوات المعلّمة local.
   *   - بطارية واطية: مفيش شغل.
   *   - ٣ مرات في اليوم، وبينهم نص ساعة.
   */
  function nextIdle(goals, ctx, now) {
    goals = parse(goals);
    ctx = ctx || {};
    now = num(now) || Date.now();
    if (ctx.userActive) return null;
    if (!ctx.localModel) return null;
    if (ctx.batteryLow) return null;
    if (num(ctx.lastIdleAt) && now - num(ctx.lastIdleAt) < IDLE_COOLDOWN) return null;
    if (Math.max(0, Math.floor(num(ctx.idleToday))) >= IDLE_PER_DAY) return null;
    var offline = ctx.online === false;
    for (var i = 0; i < goals.length; i++) {
      var g = goals[i];
      if (g.retired) continue;
      var nx = nextStep(g);
      if (!nx) continue;
      if (offline && !nx.step.local) continue;
      if (refused(nx.step.text)) continue;
      return { goal: g, step: nx.step, index: nx.index };
    }
    return null;
  }

  var api = {
    MAX_GOALS: MAX_GOALS, MAX_STEPS: MAX_STEPS, IDLE_COOLDOWN: IDLE_COOLDOWN, IDLE_PER_DAY: IDLE_PER_DAY,
    empty: empty, parse: parse, stringify: stringify, create: create, tick: tick,
    progress: progress, retire: retire, nextStep: nextStep, nextIdle: nextIdle, refused: refused
  };
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
  if (root) root.NovaGoals = api;
})(typeof window !== 'undefined' ? window : (typeof globalThis !== 'undefined' ? globalThis : this));
