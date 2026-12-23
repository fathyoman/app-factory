/* nova-repair.js — كشف المشاكل واقتراح وصفة إصلاح. مسودة مستقلة، مش مربوطة بأي حاجة.
 *
 * القاعدة اللي الملف كله مبني عليها: **الكشف والاقتراح مابيعملوش حاجة**، والتطبيق بيحتاج
 * تأكيد صريح في نفس النداء. مفيش «موافقة محفوظة»: كل تطبيق بيسأل من جديد، والتأكيد القديم
 * ما بيفتحش وصفة تانية ولا تشغيل تاني.
 *
 * الملف ده ما بيعرفش يعمل أثر بنفسه: كل خطوة في وصفة بتتنفذ عن طريق host.do(op, args) اللي
 * بيوصله من بره. من غير host، التطبيق بيرفض. عشان كده الوصفة المقترحة ما تقدرش تعمل حاجة
 * من غير اللي بيملك الأدوات.
 */
(function (root) {
  'use strict';

  /* العمليات المسموح إن وصفة تحتويها. أي op بره القايمة = الوصفة مرفوضة كوحدة،
     مش الخطوة الغريبة بس: وصفة نصفها اتنفذ أسوأ من وصفة ما اتنفذتش. */
  var OPS = {
    retry_download: { effect: 'network' },   /* إعادة تنزيل حاجة وقفت */
    clear_cache:    { effect: 'delete' },    /* مسح كاش (بيتطلب تأكيد دايمًا) */
    set_flag:       { effect: 'state' },     /* تغيير مفتاح إعداد معروف */
    ask_owner:      { effect: 'none' }       /* مش إصلاح: بيقترح يسأل فتحي */
  };

  var MAX_STEPS = 6;

  /* ===== الكشف =====
     بياخد ملاحظات (objects) وبيرجع مشاكل. الدالة دي pure: مابتلمسش أي حالة، ومابتعدّلش
     المدخلات. كل مشكلة ليها code ثابت، لأن الرسالة العربي بتتغير والكود لأ. */
  function detect(obs) {
    var list = Array.isArray(obs) ? obs : [];
    var out = [];
    function add(code, titleAr, whyAr, severity, evidence) {
      out.push({ code: code, title_ar: titleAr, why_ar: whyAr, severity: severity,
        evidence: evidence || null });
    }
    for (var i = 0; i < list.length; i += 1) {
      var o = list[i] || {};
      /* تنزيل وقف في النص: الملف ناقص، مش تالف. الفرق بيفرق في اللي بعده. */
      if (o.kind === 'download' && o.state === 'stopped' && Number(o.got || 0) > 0 &&
          Number(o.got) < Number(o.want || 0)) {
        add('download_partial', 'تنزيل وقف في النص',
          'وصل ' + o.got + ' من ' + o.want + ' بايت. الباقي محتاج إكمال، مش بداية من الأول.',
          'medium', { got: Number(o.got), want: Number(o.want) });
      }
      /* حزمة موجودة وبصمتها غلط: إعادة المحاولة على نفس الملف مش هتنجح أبدًا. */
      if (o.kind === 'pack' && o.state === 'bad_hash') {
        add('pack_bad_hash', 'حزمة بصمتها مش مطابقة',
          'الملف اللي على الجهاز مش هو اللي المفروض. إعادة التنزيل من الأول، مش إكمال.',
          'high', { id: o.id || null });
      }
      if (o.kind === 'tool' && o.state === 'failed_twice') {
        add('tool_failing', 'أداة بتفشل مرتين ورا بعض',
          'الفشل المتكرر غالبًا مدخل غلط مش عطل. الأنسب تسأل فتحي بدل ما تعيد بنفس المدخل.',
          'low', { tool: o.name || null });
      }
      if (o.kind === 'state' && o.state === 'unreadable') {
        add('state_unreadable', 'حالة محفوظة مش مقروءة',
          'الحالة دي تالفة. مسحها بيرجّع الأداة لحالتها الأولى، ومحتاج موافقة فتحي.',
          'medium', { key: o.key || null });
      }
    }
    return out;
  }

  /* ===== الاقتراح =====
     بيرجع وصفة مقترحة أو سبب إن مفيش وصفة. مابينفذش حاجة، ومابيغيّرش المشكلة. */
  function propose(finding) {
    if (!finding || typeof finding.code !== 'string') {
      return { ok: false, why: 'مفيش مشكلة معروفة أقترح عليها' };
    }
    switch (finding.code) {
      case 'download_partial':
        return { ok: true, recipe: {
          code: finding.code,
          title_ar: 'إكمال التنزيل من اللي نزل',
          steps: [{ op: 'retry_download', args: { from: finding.evidence && finding.evidence.got } }]
        } };
      case 'pack_bad_hash':
        return { ok: true, recipe: {
          code: finding.code,
          title_ar: 'مسح الحزمة التالفة وتنزيلها من الأول',
          steps: [
            { op: 'clear_cache', args: { what: 'pack', id: finding.evidence && finding.evidence.id } },
            { op: 'retry_download', args: { from: 0 } }
          ]
        } };
      case 'state_unreadable':
        return { ok: true, recipe: {
          code: finding.code,
          title_ar: 'مسح الحالة التالفة',
          steps: [{ op: 'clear_cache', args: { what: 'state', key: finding.evidence && finding.evidence.key } }]
        } };
      case 'tool_failing':
        return { ok: true, recipe: {
          code: finding.code,
          title_ar: 'سؤال فتحي',
          steps: [{ op: 'ask_owner', args: { about: finding.evidence && finding.evidence.tool } }]
        } };
      default:
        return { ok: false, why: 'المشكلة دي مفيش لها وصفة معروفة' };
    }
  }

  /* الوصفة سليمة؟ بيرجع سبب الرفض أو null. */
  function checkRecipe(recipe) {
    if (!recipe || typeof recipe !== 'object') return 'الوصفة مش كائن';
    if (!Array.isArray(recipe.steps) || recipe.steps.length === 0) return 'الوصفة مفيهاش خطوات';
    if (recipe.steps.length > MAX_STEPS) return 'الوصفة أطول من الحد';
    for (var i = 0; i < recipe.steps.length; i += 1) {
      var s = recipe.steps[i];
      if (!s || typeof s.op !== 'string') return 'خطوة من غير عملية';
      if (!OPS[s.op]) return 'عملية مش مسموحة في وصفة: ' + s.op;
      if (s.args !== undefined && (s.args === null || typeof s.args !== 'object')) {
        return 'وسائط خطوة مش كائن';
      }
    }
    return null;
  }

  /* ===== التطبيق =====
     بيحتاج host فيه do(op,args) و تأكيد صريح في نفس النداء.
     أي فشل في خطوة بيوقف الباقي وبيرجّع اللي اتنفذ خلاص — مفيش إخفاء. */
  async function apply(recipe, host, opts) {
    opts = opts || {};
    var why = checkRecipe(recipe);
    if (why) return { ok: false, why: why, done: [] };
    if (opts.confirm !== true) {
      return { ok: false, why: 'محتاج تأكيد فتحي على الوصفة دي قبل أي خطوة', done: [] };
    }
    if (!host || typeof host.do !== 'function') {
      return { ok: false, why: 'مفيش أدوات متاحة، فالوصفة مش هتتنفذ', done: [] };
    }
    var done = [];
    for (var i = 0; i < recipe.steps.length; i += 1) {
      var s = recipe.steps[i];
      try {
        var out = await host.do(s.op, s.args || {});
        done.push({ op: s.op, ok: true, out: out === undefined ? null : out });
      } catch (e) {
        done.push({ op: s.op, ok: false, why: String((e && e.message) || e) });
        return { ok: false, why: 'الخطوة «' + s.op + '» فشلت: ' + String((e && e.message) || e), done: done };
      }
    }
    return { ok: true, done: done };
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
      if (opts.confirm !== true) {
        reports.push({ finding: f, proposed: p.recipe, applied: null });
        continue;
      }
      var r = await apply(p.recipe, host, opts);
      reports.push({ finding: f, proposed: p.recipe, applied: r });
    }
    return { findings: findings.length, reports: reports };
  }

  root.NovaRepair = {
    OPS: OPS, MAX_STEPS: MAX_STEPS,
    detect: detect, propose: propose, checkRecipe: checkRecipe, apply: apply, run: run
  };
})(typeof window !== 'undefined' ? window : globalThis);
