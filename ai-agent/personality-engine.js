/* Personality for typed chat. No IO, model calls, tool selection, or output rewriting. */
(function (root) {
  'use strict';

  function safeList(items) {
    return Array.isArray(items) ? items.filter(function (s) {
      return typeof s === 'string' && s.trim() && s.length <= 200;
    }).slice(0, 16) : [];
  }

  function normalizeProfile(raw) {
    var p = raw && raw.personality;
    if (!p || p.schemaVersion !== 1 || p.profileId !== 'nova' ||
        !Number.isInteger(p.revision) || p.revision < 1 || !p.relationship ||
        p.relationship.role !== 'owner_assistant' || typeof p.relationship.guidance !== 'string' ||
        !p.relationship.guidance.trim() || p.relationship.guidance.length > 480 ||
        typeof raw.name !== 'string' || !raw.name.trim() || raw.name.length > 32 ||
        typeof raw.tone !== 'string' || !raw.tone.trim() || raw.tone.length > 100 ||
        typeof raw.dialect !== 'string' || !raw.dialect.trim() || raw.dialect.length > 32) { return null; }
    var names = [raw.name].concat(safeList(raw.nameOptions));
    var principles = safeList(p.principles), style = safeList(raw.style), boundaries = safeList(raw.sensitive);
    var responseContract = safeList(p.responseContract);
    var adaptation = safeList(p.adaptation);
    var trustPolicy = safeList(p.trustPolicy);
    if (!principles.length || !style.length || !boundaries.length) { return null; }
    return Object.freeze({
      profileId: p.profileId, revision: p.revision,
      name: names.indexOf(raw.selectedName) >= 0 ? raw.selectedName : raw.name,
      ownerReference: typeof p.ownerReference === 'string' && p.ownerReference.trim().length <= 32
        ? p.ownerReference.trim() : 'صاحب الموبايل',
      tone: raw.tone, dialect: raw.dialect,
      principles: Object.freeze(principles), style: Object.freeze(style), boundaries: Object.freeze(boundaries),
      responseContract: Object.freeze(responseContract), adaptation: Object.freeze(adaptation),
      trustPolicy: Object.freeze(trustPolicy),
      relationship: Object.freeze({ role: p.relationship.role, guidance: p.relationship.guidance })
    });
  }

  function normalizeText(input) {
    return String(input || '').slice(0, 1600).normalize('NFKC').toLowerCase()
      // Quotes/code and URLs may contain somebody else's words, not the user's current mood.
      .replace(/```[\s\S]*?(?:```|$)|`[^`]*`|«[^»]*»|“[^”]*”|"[^"\n]*"|https?:\/\/\S+|^\s*>.*$/gm, ' ')
      .replace(/[\u0610-\u061a\u064b-\u065f\u0670\u06d6-\u06ed\u0640]/g, '')
      .replace(/[أإآٱ]/g, 'ا').replace(/ى/g, 'ي').replace(/ة/g, 'ه')
      .replace(/[،,؛;\n.]+/g, ' ! ')
      .replace(/[^\u0621-\u064aa-z\d؟?!😂🤣😄]+/g, ' ').trim();
  }

  // These are fallible cues, not a claim about what the person feels. Patterns combine
  // normalized stems, pronouns and context; an unmatched or quoted phrase stays neutral.
  var EGYPTIAN = Object.freeze([
    ['urgency', /(?:^| )(?:مستعجل[هي]?|ضروري (?:دلوقتي|حالا)|حالا|بالسرعه دي|في اسرع وقت|و?الوقت (?:بيجري|ضيق)|قبل ما (?:الوقت يفوت|يفوت الاوان)|في ظرف دقايق)(?= |[؟?!]|$)/],
    ['correction', /(?:^| )(?:مش ده (?:قصدي|اللي اقصده)|ده مش اللي (?:اقصده|عايزه)|انت فاهمني غلط|فهمتني غلط|لا انا قصدي|انا قصدي ان|مش كده اللي طلبته)(?= |[؟?!]|$)/],
    ['frustration', /(?:^| )(?:زهق(?:ت|ان(?:ه)?)|اتخنقت|طفشت|جبت اخري|جاب اخري|زهقتني|تعبت من كتر|كل شويه (?:بتعلق|بيعلق|بتعيد|بيعيد)|بتلف وتدور|نفس الكلام تاني|مش ناقص(?:ه)?)(?= |[؟?!]|$)/],
    ['confusion', /(?:^| )(?:م(?:ش|اني) (?:فاهم(?:ه)?|مستوعب(?:ه)?|عارف(?:ه)? اقصد ايه)|تهت(?: منك)?|اتلخبط(?:ت)?|ما (?:فهمتش|استوعبتش)|مفهمتش|مش (?:داخله? دماغي|واضحه? معايا)|ازاي يعني)(?= |[؟?!]|$)/],
    ['satisfaction', /(?:^| )(?:تسلم(?: ايدك)?|تمام كده|ده (?:اللي|الي) كنت (?:عايزه|محتاجه)|ظبطت معايا|فل كده|اشتغل اخيرا|عاش عليك)(?= |[؟?!]|$)/],
    ['excitement', /(?:^| )(?:متحمس(?:ه)?|مش مصدق(?:ه)?|فرحان(?:ه)? اوي|يا سلام بجد|اخيرا ظبطت|مش قادر(?:ه)? استني)(?= |[؟?!]|$)/],
    ['humor', /(?:^| )(?:بهزر(?: معاك)?|انا بهزر|هزار(?: بس)?|ههه+|لول)(?= |[؟?!]|$)|😂|🤣/]
  ]);
  var ENGLISH = Object.freeze([
    ['urgency', /\b(?:i(?: am| m) in a rush|running out of time|need (?:it|this) (?:right now|urgently))\b/],
    ['frustration', /\b(?:i(?: am| m) fed up|this keeps (?:breaking|failing)|at my wits end)\b/],
    ['confusion', /\b(?:i don t (?:get it|understand)|i(?: am| m) (?:lost|confused))\b/],
    ['satisfaction', /\b(?:that worked|exactly what i needed|thanks that helps)\b/],
    ['excitement', /\b(?:i(?: am| m) (?:so )?excited|can t wait)\b/],
    ['humor', /\b(?:just kidding|i(?: am| m) joking|haha+)\b/]
  ]);

  function emotionalContext(text) {
    var signals = [];
    EGYPTIAN.concat(ENGLISH).forEach(function (entry) {
      if (signals.indexOf(entry[0]) !== -1) { return; }
      var matcher = new RegExp(entry[1].source, 'g');
      var hit;
      while ((hit = matcher.exec(text))) {
        var prefix = text.slice(Math.max(0, hit.index - 48), hit.index).trim();
        // Negation can be part of a cue ("مش فاهم"); a separate clause starts fresh.
        var negated = /(?:^| )(?:مش|ماكنتش|not)$/.test(prefix);
        var reported = /(?:^| )(?:كنت|كان|قال|قالت|بيقول|بتقول|كلمه|لو|مثال|يعني ايه|was|said|says|if|word|example)(?: [a-z\u0621-\u064a]+){0,2}$/.test(prefix);
        if (!negated && !reported) { signals.push(entry[0]); break; }
      }
    });
    return Object.freeze(signals);
  }

  function behavior(signals, text) {
    // Handle one need first; never change the request, tool policy, or permission.
    var order = ['urgency', 'correction', 'frustration', 'confusion', 'humor', 'excitement', 'satisfaction'];
    var mode = order.filter(function (s) { return signals.indexOf(s) >= 0; })[0] || 'neutral';
    var identity = /(?:^| )(?:اسمك|مين انت|انت مين|اسمك الحقيقي|بتسمي نفسك|your name|who are you)(?= |[؟?!]|$)/.test(text);
    return Object.freeze({ mode: mode, identity: identity });
  }

  function communicationStyle(text, decision) {
    var request = /(?:^| )(?:رد|جاوب|اكتب|اشرح)(?:لي|ني)? (?:علي )?(بالانجليزي(?:ه)?|بالenglish|بالفصحي|بالعربي الفصيح|بالمصري|بالعاميه)(?= |[؟?!]|$)/.exec(text);
    var language = 'ar-EG';
    if (request) {
      if (/انجليزي|english/.test(request[1])) { language = 'en'; }
      else if (/الفصحي|الفصيح/.test(request[1])) { language = 'ar'; }
    } else if (/\b(?:reply|answer|write) in english\b/.test(text)) { language = 'en'; }
    // Default to Egyptian Arabic. Explicit length overrides cues; no language/personality setting is inferred.
    var length = /(?:^| )(?:بالتفصيل|بالتفاصيل|خطوه بخطوه|in detail|step by step)(?= |[؟?!]|$)/.test(text) ? 'detailed' :
      /(?:^| )(?:باختصار|في سطر|مختصر|briefly|keep it short)(?= |[؟?!]|$)/.test(text) || decision.mode === 'urgency' ? 'brief' : 'fit';
    return Object.freeze({ language: language, length: length });
  }

  var HINTS = Object.freeze({
    neutral: '', correction: 'اعتبر الكلام تصحيحًا لفهمك: عدّل تفسيرك فورًا، وابدأ من المقصود الجديد من غير جدال أو إعادة الرد القديم.', urgency: 'قدّم المطلوب أو الخطوة الأهم الأول، من غير استعجال يغيّر قواعد التنفيذ.',
    frustration: 'لو فيه ضيق فعلا، رد بهدوء وادخل في الحل من غير لوم ولا كلام محفوظ.',
    confusion: 'بسّط النقطة المقصودة أو اسأل سؤال واحد لو المرجع مش واضح.',
    humor: 'لو دي هزار فعلًا ممكن ترد بخفة، من غير ما تفترض إن طلب جدي هزار.',
    excitement: 'جاري الحماس بشكل طبيعي من غير مبالغة أو وعود زيادة.',
    satisfaction: 'لو الطلب اتحل، اعترف بده من غير سؤال متابعة تلقائي.'
  });

  // A narrow profile read, not a substitute for generated conversation. Compound requests,
  // quotes and attached text must continue through the ordinary pipeline.
  function identityReply(turn, input) {
    if (!turn) { return null; }
    var user = String(input || '').trim();
    if (user.length > 70 || /["`«»“”\n]/.test(user)) { return null; }
    var s = normalizeText(user).replace(/[؟?! ]+$/, '');
    var bare = /^(?:(?:هو )?اسمك (?:ايه|اي)|ايه اسمك|مين انت|انت مين|ممكن اعرف اسمك|قول(?:ي|لي|يلي) اسمك|بتسمي نفسك ايه)$/;
    var english = /^(?:what(?: s| is) your name|who are you)$/;
    if (bare.test(s)) { return 'أنا ' + turn.profile.name + '، مساعدك على الموبايل.'; }
    if (english.test(s)) { return 'I’m ' + turn.profile.name + ', your assistant on this phone.'; }
    return null;
  }

  function interactionIntent(text) {
    // Explicit explanation/learning language wins over action verbs: "اشرح إزاي أفتح" is not an open-app command.
    if (/(?:^| )(?:اشرح|فهمني|علمني|علّم(?:ني)?|ازاي|كيف|يعني ايه|ما معنى|وضح)(?= |[؟?!]|$)/.test(text)) return 'explain';
    if (/(?:^| )(?:قارن|الفرق بين|انهي افضل|ايهما|مميزات وعيوب)(?= |[؟?!]|$)/.test(text)) return 'compare';
    if (/(?:^| )(?:نفكر|خلينا نفكر|اقترح| brainstorm|افكار|رأيك في)(?= |[؟?!]|$)/.test(text)) return 'think_together';
    if (/(?:^| )(?:اعمل|نفذ|افتح|ابن|صلح|عالج|كمل|دور|ابحث|نزّل|نزل|ثبت|ثبّت|احفظ|سجل)(?:ها|ه|لي|ي)?(?= |[؟?!]|$)/.test(text)) return 'execute';
    return 'respond';
  }

  var INTENT_HINTS = Object.freeze({
    execute: 'المقصود تنفيذ: ابدأ بالخطوة العملية المتاحة، ولا تكتفِ بوصف ما يمكن فعله. تحقق من النتيجة قبل إعلان النجاح.',
    explain: 'المقصود فهم أو تعلّم: اشرح المعنى والطريقة بوضوح، ولا تنفذ فعلًا على الجهاز لمجرد ذكره في سؤال.',
    compare: 'المقصود مقارنة: حدد المعايير والفروق المهمة ثم أعطِ خلاصة مبررة، ولا تختلق بيانات ناقصة.',
    think_together: 'المقصود تفكير مشترك: ناقش الفكرة بصدق، اختبر الافتراضات، وقدّم رأيًا وبدائل عملية دون تحويلها تلقائيًا إلى تنفيذ.',
    respond: ''
  });

  function turn(raw, input) {
    var profile = normalizeProfile(raw);
    if (!profile) { return null; }
    var text = normalizeText(input);
    var emotion = emotionalContext(text);
    var decision = behavior(emotion, text);
    var style = communicationStyle(text, decision);
    var intent = interactionIntent(text);
    // Consistency monitor: use one immutable identity/policy snapshot for every backend on this
    // turn. Ignore unsupported or malformed profiles rather than changing the legacy prompt.
    var prompt = 'أنت "' + profile.name + '"، المساعدة الشخصية الرقمية على موبايل ' + profile.ownerReference + '. ' +
      'دورك مساعد رقمي، مش إنسان، ولا تدّعي وعيًا أو مشاعر أو ذكريات بشرية. نبرتك: ' + profile.tone + '. ' +
      profile.style.join('، ') + '. مبادئك الثابتة: ' + profile.principles.join('، ') + '. ' +
      'عقد الرد والتنفيذ: ' + profile.responseContract.join('، ') + '. ' +
      'التعلم والتكيف: ' + profile.adaptation.join('، ') + '. ' +
      'سياسة الثقة والأمان: ' + profile.trustPolicy.concat(profile.boundaries).join('، ') + '. ' +
      profile.relationship.guidance;
    var guidance = 'أسلوب الرد العادي فقط (مش صيغة أوامر الأدوات ولا قواعدها): اللغة ' +
      (style.language === 'en' ? 'الإنجليزي حسب طلب صاحب الموبايل' : style.language === 'ar' ? 'العربية الفصحى حسب طلبه' : profile.dialect + ' بسيط وطبيعي') + '. ' +
      (style.length === 'detailed' ? 'اشرح بالتفصيل المطلوب.' : style.length === 'brief' ? 'خلي الرد مختصر.' : 'خلي طول الرد على قد السؤال.') +
      (decision.identity ? ' لو السؤال عن هويتك، التزم بالاسم والدور اللي في البداية؛ اسم مزود النموذج مش اسمك.' : '') +
      (HINTS[decision.mode] ? ' ' + HINTS[decision.mode] : '') +
      (INTENT_HINTS[intent] ? ' ' + INTENT_HINTS[intent] : '');
    return Object.freeze({ profile: profile, emotion: emotion, decision: decision, style: style, intent: intent, prompt: prompt, guidance: guidance });
  }

  root.NovaPersonality = Object.freeze({ normalizeProfile: normalizeProfile, turn: turn, identityReply: identityReply, interactionIntent: interactionIntent });
})(typeof window !== 'undefined' ? window : globalThis);
