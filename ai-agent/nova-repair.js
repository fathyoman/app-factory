/* nova-repair.js — كشف المشاكل، اقتراح وصفة إصلاح، وتطبيقها بتأكيد. مسودة مستقلة، مش مربوطة بحاجة.
 *
 * أربع قواعد الملف كلها:
 *  ١. الكشف والاقتراح مابيعملوش حاجة. مفيش أثر غير في apply، وapply بيحتاج confirm === true
 *     في نفس النداء — مفيش موافقة محفوظة، والتأكيد القديم ما بيفتحش وصفة تانية.
 *  ٢. الوصفات ثابتة (٣ بس) ومكتوبة هنا، مش مولّدة. كل وصفة ليها **دليل** لازم يتحقق قبل أي خطوة.
 *  ٣. التحقق **قياس على الملف نفسه** من واجهة موثوقة (trusted)، مش حالة نصية من الـhost العام.
 *     الـhost هو اللي نزّل، فشهادته على نفسها مش إثبات. من غير الواجهة الموثوقة الوصفة تفشل.
 *  ٤. أي فشل — خطوة أو تحقق أو تفعيل — بيرجّع الوصفة، والنتيجة فشل مش نجاح.
 *
 * ومفيش عملية بترجّع ملفًا تالفًا لمسار التشغيل: العملية دي مش موجودة في القايمة أصلًا.
 */
