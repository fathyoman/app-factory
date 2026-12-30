/* كتالوج الموديلات: ترتيب من الأضعف للأقوى، وقرار «ينفع على الجهاز ده ولا لأ».
 *
 * القواعد اللي الملف ده بيحرسها:
 *  - الترتيب والأرقام من البيانات المولّدة (nova-catalog-data.js) اللي أحجامها من Hugging Face،
 *    مش من كتالوج سلمى. الرام تقديرية وبيتقاال عليها كده في الشاشة.
 *  - «مش هينفع على جهازك» بتتقال على رام الجهاز الكلي بس. رام فاضية قليلة لحظة القياس معناها
 *    «ينفع، بس اقفل تطبيقات الأول» — مش رفض. الحالتين منفصلين بالكود هنا مش في الشاشة.
 *  - «متحمّل» و«متجرّب» حالتين مختلفتين. مفيش موديل بيتقال عنه شغال من غير تجربة على الجهاز.
 *  - موديل من غير لينك متحقق منه بيتعرض كمعلومة، وحالته «التحميل مش جاهز بعد».
 *
 * التشغيل: node --test ai-agent/nova-catalog.test.mjs
 */
(function (root) {
  'use strict';

  /* اللي أندرويد بيحجزه من الرام للنظام وPlay Services، من الكتالوج نفسه (٢.٥–٣.٥ جيجا).
     بناخد الوسط: رقم واحد مكتوب في مكان واحد، ومش بيتغير في الشاشة. */
  var SYSTEM_RESERVE_BYTES = 3000 * 1000 * 1000;

  /* الستة اللي بتتعرض في الشاشة (٢٩ ديسمبر، قرار فتحي): اتنين من كل لون —
     أخضر Qwen3.5 4B وMinistral 3 3B، برتقالي Jais-3-3.7B وGemma 3 4B،
     أحمر Qwen3 14B وGemma 4 12B. الباقي فضل في الكتالوج والبيانات، بس مش بيتعرض كاختيار.
     القايمة هنا مكان واحد، والشاشة بترسمها — مش قايمة مكتوبة بالإيد في HTML. */
  /* ٣٠ ديسمبر (طلب فتحي): أصغر موديل في العيلة لازم يبقى معروض. اللي كان بيحصل إن الستة
     كلهم ٣B وطالع، فجهاز بـ١٩٠٠ ميجا فاضية ماكانش قدامه ولا اختيار ينفع — وqwen3-5-0-8b
     كان في الكتالوج ومش معروض. بقى أول القايمة كأصغر اختيار. */
  var SHOWN_IDS = ['qwen3-5-0-8b', 'qwen3-5-4b', 'ministral-3-3b', 'jais-3-3-7b', 'gemma-3-4b', 'qwen3-14b', 'gemma-4-12b'];

  /* اللون مثبّت على الموديل، مش محسوب من رام الجهاز (٢٩ ديسمبر، فتحي):
     «اللون يتحدد بالموديل نفسه ثابت». أخضر = بيشتغل على ٨ جيجا · برتقالي = محتاج تفضّي رام ·
     أحمر = محتاج ١٦ جيجا أو أكتر. القياس بيشرح الأرقام، ومش بيغيّر اللون. */
  var TIER_OF_ID = {
    'qwen3-5-0-8b': 'fits',
    'qwen3-5-4b': 'fits',
    'ministral-3-3b': 'fits',
    'jais-3-3-7b': 'needs-ram',
    'gemma-3-4b': 'needs-ram',
    'qwen3-14b': 'never',
    'gemma-4-12b': 'never'
  };

  function fixedTier(id) { return TIER_OF_ID[id] || 'fits'; }

  var GB = 1000 * 1000 * 1000;

  /* الكتالوج اللي التطبيق بيشتغل بيه = الستة بس (٢٩ ديسمبر، فتحي).
     البيانات الكاملة (٥٦) فضلت في الملف عشان الشاشة تعرف تعرض اسم/حجم اختيار قديم،
     بس مفيش مسار اختيار أو توصية أو قياس بيقرا منها. */
  function allModels() {
    var c = root.NOVA_CATALOG || (typeof NOVA_CATALOG !== 'undefined' ? NOVA_CATALOG : null);
    return (c && c.models) || [];
  }

  /* البيانات الكاملة فضلت للعرض بس: الشاشة بتعرف تعرض اسم وحجم اختيار قديم.
     كل دالة اختيار/توصية/قياس تحت بتقرا من choices() — الستة. */
  function catalog() { return allModels(); }

  function choices() {
    var ids = SHOWN_IDS;
    return allModels().filter(function (m) { return ids.indexOf(m.id) >= 0; });
  }

  /* «4.7B» → 4.7. لموديل MoE بناخد البارامترات الفعّالة، لأن ده اللي بيتحسب في الرد:
     Gemma 4 E2B اسمه 5.1B وفعّاله 2.3B، ومقارنته بـQwen3.5 4B بالرقم الكبير بتظلمه. */
  function paramsNum(m) {
    var t = String((m && (m.paramsActive || m.params)) || '');
    var x = parseFloat(t);
    return isFinite(x) ? x : 0;
  }

  /* البارامترات الكلية من الكتالوج: لموديل MoE الرقم الكلي (params) هو اللي بيتقارن، مش الفعّال. */
  function paramsTotalNum(m) {
    var x = parseFloat(String((m && m.params) || ''));
    return isFinite(x) ? x : 0;
  }

  function linkOf(m) {
    var d = (m && m.download) || null;
    return d && d.state === 'pinned' && d.url && d.bytes && d.sha256 ? d : null;
  }

  /* من الأضعف للأقوى: رام الموديل أولًا (ده اللي بيحدد يشتغل ولا لأ)، وبعدها البارامترات. */
  function sorted(list) {
    var src = list || catalog();
    return src.slice().sort(function (a, b) {
      var ra = a.ramBytes || 0;
      var rb = b.ramBytes || 0;
      if (ra !== rb) { return ra - rb; }
      if (paramsNum(a) !== paramsNum(b)) { return paramsNum(a) - paramsNum(b); }
      var sa = (linkOf(a) && linkOf(a).totalBytes) || 0;
      var sb = (linkOf(b) && linkOf(b).totalBytes) || 0;
      return sa - sb;
    });
  }

  /* القسم من رام الموديل، مش من رقم القسم في الكتالوج (اللي طلع غلط). */
  function tierOf(m) {
    var ram = (m && m.ramBytes) || 0;
    if (ram > 11.5 * GB) { return 'edge'; }
    if (ram > 7.5 * GB) { return '16plus'; }
    if (ram > 4.5 * GB) { return '12gb'; }
    return '8gb';
  }

  var TIER_LABEL = {
    '8gb': 'يشتغل على ٨ جيجا',
    '12gb': 'محتاج ١٢ جيجا',
    '16plus': 'محتاج ١٦ جيجا أو أكتر',
    edge: 'على الحافة — محتاج ٢٤ جيجا وسرعته بطيئة'
  };

  function sizeLabel(bytes) {
    var b = Number(bytes) || 0;
    if (b <= 0) { return '—'; }
    if (b >= GB) { return (Math.round(b / GB * 100) / 100) + ' جيجا'; }
    return Math.round(b / 1000000) + ' ميجا';
  }

  /* الجهاز من جسر نوفا (NovaBrain.statusJson). أي رقم ناقص بيفضل صفر، والقرار بيقول إنه ناقص
     بدل ما يفترض جهاز قوي.
     الجسر بيبعت الميجا بمعنى MiB (بايت ÷ ١٠٢٤²)، فبنرجّعها بايت بالضرب في ١٠٢٤² مش في مليون:
     الفرق ٤.٦٪، وكان بيخلي موبايل ٨ جيجا يبان ٧.٦٧ ويرفض موديل جهازه يشيله.
     installed وtested بيفضلوا null لو الجسر مابلّغش عنهم — «مفيش دليل» غير «مفيش حاجة منزّلة». */
  function device(status) {
    var j = status || {};
    var MiB = 1024 * 1024;
    return {
      model: j.model || '',
      totalRamBytes: (Number(j.totalMemMb) || 0) * MiB,
      availRamBytes: (Number(j.availRamMb) || 0) * MiB,
      freeDiskBytes: (Number(j.freeDiskMb) || 0) * MiB,
      installed: (j.installed && typeof j.installed === 'object') ? j.installed : null,
      tested: (j.tested && typeof j.tested === 'object') ? j.tested : null
    };
  }

  /* أعلى رام يقدر الجهاز يدّيها لموديل: كله ناقص حجز النظام. */
  function ceilingBytes(dev) {
    var t = (dev && dev.totalRamBytes) || 0;
    return t > SYSTEM_RESERVE_BYTES ? t - SYSTEM_RESERVE_BYTES : 0;
  }

  /* قرار واحد لكل موديل. kind واحد من: no-link, no-device, never, needs-ram, no-disk, fits. */
  function verdict(m, dev) {
    var link = linkOf(m);
    if (!link) {
      return { kind: 'no-link', label: 'التحميل مش جاهز بعد', why: 'مفيش ملف متحقق منه على المصدر.' };
    }
    var d = dev || {};
    if (!d.totalRamBytes) {
      return { kind: 'no-device', label: 'محتاج قياس الجهاز', why: 'مفيش أرقام رام من الموبايل لسه.' };
    }
    var ram = m.ramBytes || 0;
    var ceil = ceilingBytes(d);
    if (ram > ceil) {
      return {
        kind: 'never',
        label: 'مش هينفع على جهازك',
        why: 'محتاج ' + sizeLabel(ram) + ' رام، وجهازك كله ' + sizeLabel(d.totalRamBytes) +
          ' (بعد حجز النظام يفضل ' + sizeLabel(ceil) + ').'
      };
    }
    if (ram > (d.availRamBytes || 0)) {
      return {
        kind: 'needs-ram',
        label: 'ينفع — بس محتاج تفضّي رام',
        why: 'جهازك يشيله (' + sizeLabel(ram) + ' من ' + sizeLabel(ceil) + ')، والفاضي دلوقتي ' +
          sizeLabel(d.availRamBytes) + '. اقفل تطبيقات وجرّب تاني.'
      };
    }
    if (link.needFreeDiskBytes > (d.freeDiskBytes || 0)) {
      return {
        kind: 'no-disk',
        label: 'المساحة مش كفاية',
        why: 'محتاج ' + sizeLabel(link.needFreeDiskBytes) + ' فاضية (الملف + ٢٠٪)، والفاضي ' +
          sizeLabel(d.freeDiskBytes) + '.'
      };
    }
    return { kind: 'fits', label: 'ينفع على جهازك دلوقتي', why: 'الرام والمساحة كفاية دلوقتي.' };
  }

  /* نص الحكم لكل لون — واحد، ومفيش «هيشتغل دلوقتي» جنبه «اقفل تطبيقات». */
  var LABEL_OF = {
    fits: 'ينفع على جهازك',
    'needs-ram': 'محتاج تفضّي رام',
    never: 'مش هيتشغّل على ٨ جيجا'
  };

  var LICENSE_LABEL = {
    'apache-2.0': 'Apache-2.0 — استخدام تجاري عادي',
    mit: 'MIT — استخدام تجاري عادي',
    gemma: 'رخصة Gemma — شروط استخدام من جوجل',
    'llama3.1': 'رخصة Llama 3.1 — شروط استخدام',
    'llama3.2': 'رخصة Llama 3.2 — شروط استخدام',
    nvidia: 'رخصة NVIDIA — شروط استخدام',
    proprietary: 'رخصة خاصة — شوف شروطها قبل الاستخدام التجاري',
    unknown: 'رخصة غير موضّحة في المصدر'
  };

  function licenseLabel(id) {
    return LICENSE_LABEL[id] || LICENSE_LABEL.unknown;
  }

  /* الصف اللي الشاشة بترسمه. */
  function row(m, dev) {
    var link = linkOf(m);
    /* الحكم اللي بيتعرض = تصنيف الموديل الثابت. أرقام الجهاز بتفضل في verdictWhy كشرح. */
    var measured = verdict(m, dev);
    var kind = fixedTier(m.id);
    /* ٢٩ ديسمبر (الأب): الحكم والسبب الاتنين من القاعدة الثابتة. السبب القديم كان بيقارن برام
       الجهاز الفاضية لحظة القياس، فسطرين جنب بعض يبقوا متناقضين (نفس الحاجة ونتيجتين). */
    var _ram = sizeLabel(m.ramBytes);
    var _why = kind === 'fits' ? ('بيحتاج ' + _ram + ' رام — تحت حد ٣.٦، فينفع على جهازك.')
      : kind === 'needs-ram' ? ('بيحتاج ' + _ram + ' رام — فوق حد ٣.٦، فمحتاج تفضّي رام.')
      : ('بيحتاج ' + _ram + ' رام — أكبر من اللي بيفضل بعد النظام (٥ جيجا).');
    var v = { kind: kind, label: LABEL_OF[kind] || measured.label, why: _why };
    var d = dev || {};
    /* الدليل من الجسر بس: لو الجسر مابلّغش عن المنزّل، الحالة بتقول «مفيش دليل» بدل «مش منزّل». */
    var installKnown = !!(d.installed && typeof d.installed === 'object');
    var isInstalled = !!(installKnown && d.installed[m.id]);
    var isTested = !!(installKnown && d.tested && d.tested[m.id]);
    return {
      id: m.id,
      name: m.name,
      vendor: m.vendor,
      params: m.params,
      paramsActive: m.paramsActive || '',
      caps: m.caps || '',
      arabic: m.arabic || '',
      context: m.context || '',
      strength: m.strength || '',
      license: m.license,
      licenseRepo: m.licenseRepo || 'unknown',
      /* اختلاف بين رخصة الكتالوج واللي الريبو مكتوب عليه: بيتقال، مش بيتخبّى. */
      licenseMismatch: !!(m.licenseRepo && m.licenseRepo !== 'unknown' && m.license !== 'unknown' && m.licenseRepo !== m.license),
      licenseLabel: licenseLabel(m.license) +
        ((m.licenseRepo && m.licenseRepo !== 'unknown' && m.license !== 'unknown' && m.licenseRepo !== m.license)
          ? ' · الريبو مكتوب عليه: ' + licenseLabel(m.licenseRepo) : ''),
      tier: tierOf(m),
      tierLabel: TIER_LABEL[tierOf(m)],
      /* الحجم اللي هينزل فعلًا: link.bytes (الملف المثبّت). totalBytes بيجمع ملف الصور كمان،
         والصف اللي فيه ملف صور مالوش زرار تنزيل أصلًا — فكان بيعرض حجم حاجة مش هتنزل. */
      sizeBytes: link ? link.bytes : 0,
      sizeLabel: link ? sizeLabel(link.bytes) : '—',
      /* المساحة المطلوبة = الملف + ٢٠٪ (نفس هامش ModelDownloader: size + size/5). */
      needDiskLabel: link ? sizeLabel(Math.round(link.bytes * 1.2)) : '—',
      ramLabel: sizeLabel(m.ramBytes) + ' (تقديري)',
      hasVision: /صور/.test(m.caps || ''),
      mmproj: !!(link && link.mmproj),
      installed: isInstalled,
      tested: isTested,
      installKnown: installKnown,
      /* الحالة اللي بتتعرض: «شغال» مش بتتقال غير بعد تجربة على الجهاز، و«مش منزّل» مش بتتقال
         غير لما الجسر يقول إنه عارف. */
      stateLabel: !link ? 'التحميل مش جاهز بعد'
        : !installKnown ? 'مفيش دليل من الجسر عن التنزيل'
        : (isInstalled && isTested) ? 'منزّل ومتجرّب'
        : isInstalled ? 'منزّل — لسه ما اتجرّبش'
        : 'مش منزّل',
      verdictKind: v.kind,
      verdictLabel: v.label,
      verdictWhy: v.why
    };
  }

  function rows(dev) {
    return sorted().map(function (m) { return row(m, dev); });
  }

  /* من الأقوى للأضعف بالبارامترات الكلية، مش بالرام ومش بقايمة مكتوبة بالإيد.
     التعادل: الأصغر ملفًا الأول، وبعده الـid عشان الترتيب يبقى ثابت في كل مرة. */
  function byStrength(list) {
    var src = list || catalog();
    return src.slice().sort(function (a, b) {
      var pa = paramsTotalNum(a);
      var pb = paramsTotalNum(b);
      if (pa !== pb) { return pb - pa; }
      var sa = (linkOf(a) && linkOf(a).totalBytes) || 0;
      var sb = (linkOf(b) && linkOf(b).totalBytes) || 0;
      if (sa !== sb) { return sa - sb; }
      var ia = String(a.id || ''), ib = String(b.id || '');
      return ia < ib ? -1 : (ia > ib ? 1 : 0);
    });
  }

  /* كل الموديلات من الأقوى للأضعف، وكل واحد بحالته على الجهاز ده. */
  function rowsByStrength(dev) {
    return byStrength().map(function (m) { return row(m, dev); });
  }

  /* الستة المعروضين، بترتيب الكتالوج نفسه (من الأضعف للأقوى). */
  function shown() { return choices(); }

  /* اللي في القايمة ومش موجود في الكتالوج: بيتقال في الشاشة، مش بيتخبّى. */
  function shownMissing() {
    var have = {};
    allModels().forEach(function (m) { have[m.id] = 1; });
    return SHOWN_IDS.filter(function (id) { return !have[id]; });
  }

  function shownRows(dev) {
    return shown().map(function (m) { return row(m, dev); });
  }

  /* أقوى موديل بين مجموعة، وبعده الأصغر ملفًا لو الاتنين بنفس القوة. */
  function strongest(list) {
    var best = null;
    list.forEach(function (m) {
      if (!best) { best = m; return; }
      var p = paramsNum(m);
      var bp = paramsNum(best);
      if (p > bp) { best = m; return; }
      if (p === bp) {
        var a = (linkOf(m) && linkOf(m).totalBytes) || 0;
        var b = (linkOf(best) && linkOf(best).totalBytes) || 0;
        if (a && (!b || a < b)) { best = m; }
      }
    });
    return best;
  }

  /* التوصية: «أنسب موديل لجهازك» (على رام الجهاز الكلي) و«اللي يشتغل دلوقتي» (على الفاضي دلوقتي).
     الفرق بينهم هو الفرق بين «الجهاز يشيله» و«مفيش رام كفاية دلوقتي». */
  function pick(dev) {
    /* التوصية من الستة المعروضين بس: القايمة المعروضة = القايمة اللي بيتوصّى منها.
       كتالوج قديم من غير الستة بيرجع للكتالوج كله بدل توصية فاضية. */
    var base = choices();
    if (!base.length) { base = allModels(); }
    var list = base.filter(function (m) { return !!linkOf(m); });
    var withDevice = list.map(function (m) { return { m: m, v: verdict(m, dev) }; });
    var runnable = withDevice.filter(function (x) { return x.v.kind === 'fits' || x.v.kind === 'needs-ram'; }).map(function (x) { return x.m; });
    /* لو مفيش حاجة رامها ماشي، الأقل سوءًا هو اللي مساحته ناقصة بس (ينفع بعد ما يفضّي). */
    var capable = runnable.length ? runnable
      : withDevice.filter(function (x) { return x.v.kind === 'no-disk'; }).map(function (x) { return x.m; });
    /* موديلات «على الحافة» بتتعرض وتتحمّل، بس ما بتترشّحش كأنسب موديل طول ما فيه بديل معقول:
       الكتالوج نفسه بيقول عنها «متعتمدهاش كحل أساسي». */
    /* ٣٠ ديسمبر (طلب فتحي): «أنسب موديل» بيتحسب على الرام الفاضية الفعلية، مش الكلية.
       اللي بيحصل قبل كده: موديل داخل في الرام الكلية بس مش فاضي دلوقتي كان بياخد اللقب،
       فجهاز بـ١٩٠٠ ميجا فاضية كان بيتقال له «أنسب موديل: Qwen3.5 4B» وهو محتاج ٣.٦ جيجا.
       فالأولوية للموديلات اللي حكمها «fits» (وده بيقرا الفاضي)، والـneeds-ram بتبقى الخطة ب
       لو مفيش حاجة تنفع دلوقتي — والسطر بيقولها صريحة. */
    var fitsNow = withDevice.filter(function (x) { return x.v.kind === 'fits'; }).map(function (x) { return x.m; });
    if (fitsNow.length) { capable = fitsNow; }
    var solid = capable.filter(function (m) { return tierOf(m) !== 'edge'; });
    if (solid.length) { capable = solid; }
    var now = withDevice.filter(function (x) { return x.v.kind === 'fits'; }).map(function (x) { return x.m; });
    var best = strongest(capable);
    var today = strongest(now);
    var out = { best: best ? row(best, dev) : null, now: today ? row(today, dev) : null, note: '' };
    if (!dev || !dev.totalRamBytes) {
      out.note = 'محتاج أرقام الجهاز الأول: الرام الكلي والمتاح والمساحة الفاضية.';
    } else if (!best) {
      out.note = 'مفيش موديل جهازك يشيله من القايمة دي.';
    } else if (!today) {
      out.note = 'أقوى حاجة جهازك يشيلها: ' + best.name + ' — بس محتاج تفضّي رام الأول.';
    } else if (best.id !== today.id) {
      out.note = 'أنسب موديل لجهازك: ' + best.name + '. اللي يشتغل دلوقتي من غير ما تقفل حاجة: ' + today.name + '.';
    } else {
      /* الحالة اللي بقت شائعة بعد ما التوصية اتحسبت على الفاضي: الموصى بيه هو نفسه اللي ينفع
         دلوقتي، فالسطر لازم يقول ده بدل ما يفضل فاضي. */
      out.note = 'أنسب موديل لجهازك: ' + best.name + ' — وبيشتغل دلوقتي من غير ما تقفل حاجة.';
    }
    return out;
  }

  root.NovaCatalog = {
    SYSTEM_RESERVE_BYTES: SYSTEM_RESERVE_BYTES,
    allModels: allModels,
    catalog: catalog,
    choices: choices,
    fixedTier: fixedTier,
    sorted: sorted,
    tierOf: tierOf,
    tierLabel: function (t) { return TIER_LABEL[t] || ''; },
    sizeLabel: sizeLabel,
    device: device,
    ceilingBytes: ceilingBytes,
    verdict: verdict,
    licenseLabel: licenseLabel,
    row: row,
    rows: rows,
    shownIds: function () { return SHOWN_IDS.slice(); },
    shown: shown,
    shownMissing: shownMissing,
    shownRows: shownRows,
    paramsTotalNum: paramsTotalNum,
    byStrength: byStrength,
    rowsByStrength: rowsByStrength,
    pick: pick,
    linkOf: linkOf
  };
})(typeof window !== 'undefined' ? window : globalThis);
