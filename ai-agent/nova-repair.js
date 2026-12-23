/* nova-repair.js — كشف المشاكل، اقتراح وصفة إصلاح، وتطبيقها بتأكيد. مسودة مستقلة، مش مربوطة بحاجة.
 *
 * ثلاث قواعد الملف كلها:
 *  ١. الكشف والاقتراح مابيعملوش حاجة. مفيش أثر غير في apply، وapply بيحتاج confirm === true
 *     في نفس النداء — مفيش موافقة محفوظة، والتأكيد القديم ما بيفتحش وصفة تانية.
 *  ٢. الوصفات ثابتة (٣ بس) ومكتوبة هنا، مش مولّدة. كل وصفة ليها **دليل** لازم يتحقق قبل أي خطوة:
 *     لو الدليل مش موجود أو مش كافي، الوصفة ما بتشتغلش خالص — وده مش خطأ، ده الرفض الصح.
 *  ٣. بعد الخطوات **تحقق** إلزامي. لو التحقق فشل، الوصفة بترجع (rollback) والنتيجة فشل، مش نجاح.
 *
 * الملف ما بيعرفش يعمل أثر بنفسه: كل خطوة بتتنفذ عن طريق host.do(op, args). من غير host،
 * مفيش تنفيذ. ومفيش هنا تنفيذ كود حر ولا عملية بره القايمة.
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
    quarantine:       { effect: 'move' },     /* زح ملف تالف جانبًا بدل مسحه (عشان الرجوع) */
    unquarantine:     { effect: 'move' },     /* رجّع الملف المزحوط مكانه */
    ask_owner:        { effect: 'none' }      /* مش إصلاح: بيقترح يسأل فتحي */
  };

  /* عمليات التحقق: بترجع نص بيتقارن بـexpect. مالهاش أثر. */
  var VERIFY_OPS = {
    stat_download: true,
    read_flag: true,
    stat_pack: true
  };

  var MAX_STEPS = 6;
  var HEX64 = /^[0-9a-f]{64}$/;

  /* ===== الكشف =====
     بياخد ملاحظات وبيرجع مشاكل. pure: مابتلمسش أي حالة ومابتعدّلش المدخلات.
     الدليل بيتنقل زي ما هو في evidence، لأن الوصفة بتقرر منه. */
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
          'البايتات اللي نزلت هي نقطة الاستكمال، فالإصلاح إكمال مش بداية من الأول.',
          'medium', { got: Number(o.got || 0), want: Number(o.want || 0) });
      }
      if (o.kind === 'pack' && o.state === 'bad_hash') {
        add('pack_bad_hash', 'حزمة بصمتها مش مطابقة',
          'الملف اللي على الجهاز مش اللي المفروض. بيتزح جانبًا (مش بيتمسح) والتنزيل بيبدأ من الأول.',
          'high', { id: o.id || null, got_sha: o.got_sha || null, want_sha: o.want_sha || null });
      }
      if (o.kind === 'setting' && o.state === 'invalid') {
        add('setting_invalid', 'إعداد بقيمة مش مسموحة',
          'القيمة الحالية بره القايمة المسموحة. الإصلاح يرجّع القيمة الافتراضية، والرجوع بيرجّع القديمة.',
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
     كل وصفة: evidence (بترجع سبب الرفض أو null)، build (بتبني الوصفة من الدليل)،
     وخطوات محدودة + تحقق + رجوع. مفيش وصفة بتتعمل من غير دليل. */
  var RECIPES = [
    {
      code: 'download_partial',
      evidence: function (f) {
        var e = f.evidence || {};
        var got = Number(e.got), want = Number(e.want);
        if (!isFinite(got) || !isFinite(want)) return 'مفيش أرقام للتنزيل (got/want)';
        if (got <= 0) return 'مفيش بايت نزل، فمش تنزيل ناقص';
        if (want <= got) return 'الدليل مش بيقول إن التنزيل ناقص';
        return null;
      },
      build: function (f) {
        var e = f.evidence;
        return {
          code: 'download_partial',
          title_ar: 'إكمال التنزيل من اللي نزل',
          steps: [{ op: 'retry_download', args: { from: Number(e.got) } }],
          verify: { op: 'stat_download', args: {}, expect: 'complete' },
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
          verify: { op: 'stat_pack', args: { id: e.id }, expect: 'ok_hash' },
          rollback: [
            { op: 'discard_download', args: {} },
            { op: 'unquarantine', args: { id: e.id } }
          ]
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
          verify: { op: 'read_flag', args: { key: e.key }, expect: String(e.fallback) },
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
    if (!recipe.verify || typeof recipe.verify !== 'object') return 'الوصفة مفيهاش تحقق';
    if (!VERIFY_OPS[recipe.verify.op]) return 'عملية تحقق مش معروفة: ' + recipe.verify.op;
    if (typeof recipe.verify.expect !== 'string') return 'التحقق من غير قيمة متوقعة';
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

  /* ===== التطبيق =====
     تأكيد صريح في نفس النداء + أدوات متاحة. بعد الخطوات تحقق إلزامي؛ فشل التحقق =
     رجوع + نتيجة فشل. */
  async function apply(recipe, host, opts) {
    opts = opts || {};
    var why = checkRecipe(recipe);
    if (why) return { ok: false, why: why, done: [], verified: false, rolledBack: false };
    if (opts.confirm !== true) {
      return { ok: false, why: 'محتاج تأكيد فتحي على الوصفة دي قبل أي خطوة', done: [], verified: false, rolledBack: false };
    }
    if (!host || typeof host.do !== 'function') {
      return { ok: false, why: 'مفيش أدوات متاحة، فالوصفة مش هتتنفذ', done: [], verified: false, rolledBack: false };
    }

    var ran = await runSteps(recipe.steps, host);
    if (!ran.ok) {
      var rbFail = await rollback(recipe, host);
      return { ok: false, why: ran.why, done: ran.done, verified: false,
        rolledBack: rbFail.ok, rollback: rbFail };
    }

    var seen;
    try {
      seen = await host.do(recipe.verify.op, recipe.verify.args || {});
    } catch (e) {
      seen = 'error:' + String((e && e.message) || e);
    }
    if (String(seen) !== recipe.verify.expect) {
      var rb = await rollback(recipe, host);
      return { ok: false, done: ran.done, verified: false, rolledBack: rb.ok, rollback: rb,
        why: 'التحقق فشل: النتيجة «' + String(seen) + '» مش «' + recipe.verify.expect + '»' };
    }
    return { ok: true, done: ran.done, verified: true, rolledBack: false };
  }

  async function rollback(recipe, host) {
    var steps = Array.isArray(recipe.rollback) ? recipe.rollback : [];
    if (steps.length === 0) return { ok: false, done: [], why: 'الوصفة دي مفيهاش رجوع' };
    var r = await runSteps(steps, host);
    return { ok: r.ok, done: r.done, why: r.ok ? null : r.why };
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

  root.NovaRepair = {
    OPS: OPS, VERIFY_OPS: VERIFY_OPS, MAX_STEPS: MAX_STEPS, RECIPES: RECIPES,
    detect: detect, propose: propose, checkRecipe: checkRecipe, apply: apply, run: run
  };
})(typeof window !== 'undefined' ? window : globalThis);