(function (root) {
  'use strict';

  /* العمليات المسموح للوصفة إنها تستخدمها. أي op بره القايمة = الوصفة مرفوضة كوحدة،
     مش الخطوة الغريبة بس: وصفة نصفها اتنفذ أسوأ من وصفة ما اتنفذتش. */
  var OPS = {
    retry_download:   { effect: 'network' },  /* إعادة/إكمال تنزيل */
    abort_download:   { effect: 'none' },     /* إلغاء التنزيل الشغال، والملف الجزئي بيفضل زي ما هو */
    discard_download: { effect: 'delete' },   /* شيل اللي نزل جديد في محاولة فاشلة */
    set_flag:         { effect: 'state' },    /* كتابة مفتاح إعداد معروف بقيمة مسموحة */
    quarantine:       { effect: 'move' },     /* زح ملف تالف لمكان الحجر — ومفيش عملية بترجّعه */
    ask_owner:        { effect: 'none' }      /* مش إصلاح: بيقترح يسأل فتحي */
  };

  /* أنواع التحقق: قياس ملف، أو قراءة إعداد. الاتنين من الواجهة الموثوقة، مش من الـhost. */
  var VERIFY_KINDS = { file: true, flag: true };

  var MAX_STEPS = 6;
  var HEX64 = /^[0-9a-f]{64}$/;

  /* ===== الكشف =====
     بياخد ملاحظات وبيرجع مشاكل. pure: مابتلمسش أي حالة ومابتعدّلش المدخلات.
     الدليل بيتنقل زي ما هو في evidence، لأن الوصفة بتقرر منه — والتحقق بياخد تعريفه الموثوق
     (المسار والحجم والبصمة) من نفس الدليل، مش من الـhost. */
  function detect(obs) {
    var list = Array.isArray(obs) ? obs : [];
    var out = [];
    function add(code, titleAr, whyAr, severity, evidence) {
      out.push({ code: code, title_ar: titleAr, why_ar: whyAr, severity: severity, evidence: evidence || null });
    }
    for (var i = 0; i < list.length; i += 1) {
      var o = list[i] || {};
      if (o.kind === 'download' && o.state === 'stopped') {
        add('download_partial', 'تنزيل وقف في النص',
          'البايتات اللي نزلت هي نقطة الاستكمال. الإصلاح يكمل، والتحقق بيقيس الملف نفسه.',
          'medium', {
          got: Number(o.got || 0), want: Number(o.want || 0),
          path: o.path || null, sha256: o.sha256 || null, target: o.target || null
        });
      }
      if (o.kind === 'pack' && o.state === 'bad_hash') {
        add('pack_bad_hash', 'حزمة بصمتها مش مطابقة',
          'الملف بيتزح للحجر ومابيرجعش لمسار التشغيل. التنزيل بيبدأ من الأول، والتحقق بيقيس الجديد.',
          'high', {
          id: o.id || null, got_sha: o.got_sha || null, want_sha: o.want_sha || null,
          path: o.path || null, size: Number(o.size || 0), target: o.target || null
        });
      }
      if (o.kind === 'setting' && o.state === 'invalid') {
        add('setting_invalid', 'إعداد بقيمة مش مسموحة',
          'القيمة الحالية بره القايمة المسموحة. الإصلاح يرجّع الافتراضي، والقراءة من الواجهة الموثوقة.',
          'medium', {
          key: o.key || null, value: o.value, fallback: o.fallback,
          allowed: Array.isArray(o.allowed) ? o.allowed.slice() : null
        });
      }
      if (o.kind === 'tool' && o.state === 'failed_twice') {
        add('tool_failing', 'أداة بتفشل مرتين ورا بعض',
          'الفشل المتكرر غالبًا مدخل غلط مش عطل. مفيش وصفة تلقائية له، الأنسب سؤال فتحي.',
          'low', { tool: o.name || null });
      }
    }
    return out;
  }

  /* ===== الوصفات الثابتة =====
     كل وصفة: evidence (سبب الرفض أو null)، build (بتبني الوصفة من الدليل)، وخطوات محدودة
     + تحقق بالقياس + تفعيل موثوق (لو الوصفة بتفعّل حاجة) + رجوع. */
  var RECIPES = [
    {
      code: 'download_partial',
      evidence: function (f) {
        var e = f.evidence || {};
        var got = Number(e.got), want = Number(e.want);
        if (!isFinite(got) || !isFinite(want)) return 'مفيش أرقام للتنزيل (got/want)';
        if (got <= 0) return 'مفيش بايت نزل، فمش تنزيل ناقص';
        if (want <= got) return 'الدليل مش بيقول إن التنزيل ناقص';
        if (!e.path || typeof e.path !== 'string') return 'مفيش مسار للملف المطلوب قياسه';
        if (!HEX64.test(String(e.sha256 || ''))) return 'مفيش بصمة موثوقة في تعريف الحزمة';
        if (!e.target || typeof e.target !== 'string') return 'مفيش مسار تفعيل موثوق';
        return null;
      },
      build: function (f) {
        var e = f.evidence;
        return {
          code: 'download_partial',
          title_ar: 'إكمال التنزيل من اللي نزل',
          steps: [{ op: 'retry_download', args: { from: Number(e.got) } }],
          verify: { kind: 'file', path: e.path, size: Number(e.want), sha256: String(e.sha256) },
          activate: { id: null, path: e.path, target: e.target },
          rollback: [{ op: 'abort_download', args: {} }]
        };
      }
    },
    {
      code: 'pack_bad_hash',
      evidence: function (f) {
        var e = f.evidence || {};
        if (!e.id || typeof e.id !== 'string') return 'مفيش معرّف حزمة';
        if (!HEX64.test(String(e.got_sha || ''))) return 'مفيش بصمة مقيسة للملف اللي على الجهاز';
        if (!HEX64.test(String(e.want_sha || ''))) return 'مفيش بصمة متوقعة';
        if (e.got_sha === e.want_sha) return 'البصمتين متطابقتين، فمفيش تلف';
        if (!e.path || typeof e.path !== 'string') return 'مفيش مسار للملف الجديد اللي هيتقاس';
        if (!(Number(e.size) > 0)) return 'مفيش حجم متوقع للحزمة';
        if (!e.target || typeof e.target !== 'string') return 'مفيش مسار تفعيل موثوق';
        return null;
      },
      build: function (f) {
        var e = f.evidence;
        return {
          code: 'pack_bad_hash',
          title_ar: 'زح الحزمة التالفة وتنزيلها من الأول',
          steps: [
            { op: 'quarantine', args: { id: e.id } },
            { op: 'retry_download', args: { from: 0 } }
          ],
          verify: { kind: 'file', path: e.path, size: Number(e.size), sha256: String(e.want_sha) },
          activate: { id: e.id, path: e.path, target: e.target },
          /* الرجوع **مافيهوش** رجوع للملف المزحوط: اللي بصمته غلط يفضل في الحجر. */
          rollback: [{ op: 'discard_download', args: {} }]
        };
      }
    },
    {
      code: 'setting_invalid',
      evidence: function (f) {
        var e = f.evidence || {};
        if (!e.key || typeof e.key !== 'string') return 'مفيش اسم إعداد';
        if (!Array.isArray(e.allowed) || e.allowed.length === 0) return 'مفيش قايمة قيم مسموحة';
        if (e.allowed.indexOf(e.fallback) < 0) return 'القيمة الافتراضية مش من القيم المسموحة';
        if (e.value === e.fallback) return 'القيمة الحالية هي الافتراضية، فمفيش عطل';
        return null;
      },
      build: function (f) {
        var e = f.evidence;
        return {
          code: 'setting_invalid',
          title_ar: 'إرجاع الإعداد لقيمته الافتراضية',
          steps: [{ op: 'set_flag', args: { key: e.key, value: e.fallback } }],
          verify: { kind: 'flag', key: e.key, value: String(e.fallback) },
          rollback: [{ op: 'set_flag', args: { key: e.key, value: e.value } }]
        };
      }
    }
  ];

  /* ===== الاقتراح =====
     بيرجع وصفة أو سبب إن مفيش وصفة. مابينفذش حاجة، ومابيغيّرش المشكلة. */
  function propose(finding) {
    if (!finding || typeof finding.code !== 'string') {
      return { ok: false, why: 'مفيش مشكلة معروفة أقترح عليها' };
    }
    for (var i = 0; i < RECIPES.length; i += 1) {
      if (RECIPES[i].code !== finding.code) continue;
      var why = RECIPES[i].evidence(finding);
      if (why) return { ok: false, why: 'الدليل مش كافي، فمفيش وصفة: ' + why };
      return { ok: true, recipe: RECIPES[i].build(finding) };
    }
    return { ok: false, why: 'المشكلة دي مفيش لها وصفة معروفة' };
  }

  /* الوصفة سليمة؟ بيرجع سبب الرفض أو null. */
  function checkRecipe(recipe) {
    if (!recipe || typeof recipe !== 'object') return 'الوصفة مش كائن';
    if (!Array.isArray(recipe.steps) || recipe.steps.length === 0) return 'الوصفة مفيهاش خطوات';
    if (recipe.steps.length > MAX_STEPS) return 'الوصفة أطول من الحد';
    var i, s;
    for (i = 0; i < recipe.steps.length; i += 1) {
      s = recipe.steps[i];
      if (!s || typeof s.op !== 'string') return 'خطوة من غير عملية';
      if (!OPS[s.op]) return 'عملية مش مسموحة في وصفة: ' + s.op;
      if (s.args !== undefined && (s.args === null || typeof s.args !== 'object')) return 'وسائط خطوة مش كائن';
    }
    var v = recipe.verify;
    if (!v || typeof v !== 'object') return 'الوصفة مفيهاش تحقق';
    if (!VERIFY_KINDS[v.kind]) return 'نوع تحقق مش معروف: ' + String(v.kind);
    if (v.kind === 'file') {
      if (!v.path || typeof v.path !== 'string') return 'التحقق من غير مسار ملف';
      if (!(Number(v.size) > 0)) return 'التحقق من غير حجم متوقع';
      if (!HEX64.test(String(v.sha256 || ''))) return 'التحقق من غير بصمة موثوقة';
    } else {
      if (!v.key || typeof v.key !== 'string') return 'تحقق الإعداد من غير مفتاح';
      if (typeof v.value !== 'string') return 'تحقق الإعداد من غير قيمة متوقعة';
    }
    if (recipe.activate !== undefined) {
      if (!recipe.activate || typeof recipe.activate !== 'object') return 'التفعيل مش كائن';
      if (!recipe.activate.path || typeof recipe.activate.path !== 'string') return 'التفعيل من غير مسار';
      if (!recipe.activate.target || typeof recipe.activate.target !== 'string') return 'التفعيل من غير مسار هدف';
    }
    if (recipe.rollback !== undefined) {
      if (!Array.isArray(recipe.rollback)) return 'الرجوع مش قايمة';
      if (recipe.rollback.length > MAX_STEPS) return 'الرجوع أطول من الحد';
      for (i = 0; i < recipe.rollback.length; i += 1) {
        s = recipe.rollback[i];
        if (!s || typeof s.op !== 'string') return 'خطوة رجوع من غير عملية';
        if (!OPS[s.op]) return 'عملية مش مسموحة في الرجوع: ' + s.op;
        if (s.args !== undefined && (s.args === null || typeof s.args !== 'object')) return 'وسائط رجوع مش كائن';
      }
    }
    return null;
  }

  async function runSteps(steps, host) {
    var done = [];
    for (var i = 0; i < steps.length; i += 1) {
      var s = steps[i];
      try {
        var out = await host.do(s.op, s.args || {});
        done.push({ op: s.op, ok: true, out: out === undefined ? null : out });
      } catch (e) {
        var why = String((e && e.message) || e);
        done.push({ op: s.op, ok: false, why: why });
        return { ok: false, why: 'الخطوة «' + s.op + '» فشلت: ' + why, done: done };
      }
    }
    return { ok: true, done: done };
  }

  async function rollback(recipe, host) {
    var steps = Array.isArray(recipe.rollback) ? recipe.rollback : [];
    if (steps.length === 0) return { ok: false, done: [], why: 'الوصفة دي مفيهاش رجوع' };
    var r = await runSteps(steps, host);
    return { ok: r.ok, done: r.done, why: r.ok ? null : r.why };
  }

  /* القياس الموثوق. بيرجع {ok:true, size, sha256} أو {ok:false, why}. */
  async function measureFile(trusted, path) {
    if (!trusted || typeof trusted.measure !== 'function') {
      return { ok: false, why: 'مفيش واجهة قياس موثوقة، فالتحقق مش ممكن' };
    }
    var m;
    try { m = await trusted.measure(path); } catch (e) {
      return { ok: false, why: 'القياس وقع: ' + String((e && e.message) || e) };
    }
    if (!m || typeof m !== 'object') return { ok: false, why: 'القياس رجع من غير نتيجة' };
    var size = Number(m.size), sha = String(m.sha256 || '');
    if (!(size >= 0) || !HEX64.test(sha)) return { ok: false, why: 'القياس رجع من غير حجم وبصمة صالحين' };
    return { ok: true, size: size, sha256: sha };
  }

  /* ===== التطبيق =====
     تأكيد صريح + أدوات + واجهة موثوقة. الترتيب: خطوات → قياس → تفعيل.
     التفعيل مابيتناداش أبدًا قبل ما القياس يطابق التعريف الموثوق. */
  async function apply(recipe, host, opts) {
    opts = opts || {};
    var base = { ok: false, done: [], verified: false, activated: false, rolledBack: false };
    var why = checkRecipe(recipe);
    if (why) { base.why = why; return base; }
    if (opts.confirm !== true) {
      base.why = 'محتاج تأكيد فتحي على الوصفة دي قبل أي خطوة';
      return base;
    }
    if (!host || typeof host.do !== 'function') {
      base.why = 'مفيش أدوات متاحة، فالوصفة مش هتتنفذ';
      return base;
    }

    var ran = await runSteps(recipe.steps, host);
    base.done = ran.done;
    if (!ran.ok) {
      var rbFail = await rollback(recipe, host);
      base.why = ran.why;
      base.rolledBack = rbFail.ok;
      base.rollback = rbFail;
      return base;
    }

    /* التحقق: قياس حقيقي، مش نص من الـhost. */
    var v = recipe.verify;
    if (v.kind === 'file') {
      var m = await measureFile(opts.trusted, v.path);
      if (!m.ok) {
        var rb1 = await rollback(recipe, host);
        base.why = 'التحقق مش ممكن: ' + m.why;
        base.rolledBack = rb1.ok;
        base.rollback = rb1;
        return base;
      }
      if (m.size !== Number(v.size) || m.sha256 !== v.sha256) {
        var rb2 = await rollback(recipe, host);
        base.why = 'التحقق فشل: المقيس (' + m.size + ' بايت، ' + m.sha256.slice(0, 12) +
          '…) مش المطلوب (' + v.size + ' بايت، ' + v.sha256.slice(0, 12) + '…)';
        base.rolledBack = rb2.ok;
        base.rollback = rb2;
        return base;
      }
    } else {
      if (!opts.trusted || typeof opts.trusted.readFlag !== 'function') {
        var rb3 = await rollback(recipe, host);
        base.why = 'التحقق مش ممكن: مفيش واجهة قراءة موثوقة';
        base.rolledBack = rb3.ok;
        base.rollback = rb3;
        return base;
      }
      var seen;
      try { seen = String(await opts.trusted.readFlag(v.key)); } catch (e) {
        seen = 'error:' + String((e && e.message) || e);
      }
      if (seen !== v.value) {
        var rb4 = await rollback(recipe, host);
        base.why = 'التحقق فشل: القيمة المقروءة «' + seen + '» مش «' + v.value + '»';
        base.rolledBack = rb4.ok;
        base.rollback = rb4;
        return base;
      }
    }
    base.verified = true;

    /* التفعيل: بس بعد تحقق ناجح، وبس من الواجهة الموثوقة. */
    if (recipe.activate) {
      if (!opts.trusted || typeof opts.trusted.activate !== 'function') {
        var rb5 = await rollback(recipe, host);
        base.why = 'مفيش تفعيل موثوق، فمفيش تفعيل';
        base.rolledBack = rb5.ok;
        base.rollback = rb5;
        return base;
      }
      try {
        await opts.trusted.activate({
          id: recipe.activate.id === undefined ? null : recipe.activate.id,
          path: recipe.activate.path,
          target: recipe.activate.target,
          size: v.kind === 'file' ? Number(v.size) : null,
          sha256: v.kind === 'file' ? v.sha256 : null
        });
        base.activated = true;
      } catch (e) {
        var rb6 = await rollback(recipe, host);
        base.why = 'التفعيل فشل: ' + String((e && e.message) || e);
        base.rolledBack = rb6.ok;
        base.rollback = rb6;
        return base;
      }
    }
    base.ok = true;
    return base;
  }

  /* تشغيل كامل: كشف، اقتراح، وتطبيق لو اتأكد. بيرجع التقرير في كل الحالات. */
  async function run(obs, host, opts) {
    opts = opts || {};
    var findings = detect(obs);
    var reports = [];
    for (var i = 0; i < findings.length; i += 1) {
      var f = findings[i];
      var p = propose(f);
      if (!p.ok) { reports.push({ finding: f, proposed: null, why: p.why, applied: null }); continue; }
      if (opts.confirm !== true) { reports.push({ finding: f, proposed: p.recipe, applied: null }); continue; }
      reports.push({ finding: f, proposed: p.recipe, applied: await apply(p.recipe, host, opts) });
    }
    return { findings: findings.length, reports: reports };
  }

  /* ===== trusted حقيقي على ملفات =====
     الموديل بيعرّف الواجهة (measure / readFlag / activate)، والتنفيذ هنا بيشتغل على ملفات فعلية
     عبر io محقون (size, sha256, copy, exists, remove, move, readFlag).

     إغلاق نافذة آخر-قياس/نقل: التفعيل مابيعيدش فتح المصدر بعد القياس.
       ١. stage: بينسخ المصدر لملف تجهيز معزول **ويقيس ملف التجهيز** ويقارنه بالقياس المطلوب.
       ٢. commit: بينقل ملف التجهيز (نفس الأثر اللي اتقاس) نقلة واحدة، وبعد النقل بيقيس النسخة
          المنقولة نفسها. أي اختلاف = الجديد بيتشال والقديم بيرجع.
     يعني لو حد بدّل الملف بين آخر قياس والنقل، النقل نفسه بيفشل. */
  function fileTrusted(io) {
    if (!io || typeof io.size !== 'function' || typeof io.sha256 !== 'function' ||
        typeof io.copy !== 'function' || typeof io.move !== 'function') {
      return null;
    }
    async function measure(path) {
      var size = Number(await io.size(path));
      var sha = String(await io.sha256(path));
      if (!isFinite(size) || !HEX64.test(sha)) throw new Error('قياس مش صالح');
      return { size: size, sha256: sha };
    }
    async function stage(a) {
      var staging = a.target + '.staging';
      if (io.exists && (await io.exists(staging))) await io.remove(staging);
      await io.copy(a.path, staging);
      var m = await measure(staging);
      if (Number(a.size) !== m.size || String(a.sha256) !== m.sha256) {
        await io.remove(staging);
        throw new Error('الأثر اللي هيتفعّل مش هو اللي اتقاس');
      }
      return { staging: staging, target: a.target, size: m.size, sha256: m.sha256 };
    }
    async function commit(st) {
      var hadOld = io.exists ? !!(await io.exists(st.target)) : false;
      if (hadOld) await io.move(st.target, st.target + '.old');
      try {
        await io.move(st.staging, st.target);
      } catch (e) {
        if (hadOld) { try { await io.move(st.target + '.old', st.target); } catch (e2) {} }
        throw e;
      }
      var m = await measure(st.target);
      if (m.size !== st.size || m.sha256 !== st.sha256) {
        await io.remove(st.target);
        if (hadOld) { try { await io.move(st.target + '.old', st.target); } catch (e3) {} }
        throw new Error('الملف اتغيّر بين القياس والنقل، فاتشال ورجعت النسخة القديمة');
      }
      if (hadOld && io.remove) { try { await io.remove(st.target + '.old'); } catch (e4) {} }
      return true;
    }
    return {
      measure: measure,
      readFlag: async function (key) {
        if (typeof io.readFlag !== 'function') throw new Error('مفيش قراءة إعدادات');
        return String(await io.readFlag(key));
      },
      stage: stage,
      commit: commit,
      activate: async function (a) { return commit(await stage(a)); }
    };
  }

  root.NovaRepair = {
    OPS: OPS, VERIFY_KINDS: VERIFY_KINDS, MAX_STEPS: MAX_STEPS, RECIPES: RECIPES,
    fileTrusted: fileTrusted,
    detect: detect, propose: propose, checkRecipe: checkRecipe, apply: apply, run: run
  };
})(typeof window !== 'undefined' ? window : globalThis);
