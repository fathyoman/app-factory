/* nova-compose: نوفا بتعرّف أدوات منطق بنفسها وقت التشغيل — DSL مقفول، مش كود.
 *
 * محلي بس، دايمًا: التعريف والمدخلات والحالة والنتيجة ما بيطلعوش لأي سيرفر،
 * لأنهم ممكن يشيلوا كلام خاص حتى لو الأداة ما لمستش الكتب. الموديل المحلي
 * بيبعت تعريف JSON: باراميترز مكتوبة النوع + خطوات (let/if/today/state_get/
 * state_set/call/return) على شجر تعبيرات. مفيش eval ولا new Function ولا شبكة.
 * call مسموحة بس لقايمة بدائيات مقفولة تحت، ومفيهاش أي أداة كتب.
 * القدرات بتتستنتج من الخطوات، الموديل ما بيعلنهاش. وموافقة الإنشاء مش موافقة
 * تنفيذ: كل أثر (كتابة حالة أو بدائية مؤثرة) بيقف قبل تنفيذه كل مرة عند
 * host.confirmEffect، والتطبيق هو اللي يعرض الأثر الحقيقي بقيمه المحلولة.
 */
(function (root) {
  'use strict';

  var TOOLS_KEY = 'nova.compose.tools.v1';
  var STATE_KEY = 'nova.compose.state.v1';
  var MAX_TOOLS = 20;
  var MAX_DEF_BYTES = 8192;
  var MAX_STEPS = 24;
  var MAX_DEPTH = 3;
  var MAX_EXPR_NODES = 60;
  var MAX_EXEC = 200;
  var DEADLINE_MS = 5000;
  var MAX_STATE_BYTES = 16384;
  var MAX_RESULT = 2000;

  /* البدائيات اللي الأداة المركّبة تقدر تناديها. أي حاجة بره القايمة دي
     — كتب، نت، ملفات، إرسال، تحكم في الموبايل، تعريف أدوات — مرفوضة في التحقق.
     effect: 'read' قراءة بس، 'write' أثر دايمًا، 'maybe' حسب الـargs المحلولة. */
  var PRIMITIVES = {
    now:               { effect: 'read' },
    calc:              { effect: 'read' },
    list_tasks:        { effect: 'read' },
    list_reminders:    { effect: 'read' },
    schedule_reminder: { effect: 'write' },
    notify:            { effect: 'write' },
    save_note:         { effect: 'write' },
    add_task:          { effect: 'write' },
    card_add:          { effect: 'write' },
    tasbeeh:           { effect: 'maybe' }, /* add/reset أثر، get قراءة */
    wird_log:          { effect: 'maybe' }  /* item موجود = تسجيل، من غيره عرض */
  };
  /* هل النداء ده، بقيمه المحلولة، هيعمل أثر؟ التطبيق بيقرر، مش الموديل. */
  function effectOf(tool, args) {
    var p = PRIMITIVES[tool];
    if (!p) { return 'write'; } /* المجهول يتعامل كأثر: فشل مقفول */
    if (p.effect !== 'maybe') { return p.effect; }
    var a = args || {};
    if (tool === 'tasbeeh') { return a.action === 'get' ? 'read' : 'write'; }
    if (tool === 'wird_log') { return a.item ? 'write' : 'read'; }
    return 'write';
  }
  var OPS = ['+', '-', '*', '/', '%', '==', '!=', '<', '<=', '>', '>=', 'and', 'or', 'not'];
  var FNS = { min: 1, max: 1, round: 1, abs: 1, len: 1, days_between: 1 };

  var mem = {};
  function kv() {
    if (root.__novaComposeStore) { return root.__novaComposeStore; }
    try { if (typeof localStorage !== 'undefined' && localStorage) { return localStorage; } } catch (e) {}
    return mem;
  }
  function readJSON(key, def) {
    try { var raw = kv().getItem(key); if (!raw) { return def; }
      var v = JSON.parse(raw); return v == null ? def : v; } catch (e) { return def; }
  }
  function writeJSON(key, val) {
    try { kv().setItem(key, JSON.stringify(val)); return true; } catch (e) { return false; }
  }
  function cleanText(value, max) {
    var s = String(value == null ? '' : value)
      .replace(/[<>&]/g, ' ').replace(/[\u0000-\u001f\u007f]/g, ' ')
      .replace(/\s+/g, ' ').trim();
    return s.length > max ? s.slice(0, max).trim() : s;
  }
  function isObj(v) { return !!v && typeof v === 'object' && !Array.isArray(v); }
  function badKey(k) { return k === '__proto__' || k === 'constructor' || k === 'prototype'; }

  function all() {
    var list = readJSON(TOOLS_KEY, []);
    return Array.isArray(list) ? list.filter(function (r) { return r && r.id && r.def; }) : [];
  }
  function save(list) { return writeJSON(TOOLS_KEY, list.slice(-MAX_TOOLS)); }
  function declName(rec) { return 'comp_' + rec.def.name; }
  function byDecl(name) {
    var list = all();
    for (var i = 0; i < list.length; i += 1) { if (declName(list[i]) === name) { return list[i]; } }
    return null;
  }
  /* بصمة تعريف الأداة: الشكل القانوني (مفاتيح مرتّبة) → FNV-1a 32 بت.
     الهدف إن اللي اتحفظ هو اللي يتنفّذ: أي تعديل في التخزين بعد الحفظ بيبان
     عند التشغيل بدل ما يشتغل بصمت. */
  function canon(v) {
    /* زي JSON.stringify بالظبط في الحالات الحدّية: undefined بيتشال من الكائن،
       وبيبقى null في المصفوفة. من غير كده البصمة قبل الحفظ ما بتساويش اللي بعده. */
    if (v === undefined) { return undefined; }
    if (v === null || typeof v !== 'object') { return JSON.stringify(v); }
    if (Array.isArray(v)) {
      return '[' + v.map(function (x) { var c = canon(x); return c === undefined ? 'null' : c; }).join(',') + ']';
    }
    return '{' + Object.keys(v).sort().filter(function (k) { return v[k] !== undefined; })
      .map(function (k) { return JSON.stringify(k) + ':' + canon(v[k]); }).join(',') + '}';
  }
  function fingerprint(def) {
    var str = canon(def), h = 0x811c9dc5;
    for (var i = 0; i < str.length; i += 1) {
      h ^= str.charCodeAt(i);
      h = (h + ((h << 1) + (h << 4) + (h << 7) + (h << 8) + (h << 24))) >>> 0;
    }
    return ('00000000' + h.toString(16)).slice(-8);
  }
  function stateOf(id) {
    var s = readJSON(STATE_KEY, {});
    return isObj(s) && isObj(s[id]) ? s[id] : {};
  }
  function writeState(id, st) {
    if (JSON.stringify(st).length > MAX_STATE_BYTES) { return false; }
    var s = readJSON(STATE_KEY, {});
    if (!isObj(s)) { s = {}; }
    s[id] = st;
    return writeJSON(STATE_KEY, s);
  }

  /* ---------- التحقق ---------- */
  function exprNodes(e, depth) {
    if (depth > 12 || !isObj(e)) { return -1; }
    if ('lit' in e) {
      var t = typeof e.lit;
      return (t === 'number' || t === 'string' || t === 'boolean' || e.lit === null) &&
        String(e.lit).length <= 300 ? 1 : -1;
    }
    if ('var' in e) { return /^[a-zA-Z_][a-zA-Z0-9_]{0,31}$/.test(String(e.var)) ? 1 : -1; }
    if ('tpl' in e) { return typeof e.tpl === 'string' && e.tpl.length <= 500 ? 1 : -1; }
    if ('get' in e) {
      var g = exprNodes(e.get, depth + 1);
      return g > 0 && /^[a-zA-Z_][a-zA-Z0-9_]{0,31}$/.test(String(e.key || '')) ? g + 1 : -1;
    }
    if ('op' in e) {
      if (OPS.indexOf(e.op) < 0) { return -1; }
      var a = exprNodes(e.a, depth + 1);
      if (a < 0) { return -1; }
      if (e.op === 'not') { return a + 1; }
      var b = exprNodes(e.b, depth + 1);
      return b < 0 ? -1 : a + b + 1;
    }
    if ('fn' in e) {
      if (!FNS[e.fn] || !Array.isArray(e.args) || e.args.length < 1 || e.args.length > 4) { return -1; }
      var n = 1;
      for (var i = 0; i < e.args.length; i += 1) {
        var c = exprNodes(e.args[i], depth + 1);
        if (c < 0) { return -1; }
        n += c;
      }
      return n;
    }
    return -1;
  }
  function checkExpr(e, where) {
    var n = exprNodes(e, 0);
    if (n < 0) { return 'تعبير مش سليم في ' + where; }
    if (n > MAX_EXPR_NODES) { return 'تعبير كبير زيادة في ' + where; }
    return '';
  }
  function checkSteps(steps, depth, caps) {
    if (!Array.isArray(steps) || !steps.length) { return 'الخطوات فاضية'; }
    if (depth > MAX_DEPTH) { return 'تداخل if أعمق من ' + MAX_DEPTH; }
    if (steps.length > MAX_STEPS) { return 'خطوات أكتر من ' + MAX_STEPS; }
    for (var i = 0; i < steps.length; i += 1) {
      var s = steps[i];
      if (!isObj(s) || typeof s.op !== 'string') { return 'خطوة ' + (i + 1) + ' مش سليمة'; }
      var err = '';
      if (s.op === 'let' || s.op === 'state_set') {
        if (s.op === 'state_set') {
          caps.stateWrite = 1;
          if (!/^[a-zA-Z_][a-zA-Z0-9_]{0,31}$/.test(String(s.key || '')) || badKey(s.key)) {
            return 'مفتاح حالة مش سليم في خطوة ' + (i + 1);
          }
        } else if (!/^[a-zA-Z_][a-zA-Z0-9_]{0,31}$/.test(String(s.as || ''))) {
          return 'اسم متغير مش سليم في خطوة ' + (i + 1);
        }
        err = checkExpr(s.value, 'خطوة ' + (i + 1));
      } else if (s.op === 'state_get') {
        caps.stateRead = 1;
        if (!/^[a-zA-Z_][a-zA-Z0-9_]{0,31}$/.test(String(s.key || '')) || badKey(s.key) ||
            !/^[a-zA-Z_][a-zA-Z0-9_]{0,31}$/.test(String(s.as || ''))) {
          return 'state_get مش سليمة في خطوة ' + (i + 1);
        }
        if (s.default !== undefined) { err = checkExpr(s.default, 'خطوة ' + (i + 1)); }
      } else if (s.op === 'today') {
        if (!/^[a-zA-Z_][a-zA-Z0-9_]{0,31}$/.test(String(s.as || ''))) {
          return 'today محتاجة as في خطوة ' + (i + 1);
        }
      } else if (s.op === 'if') {
        err = checkExpr(s.cond, 'شرط خطوة ' + (i + 1)) ||
              checkSteps(s.then, depth + 1, caps) ||
              (s.else ? checkSteps(s.else, depth + 1, caps) : '');
      } else if (s.op === 'call') {
        var p = PRIMITIVES[s.tool];
        if (!p) { return 'الأداة «' + cleanText(s.tool, 40) + '» مش في قايمة البدائيات المسموحة'; }
        if (p.effect !== 'read') { caps.side = 1; caps.calls[s.tool] = 1; }
        if (!isObj(s.args)) { return 'call محتاجة args في خطوة ' + (i + 1); }
        var ak = Object.keys(s.args);
        if (ak.length > 6) { return 'args كتير في خطوة ' + (i + 1); }
        for (var j = 0; j < ak.length && !err; j += 1) {
          if (badKey(ak[j])) { err = 'مفتاح ممنوع في args'; }
          else { err = checkExpr(s.args[ak[j]], 'args خطوة ' + (i + 1)); }
        }
        if (!err && s.as !== undefined &&
            !/^[a-zA-Z_][a-zA-Z0-9_]{0,31}$/.test(String(s.as))) {
          err = 'اسم متغير مش سليم في خطوة ' + (i + 1);
        }
      } else if (s.op === 'return') {
        err = checkExpr(s.value, 'return خطوة ' + (i + 1));
      } else {
        return 'عملية «' + cleanText(s.op, 20) + '» مش معروفة في خطوة ' + (i + 1);
      }
      if (err) { return err; }
    }
    return '';
  }
  function validate(def) {
    if (!isObj(def)) { return { ok: false, why: 'التعريف مش JSON object' }; }
    if (JSON.stringify(def).length > MAX_DEF_BYTES) { return { ok: false, why: 'التعريف أكبر من ٨ كيلو' }; }
    if (def.v !== 1) { return { ok: false, why: 'v لازم تكون 1' }; }
    /* مفيش حقول زيادة: أي حقل محلية/سحابة أو غير معروف بيترفض، مش بيعدي.
       مفيش مفتاح ولا علم يفتح طريق لبره. */
    var allowed = { v: 1, name: 1, title_ar: 1, desc_ar: 1, keywords_ar: 1, params: 1, steps: 1 };
    var dk = Object.keys(def);
    for (var di = 0; di < dk.length; di += 1) {
      if (!allowed[dk[di]]) { return { ok: false, why: 'حقل مش معروف في التعريف: ' + cleanText(dk[di], 32) }; }
    }
    if (!/^[a-z][a-z0-9_]{2,23}$/.test(String(def.name || ''))) {
      return { ok: false, why: 'name لازم إنجليزي صغير وأرقام و_ من ٣ لـ ٢٤ حرف' };
    }
    if (byDecl('comp_' + def.name)) { return { ok: false, why: 'في أداة مركّبة بنفس الاسم خلاص' }; }
    var params = def.params == null ? [] : def.params;
    if (!Array.isArray(params) || params.length > 6) { return { ok: false, why: 'params بحد أقصى ٦' }; }
    var seen = {};
    for (var i = 0; i < params.length; i += 1) {
      var p = params[i];
      if (!isObj(p) || !/^[a-z][a-z0-9_]{0,23}$/.test(String(p.name || '')) || seen[p.name]) {
        return { ok: false, why: 'باراميتر ' + (i + 1) + ' اسمه مش سليم أو مكرر' };
      }
      seen[p.name] = 1;
      if (['number', 'string', 'boolean', 'enum'].indexOf(p.type) < 0) {
        return { ok: false, why: 'نوع الباراميتر «' + p.name + '» لازم number/string/boolean/enum' };
      }
      if (p.type === 'enum' && (!Array.isArray(p.values) || !p.values.length || p.values.length > 8 ||
          p.values.some(function (v) { return typeof v !== 'string' || v.length > 32; }))) {
        return { ok: false, why: 'enum «' + p.name + '» محتاجة values نصوص قصيرة' };
      }
    }
    var caps = { stateRead: 0, stateWrite: 0, side: 0, calls: {} };
    var err = checkSteps(def.steps, 0, caps);
    if (err) { return { ok: false, why: err }; }
    var clean = {
      v: 1, name: def.name,
      title_ar: cleanText(def.title_ar || def.name, 48),
      desc_ar: cleanText(def.desc_ar || '', 240),
      keywords_ar: (Array.isArray(def.keywords_ar) ? def.keywords_ar : [])
        .slice(0, 8).map(function (k) { return cleanText(k, 32); }).filter(Boolean),
      params: params.map(function (p) {
        return { name: p.name, type: p.type, required: !!p.required,
          values: p.type === 'enum' ? p.values.slice() : undefined,
          default: p.default, min: p.min, max: p.max,
          maxLen: Math.min(500, Math.max(1, Number(p.maxLen) || 200)),
          desc_ar: cleanText(p.desc_ar || '', 120) };
      }),
      steps: def.steps
    };
    return { ok: true, def: clean,
      caps: { stateRead: !!caps.stateRead, stateWrite: !!caps.stateWrite,
        side: !!caps.side, calls: Object.keys(caps.calls) } };
  }

  function define(def, now) {
    var v = validate(def);
    if (!v.ok) { return v; }
    var list = all();
    if (list.length >= MAX_TOOLS) { return { ok: false, why: 'الحد ' + MAX_TOOLS + ' أداة مركّبة' }; }
    var t = typeof now === 'number' && isFinite(now) ? now : Date.now();
    var rec = { id: 'c' + t.toString(36) + Math.floor(Math.random() * 1296).toString(36),
      def: v.def, fp: fingerprint(v.def), caps: v.caps, madeBy: 'نوفا', madeAt: t, runs: 0 };
    list.push(rec);
    if (!save(list)) { return { ok: false, why: 'التخزين مليان' }; }
    return { ok: true, tool: rec };
  }
  function remove(queryOrId) {
    var list = all(), rec = null;
    list.forEach(function (r) {
      if (r.id === queryOrId || declName(r) === queryOrId ||
          r.def.title_ar === queryOrId || r.def.name === queryOrId) { rec = r; }
    });
    if (!rec) { return { ok: false }; }
    save(list.filter(function (r) { return r.id !== rec.id; }));
    var s = readJSON(STATE_KEY, {});
    if (isObj(s)) { delete s[rec.id]; writeJSON(STATE_KEY, s); }
    return { ok: true, tool: rec };
  }

  /* ---------- وصف محلي بس: عمره ما يدخل TOOLS ولا أي قايمة سحابية ---------- */
  function localDeclarations() {
    return all().map(function (rec) {
      var props = {}, req = [];
      rec.def.params.forEach(function (p) {
        var t = p.type === 'number' ? 'NUMBER' : p.type === 'boolean' ? 'BOOLEAN' : 'STRING';
        props[p.name] = { type: t, description: p.desc_ar || p.name };
        if (p.type === 'enum') { props[p.name].description += ' (' + p.values.join(' أو ') + ')'; }
        if (p.required) { req.push(p.name); }
      });
      return { name: declName(rec),
        description: 'أداة محلية صنعتها نوفا بنفسها: «' + rec.def.title_ar + '». ' + rec.def.desc_ar,
        parameters: { type: 'OBJECT', properties: props, required: req } };
    });
  }
  function localRouteHits(text) {
    var t = String(text || '');
    var out = [];
    all().forEach(function (rec) {
      var hit = t.indexOf(rec.def.title_ar) >= 0 ||
        rec.def.keywords_ar.some(function (k) { return k && t.indexOf(k) >= 0; });
      if (hit) { out.push(declName(rec)); }
    });
    return out;
  }
  function kindOf(name) {
    var rec = byDecl(name);
    if (!rec) { return null; }
    return rec.caps.side ? 'compensatable' : rec.caps.stateWrite ? 'reversible' : 'read';
  }

  /* ---------- التنفيذ ---------- */
  function todayObj() {
    var d = new Date();
    var iso = d.getFullYear() + '-' + String(d.getMonth() + 1).padStart(2, '0') +
      '-' + String(d.getDate()).padStart(2, '0');
    return { date: iso, dow: d.getDay(), hour: d.getHours(), minute: d.getMinutes() };
  }
  function truthy(v) { return !!v; }
  function evalExpr(e, env) {
    if ('lit' in e) { return e.lit; }
    if ('var' in e) {
      if (!(e.var in env)) { throw new Error('متغير مش موجود: ' + e.var); }
      return env[e.var];
    }
    if ('tpl' in e) {
      return String(e.tpl).replace(/\{([a-zA-Z_][a-zA-Z0-9_]*)\}/g, function (m, k) {
        return k in env ? String(env[k]) : m;
      });
    }
    if ('get' in e) {
      var o = evalExpr(e.get, env);
      return isObj(o) ? o[e.key] : undefined;
    }
    if ('fn' in e) {
      var a = e.args.map(function (x) { return evalExpr(x, env); });
      if (e.fn === 'min') { return Math.min.apply(null, a.map(Number)); }
      if (e.fn === 'max') { return Math.max.apply(null, a.map(Number)); }
      if (e.fn === 'round') { return Math.round(Number(a[0])); }
      if (e.fn === 'abs') { return Math.abs(Number(a[0])); }
      if (e.fn === 'len') { return String(a[0] == null ? '' : a[0]).length; }
      if (e.fn === 'days_between') {
        var d1 = Date.parse(String(a[0]) + 'T00:00:00'), d2 = Date.parse(String(a[1]) + 'T00:00:00');
        if (!isFinite(d1) || !isFinite(d2)) { throw new Error('days_between محتاجة تاريخين YYYY-MM-DD'); }
        return Math.round((d2 - d1) / 86400000);
      }
      throw new Error('دالة مش معروفة: ' + e.fn);
    }
    if (e.op === 'not') { return !truthy(evalExpr(e.a, env)); }
    if (e.op === 'and') { return truthy(evalExpr(e.a, env)) && truthy(evalExpr(e.b, env)); }
    if (e.op === 'or') { return truthy(evalExpr(e.a, env)) || truthy(evalExpr(e.b, env)); }
    var x = evalExpr(e.a, env), y = evalExpr(e.b, env);
    switch (e.op) {
      case '+': return (typeof x === 'string' || typeof y === 'string')
        ? String(x) + String(y) : Number(x) + Number(y);
      case '-': return Number(x) - Number(y);
      case '*': return Number(x) * Number(y);
      case '/': if (Number(y) === 0) { throw new Error('قسمة على صفر'); } return Number(x) / Number(y);
      case '%': if (Number(y) === 0) { throw new Error('قسمة على صفر'); } return Number(x) % Number(y);
      case '==': return x === y || String(x) === String(y);
      case '!=': return !(x === y || String(x) === String(y));
      case '<': return Number(x) < Number(y);
      case '<=': return Number(x) <= Number(y);
      case '>': return Number(x) > Number(y);
      case '>=': return Number(x) >= Number(y);
    }
    throw new Error('عملية مش معروفة: ' + e.op);
  }
  function coerceParams(rec, args) {
    var env = {}, a = isObj(args) ? args : {};
    for (var i = 0; i < rec.def.params.length; i += 1) {
      var p = rec.def.params[i];
      var v = a[p.name] === undefined ? p.default : a[p.name];
      if (v === undefined || v === null || v === '') {
        if (p.required) { throw new Error('ناقص باراميتر: ' + p.name); }
        continue;
      }
      if (p.type === 'number') {
        v = Number(v);
        if (!isFinite(v)) { throw new Error('الباراميتر ' + p.name + ' لازم رقم'); }
        if (p.min !== undefined) { v = Math.max(Number(p.min), v); }
        if (p.max !== undefined) { v = Math.min(Number(p.max), v); }
      } else if (p.type === 'boolean') { v = !!v; }
      else if (p.type === 'enum') {
        v = String(v);
        if (p.values.indexOf(v) < 0) { throw new Error('الباراميتر ' + p.name + ' لازم واحد من: ' + p.values.join('، ')); }
      } else { v = cleanText(v, p.maxLen || 200); }
      env[p.name] = v;
    }
    return env;
  }
  /* host.call(name,args) بينفذ بدائية من القايمة (الصفحة بتوصله بـrunTool).
     host.confirmEffect(effect) لازم يرجع true/false من كارت تأكيد حقيقي،
     وبيتنادى قبل كل أثر، كل مرة، من غير أي تذكّر لموافقة قديمة.
     effect = {kind:'state',key,from,to} أو {kind:'primitive',tool,args}.
     الرفض بيرمي خطأ __composeDeclined شايل اللي اتنفذ خلاص في نفس التشغيل.
     الحالة بتتكتب مرة واحدة في الآخر، لو التنفيذ نجح كله — مفيش نص-نص. */
  async function run(name, args, host, opts) {
    /* dry صريح: تجربة في الصندوق بدل التنفيذ. الافتراضي زي ما هو بالحرف. */
    if (opts && opts.dry) {
      var t = await trial(name, args, { read: opts.read, expect: opts.expect });
      if (!t.ok) { throw new Error(t.why); }
      return t.text + ' (تجربة)';
    }
    var rec = byDecl(name);
    if (!rec) { return undefined; }
    /* التعريف اللي اتحفظ هو اللي يتنفّذ: تعديل في التخزين بعد الحفظ = وقف،
       مش تشغيل نسخة تانية من ورا فتحي. */
    /* مفيش بصمة = مش متحقَّق منها، وده مش أقل خطر من بصمة غلط: الاتنين وقف. */
    if (rec.fp !== fingerprint(rec.def)) {
      throw new Error('تعريف الأداة مش مطابق لبصمته — مش هشغّلها');
    }
    var env = coerceParams(rec, args);
    var st = stateOf(rec.id);
    /* المهلة قابلة للحقن من اللي بينادي (تست بيقيسها بمللي ثانية)، والافتراضي ثابت. */
    var deadlineMs = (opts && Number(opts.deadlineMs) > 0) ? Number(opts.deadlineMs) : DEADLINE_MS;
    var budget = { left: MAX_EXEC, t0: Date.now(), paused: 0 };
    var done = [];
    /* تغييرات الحالة المتجمّعة: الموافقة عليها كارت واحد بعد الخطوات، قبل أي كتابة. */
    var pending = [];
    async function confirm(effect) {
      if (!host || typeof host.confirmEffect !== 'function') {
        throw new Error('مفيش تأكيد متاح، فالأثر مش هيتنفذ');
      }
      var t0 = Date.now();
      var ok = await host.confirmEffect(effect);
      budget.paused += Date.now() - t0; /* وقت قرار فتحي مش وقت تشغيل */
      if (!ok) {
        var e = new Error('فتحي رفض الأثر');
        e.__composeDeclined = true;
        e.effect = effect;
        e.done = done.slice();
        throw e;
      }
    }
    async function exec(steps) {
      for (var i = 0; i < steps.length; i += 1) {
        if (--budget.left < 0) { throw new Error('الأداة عدت حد الخطوات'); }
        if (Date.now() - budget.t0 - budget.paused > deadlineMs) {
          throw new Error('الأداة خدت وقت طويل ووقفت');
        }
        var s = steps[i];
        if (s.op === 'let') { env[s.as] = evalExpr(s.value, env); }
        else if (s.op === 'today') { env[s.as] = todayObj(); }
        else if (s.op === 'state_get') {
          env[s.as] = s.key in st ? st[s.key]
            : s.default !== undefined ? evalExpr(s.default, env) : null;
        }
        else if (s.op === 'state_set') {
          /* التغيير بيتحسب هنا، لكن الموافقة بتتجمّع: كارت واحد لكل تغييرات التشغيل،
             قبل أي كتابة. القيمة القديمة بتتسجل أول مرة بس، عشان لو نفس المفتاح اتغيّر
             مرتين في التشغيل الكارت يقول من إيه (القديمة الحقيقية) لإيه (الأخيرة). */
          var val = evalExpr(s.value, env);
          var hit = -1;
          for (var pi = 0; pi < pending.length; pi += 1) {
            if (pending[pi].key === s.key) { hit = pi; break; }
          }
          if (hit >= 0) {
            /* نفس المفتاح اتغيّر تاني: الكارت بيفضل سطر واحد — من القديمة الحقيقية لآخر قيمة. */
            pending[hit].to = val;
          } else {
            pending.push({ key: s.key, from: s.key in st ? st[s.key] : null, to: val });
          }
          st[s.key] = val;
          done.push({ kind: 'state', key: s.key });
        }
        else if (s.op === 'if') {
          var r = await exec(truthy(evalExpr(s.cond, env)) ? s.then : (s.else || []));
          if (r !== undefined) { return r; }
        }
        else if (s.op === 'call') {
          if (!PRIMITIVES[s.tool] || !host || typeof host.call !== 'function') {
            throw new Error('البدائية «' + s.tool + '» مش متاحة');
          }
          var ca = {};
          Object.keys(s.args).forEach(function (k) { ca[k] = evalExpr(s.args[k], env); });
          if (effectOf(s.tool, ca) === 'write') {
            await confirm({ kind: 'primitive', tool: s.tool, args: ca });
          }
          var out = await host.call(s.tool, ca);
          if (effectOf(s.tool, ca) === 'write') { done.push({ kind: 'primitive', tool: s.tool }); }
          if (s.as) { env[s.as] = out; }
        }
        else if (s.op === 'return') { return evalExpr(s.value, env); }
      }
      return undefined;
    }
    var result = await exec(rec.def.steps);
    /* كارت واحد لكل تغييرات الحالة في التشغيل ده. الرفض هنا = مفيش كتابة خالص،
       لأن writeState لسه ما اتناداتش والحالة المحفوظة مالمستش. */
    if (pending.length) {
      await confirm({ kind: 'state_batch', changes: pending.slice() });
    }
    if (!writeState(rec.id, st)) { throw new Error('حالة الأداة كبرت عن الحد وما اتحفظتش'); }
    rec.runs = (rec.runs || 0) + 1;
    save(all().map(function (r) { return r.id === rec.id ? rec : r; }));
    var text = result === undefined ? 'تمام.' : String(result);
    return text.length > MAX_RESULT ? text.slice(0, MAX_RESULT) + '…' : text;
  }

  /* ===== تجربة في الصندوق (dry run) =====
     نفس الـsteps بتتاخد على **نسخة** من الحالة. كل نداء بدائية بيترد عليه من
     صندوق: القراءة بتتجاوب من opts.read لو اللي بينادي باعته (دالة قراءة بس)،
     والكتابة بترجع نص «تم (تجربة)» — مفيش تنفيذ حقيقي.
     مفيش writeState، مفيش save، مفيش confirmEffect، مفيش شبكة ومفيش ملف.
     opts.expect (اختياري، من اللي بينادي مش من التعريف): الناتج لازم يحتويه.
     بترجع {ok, text, why, steps, simulated, state}. */
  async function trial(nameOrDef, args, opts) {
    opts = opts || {};
    var rec = null, def = null;
    if (typeof nameOrDef === 'string') {
      rec = byDecl(nameOrDef);
      if (!rec) { return { ok: false, why: 'الأداة «' + nameOrDef + '» مش موجودة', steps: [], simulated: [] }; }
      if (rec.fp !== fingerprint(rec.def)) {
        return { ok: false, why: 'تعريف الأداة مش مطابق لبصمته', steps: [], simulated: [] };
      }
      def = rec.def;
    } else {
      var vr;
      try { vr = validate(nameOrDef); } catch (e5) { vr = { ok: false, why: e5.message }; }
      if (!vr.ok) { return { ok: false, why: vr.why, steps: [], simulated: [] }; }
      def = vr.def;
    }
    var trace = [], simulated = [];
    var env, st;
    try { env = coerceParams({ def: def }, args); }
    catch (e) { return { ok: false, why: e.message, steps: trace, simulated: simulated }; }
    var base = rec ? stateOf(rec.id) : {};
    try { st = JSON.parse(JSON.stringify(base)); } catch (e2) { st = {}; }
    if (!isObj(st)) { st = {}; }
    var budget = { left: MAX_EXEC, t0: Date.now() };
    function sandboxCall(tool, ca) {
      var eff = effectOf(tool, ca);
      if (eff === 'read' && typeof opts.read === 'function') {
        try { return opts.read(tool, ca); } catch (e3) { return '(تجربة) ' + tool; }
      }
      simulated.push({ tool: tool, effect: eff });
      return eff === 'read' ? '(تجربة) ' + tool : 'تم (تجربة): ' + tool;
    }
    async function exec(steps) {
      for (var i = 0; i < steps.length; i += 1) {
        if (--budget.left < 0) { throw new Error('الأداة عدت حد الخطوات'); }
        if (Date.now() - budget.t0 > DEADLINE_MS) { throw new Error('الأداة خدت وقت طويل ووقفت'); }
        var s = steps[i];
        trace.push(s.op);
        if (s.op === 'let') { env[s.as] = evalExpr(s.value, env); }
        else if (s.op === 'today') { env[s.as] = todayObj(); }
        else if (s.op === 'state_get') {
          env[s.as] = s.key in st ? st[s.key]
            : s.default !== undefined ? evalExpr(s.default, env) : null;
        }
        else if (s.op === 'state_set') {
          st[s.key] = evalExpr(s.value, env); /* على النسخة بس */
        }
        else if (s.op === 'if') {
          var r = await exec(truthy(evalExpr(s.cond, env)) ? s.then : (s.else || []));
          if (r !== undefined) { return r; }
        }
        else if (s.op === 'call') {
          if (!PRIMITIVES[s.tool]) { throw new Error('البدائية «' + s.tool + '» مش متاحة'); }
          var ca = {};
          Object.keys(s.args).forEach(function (k) { ca[k] = evalExpr(s.args[k], env); });
          var out = sandboxCall(s.tool, ca);
          if (s.as) { env[s.as] = out; }
        }
        else if (s.op === 'return') { return evalExpr(s.value, env); }
      }
      return undefined;
    }
    var result;
    try { result = await exec(def.steps); }
    catch (e4) { return { ok: false, why: 'التجربة وقفت: ' + e4.message, steps: trace, simulated: simulated }; }
    var text = result === undefined ? 'تمام.' : String(result);
    if (text.length > MAX_RESULT) { text = text.slice(0, MAX_RESULT) + '…'; }
    if (opts.expect) {
      var want = String(opts.expect);
      if (text.indexOf(want) < 0) {
        return { ok: false, why: 'الناتج التجريبي مش فيه «' + want + '» — الناتج: ' + text,
          text: text, steps: trace, simulated: simulated };
      }
    }
    if (!text.trim()) { return { ok: false, why: 'التجربة رجّعت نتيجة فاضية', text: text, steps: trace, simulated: simulated }; }
    return { ok: true, text: text, steps: trace, simulated: simulated, state: st };
  }

  root.NovaCompose = {
    TOOLS_KEY: TOOLS_KEY, MAX_TOOLS: MAX_TOOLS, PRIMITIVES: PRIMITIVES,
    validate: validate, define: define, remove: remove, list: all,
    localDeclarations: localDeclarations, localRouteHits: localRouteHits,
    kindOf: kindOf, effectOf: effectOf,
    byDecl: byDecl, declName: declName, run: run, trial: trial, stateOf: stateOf,
    fingerprint: fingerprint
  };
})(typeof window !== 'undefined' ? window : globalThis);
