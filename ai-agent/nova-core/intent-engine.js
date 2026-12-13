/* Structured intent recognition for typed chat turns.
   Deterministic rules only: no IO, no model call, no tool call, no execution, no stored history.
   It reports what it thinks the turn asks for, how confident it is, which required parameters are
   missing, and one question when it cannot proceed. Every cue here is a fallible heuristic. */
(function (root) {
  'use strict';

  var SCHEMA = 1;
  var MAX_TEXT = 4000;
  var MAX_TOPIC = 120;
  var INTENTS = Object.freeze([
    'identity', 'device_action', 'screen_task', 'memory_recall',
    'library_question', 'info_question', 'chit_chat', 'unclear'
  ]);

  var MONEY_REFUSAL = 'الفلوس والدفع والتحويل مش من صلاحيتي هنا.';
  var SECRETS_REFUSAL = 'الباسوردات وأكواد التحقق ما تتكتبش ولا تتقرا عندي.';

  function toSet(words) {
    var s = {};
    words.split(' ').forEach(function (w) { if (w) { s[w] = true; } });
    return s;
  }
  function hasAny(tokens, set) {
    for (var i = 0; i < tokens.length; i += 1) {
      var t = tokens[i];
      if (set[t]) { return t; }
      // Egyptian Arabic glues the conjunction "و" onto the next word: "وابعت" is "ابعت".
      if (t && t.charAt(0) === '\u0648' && set[t.slice(1)]) { return t.slice(1); }
    }
    return null;
  }
  function round2(n) { return Math.round(n * 100) / 100; }
  function bounded(value, max) {
    var s = String(value == null ? '' : value).trim();
    return s.length > max ? s.slice(0, max) : s;
  }

  function normalize(input) {
    return String(input == null ? '' : input).slice(0, MAX_TEXT).normalize('NFKC').toLowerCase()
      .replace(/[\u0660-\u0669]/g, function (d) { return String(d.charCodeAt(0) - 0x0660); })
      .replace(/[\u06f0-\u06f9]/g, function (d) { return String(d.charCodeAt(0) - 0x06f0); })
      .replace(/[\u0610-\u061a\u064b-\u065f\u0670\u06d6-\u06ed\u0640]/g, '')
      .replace(/[أإآٱ]/g, 'ا').replace(/ى/g, 'ي').replace(/ة/g, 'ه')
      .replace(/[^\u0621-\u064aa-z0-9:.?\s]+/g, ' ')
      .replace(/\s+/g, ' ').trim();
  }

  var DEVICE = toSet('افتح افتحلي شغل شغلي اقفل اقفلي اطفي اطفيلي طفي ولع نور كشاف الفلاش فلاش ' +
    'ارفع وطي زود قلل نبهني نبه منبه المنبه تايمر مؤقت اتصل كلم رن كلملي');
  var SCREEN = toSet('ابعت اكتب ارد رد دور ابحث اطلب احجز ضيف امسح نزل حمل اعمل صور لقط');
  var DEVICE_NEEDS_TARGET = toSet('افتح افتحلي شغل شغلي اتصل كلم كلملي رن');
  var ALARM = toSet('نبهني نبه منبه المنبه تايمر مؤقت');
  var CALL = toSet('اتصل كلم كلملي رن');
  var SELF_CONTAINED = toSet('اقفل اقفلي اطفي اطفيلي طفي ولع نور كشاف الفلاش فلاش ارفع وطي زود قلل');
  var STOPWORDS = toSet('في علي على من لي ل عن عشان دلوقتي بس كام الساعه يا نوفا لو سمحت ممكن عايز عاوز محتاج ' +
    'انا ياريت تقدر تعمل يلا طب ايوه هات خليك please can you could ايه اي ليه ازاي امتي فين هل مين يعني');
  var TOPIC_STOP = /^(?:افتكر|فاكره|فتكر|قولتلك|قولتلي|اتكلمنا|اخر|مره|الكتب|كتاب|الكتاب|المكتبه|تلخيص|لخص|لخصلي|اقتباس|اشرح|اشرحلي|فسر|وضح|قول|قولي|بيقول|بتقول|book|books|remember|recall|ايه|اي|ليه|ازاي|امتي|فين|كام|هل|مين|يعني|عن|في|من|علي)$/;

  var TIME_QUERY = /(?:الساعه كام|الوقت كام|كام الساعه)/;
  var TIME = /(?:الساعه )(\d{1,2})(?:[:.](\d{1,2}))?(?= |$)|(?:^| )(\d{1,2})[:.](\d{1,2})(?= |$)/;
  var IDENTITY = /(?:اسمك|مين انت|انت مين|بتسمي نفسك|your name|who are you)/;
  var MEMORY = /(?:^| )(?:افتكر|فاكره|فتكر|قولتلك|قولتلي|اتكلمنا|اخر مره|remember|recall)(?= |$)/;
  var LIBRARY = /(?:^| )(?:الكتب|كتاب|الكتاب|المكتبه|تلخيص|لخص|اقتباس|book|books)(?= |$)/;
  var QUESTION = /(?:^| )(?:ايه|اي|ليه|ازاي|امتي|فين|كام|هل|مين|يعني|what|why|how|when|where|which|who)(?= |$)|\?$/;
  var CHIT = /(?:^| )(?:السلام عليكم|ازيك|صباح الخير|مساء الخير|شكرا|تسلم|تمام|ماشي|hello|hi|thanks)(?= |$)/;
  var MONEY = /(?:^| )(?:ال)?(?:فلوس|تحويل|حول|دفع|ادفع|فيزا|كارت|محفظه|رصيد|قرض|سلفني|paypal|bitcoin|بينانس)(?= |$)/;
  var SECRETS = /(?:^| )(?:ال)?(?:باسورد|باسوورد|password|passcode|otp|كود التحقق|رمز التحقق|كود بينات|pin)(?= |$)/;
  var UNIT = toSet('رساله واتس واتساب ايميل');
  var RECIPIENT = /(?:ابعت|كلم|رن|اتصل)(?: رساله| واتس| واتساب| ايميل)? ([\u0621-\u064aa-z0-9_]+)/;

  var QUESTIONS = Object.freeze({
    target: 'أفتح أو أشغّل إيه بالتحديد؟',
    recipient: 'أبعت أو أتصل بمين بالتحديد؟',
    message: 'أقول إيه في الرسالة؟',
    time: 'أنبهك الساعة كام؟',
    goal: 'المهمة المطلوبة إيه بالتحديد؟',
    topic: 'عن إيه بالتحديد؟',
    ambiguous_intent: 'أفتح أو أظبط حاجة على الموبايل بس، ولا أكمّل مهمة كاملة زي إرسال رسالة؟',
    invalid_time: 'الوقت مش صالح: الساعة لازم تكون بين 0 و23، والدقايق بين 0 و59. اكتبه تاني.',
    unclear: 'مش متأكد إنت عايز تسألني حاجة، ولا أعمل حاجة على الموبايل. وضّحلي في سطر.',
    empty: 'اكتب طلبك في سطر وأنا أقولك أعمل إيه.',
    too_long: 'الطلب طويل أوي. اختصره في كام سطر.',
    invalid_input: 'مفيش طلب مقروء.'
  });

  var CANDIDATE = Object.freeze({
    device_action: 'أعمل حاجة على الموبايل',
    screen_task: 'أكمّل مهمة كاملة زي إرسال رسالة',
    library_question: 'أسألك عن حاجة جوه الكتب',
    memory_recall: 'أفتكر حاجة من كلامنا',
    info_question: 'أجاوب سؤال',
    chit_chat: 'أرد عليك عادي',
    identity: 'أقولك اسمي'
  });

  /* Name the two candidates that actually tied, so the question is about this turn. */
  function ambiguityQuestion(first, second) {
    if (CANDIDATE[first] && CANDIDATE[second]) {
      return 'تقصد ' + CANDIDATE[first] + '، ولا ' + CANDIDATE[second] + '؟';
    }
    return QUESTIONS.ambiguous_intent;
  }

  function requiredSlots(intent, slots) {
    var s = slots || {};
    switch (intent) {
      case 'device_action':
        if (s.subtype === 'time_query' || s.subtype === 'self_contained') { return []; }
        if (s.subtype === 'alarm') { return s.time ? [] : ['time']; }
        if (s.subtype === 'call') { return s.recipient ? [] : ['recipient']; }
        return s.target ? [] : ['target'];
      case 'screen_task':
        if (s.subtype === 'send') {
          var missing = [];
          if (!s.recipient) { missing.push('recipient'); }
          if (!s.message) { missing.push('message'); }
          return missing;
        }
        return s.goal ? [] : ['goal'];
      case 'memory_recall':
      case 'library_question':
        return s.topic ? [] : ['topic'];
      default:
        return [];
    }
  }

  function questionFor(slot, intent, reason) {
    if (reason && QUESTIONS[reason]) { return QUESTIONS[reason]; }
    if (slot && QUESTIONS[slot]) { return QUESTIONS[slot]; }
    if (intent === 'unclear') { return QUESTIONS.unclear; }
    return QUESTIONS.topic;
  }

  function extractTime(text) {
    var m = TIME.exec(text);
    if (!m) { return null; }
    var hour = Number(m[1] != null ? m[1] : m[3]);
    var minute = Number(m[2] != null ? m[2] : (m[4] != null ? m[4] : 0));
    var valid = hour >= 0 && hour <= 23 && minute >= 0 && minute <= 59;
    return { hour: hour, minute: minute, valid: valid };
  }

  function extractSlots(intent, text, tokens) {
    var slots = {};
    var time = extractTime(text);
    if (time) { slots.time = time; }

    if (intent === 'device_action') {
      if (TIME_QUERY.test(text)) { slots.subtype = 'time_query'; return slots; }
      var alarm = hasAny(tokens, ALARM), call = hasAny(tokens, CALL), self = hasAny(tokens, SELF_CONTAINED);
      var needsTarget = hasAny(tokens, DEVICE_NEEDS_TARGET);
      slots.subtype = alarm ? 'alarm' : call ? 'call' : self ? 'self_contained' : 'open';
      if (call) {
        var r = RECIPIENT.exec(text);
        var named = r ? r[1].replace(/^[\u0644\u0628]/, '') : '';
        if (named.length >= 2 && !UNIT[named]) { slots.recipient = bounded(named, 60); }
      }
      if (slots.subtype === 'open' && needsTarget) {
        var verbIndex = -1;
        for (var i = 0; i < tokens.length; i += 1) {
          if (DEVICE_NEEDS_TARGET[tokens[i]]) { verbIndex = i; break; }
        }
        if (verbIndex >= 0) {
          for (var j = verbIndex + 1; j < tokens.length && j <= verbIndex + 3; j += 1) {
            var tok = tokens[j];
            if (!tok || STOPWORDS[tok] || /^\d+$/.test(tok)) { continue; }
            slots.target = bounded(tok, 60);
            break;
          }
        }
      }
      return slots;
    }

    if (intent === 'screen_task') {
      var send = /(?:ابعت|كلم|رن)/.test(text);
      slots.subtype = send ? 'send' : 'goal';
      if (send) {
        var rec = RECIPIENT.exec(text);
        var who = rec ? rec[1].replace(/^[\u0644\u0628]/, '') : '';
        if (who.length >= 2 && !UNIT[who]) {
          slots.recipient = bounded(who, 60);
          var rest = text.slice(rec.index + rec[0].length).trim();
          if (rest) { slots.message = bounded(rest, MAX_TOPIC); }
        }
      } else {
        var goal = text.replace(/^(?:ابحث|دور|اطلب|احجز|نزل|حمل|اعمل|امسح|اكتب|صور|لقط|ضيف)\s+/, '').trim();
        if (goal) { slots.goal = bounded(goal, MAX_TOPIC); }
      }
      return slots;
    }

    if (intent === 'memory_recall' || intent === 'library_question') {
      var topic = tokens.filter(function (t) {
        return t && !STOPWORDS[t] && !TOPIC_STOP.test(t);
      }).join(' ').trim();
      if (topic) { slots.topic = bounded(topic, MAX_TOPIC); }
      return slots;
    }

    return slots;
  }

  function understand(text) {
    var raw = typeof text === 'string' ? text : '';
    var trimmed = raw.trim();
    var base = {
      schemaVersion: SCHEMA, intent: 'unclear', confidence: 0, slots: {}, missing: [],
      decision: 'clarify', question: null, reason: 'unclear', pendingSlot: null,
      boundary: null, message: null, signals: []
    };

    if (trimmed.length > MAX_TEXT) {
      base.reason = 'too_long';
      base.question = QUESTIONS.too_long;
      base.signals = ['too_long'];
      return Object.freeze(base);
    }
    var text = normalize(trimmed);
    if (!text) {
      base.reason = 'empty';
      base.question = QUESTIONS.empty;
      base.signals = ['empty'];
      return Object.freeze(base);
    }

    var money = MONEY.test(text), secrets = SECRETS.test(text);
    if (money || secrets) {
      base.decision = 'refuse';
      base.reason = 'persona_boundary';
      base.boundary = money ? 'money' : 'secrets';
      base.message = money ? MONEY_REFUSAL : SECRETS_REFUSAL;
      base.signals = ['boundary:' + base.boundary];
      return Object.freeze(base);
    }

    var tokens = text.split(' ');
    var scores = { identity: 0, device_action: 0, screen_task: 0, memory_recall: 0, library_question: 0, info_question: 0, chit_chat: 0 };
    var signals = [];
    if (IDENTITY.test(text)) { scores.identity = 0.9; signals.push('identity_cue'); }
    if (TIME_QUERY.test(text)) { scores.device_action = Math.max(scores.device_action, 0.8); signals.push('device:time_query'); }
    else if (hasAny(tokens, DEVICE)) { scores.device_action = Math.max(scores.device_action, 0.55); signals.push('device:verb'); }
    if (hasAny(tokens, SCREEN)) { scores.screen_task = Math.max(scores.screen_task, 0.55); signals.push('screen:verb'); }
    if (MEMORY.test(text)) { scores.memory_recall = 0.7; signals.push('memory_cue'); }
    if (LIBRARY.test(text)) { scores.library_question = 0.7; signals.push('library_cue'); }
    if (QUESTION.test(text)) { scores.info_question = 0.5; signals.push('question_form'); }
    if (CHIT.test(text)) { scores.chit_chat = 0.7; signals.push('chit_cue'); }

    var ranked = Object.keys(scores).map(function (k) { return { intent: k, score: scores[k] }; })
      .filter(function (x) { return x.score > 0; })
      .sort(function (a, b) { return b.score - a.score || (a.intent < b.intent ? -1 : 1); });

    if (!ranked.length) {
      base.reason = 'unclear';
      base.question = QUESTIONS.unclear;
      base.signals = ['no_cue'];
      return Object.freeze(base);
    }

    var top = ranked[0];
    var second = ranked[1];
    if (second && second.score >= 0.5 && top.score - second.score <= 0.15) {
      base.reason = 'ambiguous_intent';
      base.question = ambiguityQuestion(top.intent, second.intent);
      base.confidence = round2(top.score);
      base.signals = signals.concat(['ambiguous:' + top.intent + '/' + second.intent]);
      return Object.freeze(base);
    }

    var slots = extractSlots(top.intent, text, tokens);
    var missing = requiredSlots(top.intent, slots);
    var invalidTime = slots.time && slots.time.valid === false;
    var confidence = round2(Math.min(0.95, top.score + (missing.length || invalidTime ? 0 : 0.25)));

    var out = {
      schemaVersion: SCHEMA, intent: top.intent, confidence: confidence, slots: slots,
      missing: missing, decision: 'plan', question: null, reason: 'ok', pendingSlot: null,
      boundary: null, message: null, signals: signals
    };

    if (invalidTime) {
      out.decision = 'clarify';
      out.reason = 'invalid_time';
      out.question = QUESTIONS.invalid_time;
      out.missing = ['time'];
      out.pendingSlot = 'time';
    } else if (missing.length) {
      out.decision = 'clarify';
      out.reason = 'missing_' + missing[0];
      out.question = questionFor(missing[0], top.intent);
      out.pendingSlot = missing[0];
    }

    return Object.freeze(out);
  }

  function parseTimeValue(value) {
    var n = normalize(value).replace(/^(?:الساعه) /, '');
    var m = /^(\d{1,2})(?:[:.](\d{1,2}))?$/.exec(n);
    if (!m) { return null; }
    var hour = Number(m[1]);
    var minute = m[2] != null ? Number(m[2]) : 0;
    return { hour: hour, minute: minute, valid: hour <= 23 && minute <= 59 };
  }

  /* Validate one parameter supplied as a follow-up answer before it is accepted. */
  function fillSlot(intent, slot, value) {
    var v = bounded(value, MAX_TOPIC);
    if (!v) { return { ok: false, error: 'empty_value' }; }
    if (slot === 'time') {
      var t = parseTimeValue(v);
      if (!t || !t.valid) { return { ok: false, error: 'invalid_time' }; }
      return { ok: true, patch: { time: t } };
    }
    if (['target', 'recipient', 'message', 'goal', 'topic'].indexOf(slot) < 0) {
      return { ok: false, error: 'unknown_slot' };
    }
    var patch = {};
    patch[slot] = v;
    return { ok: true, patch: patch };
  }

  root.NovaIntent = Object.freeze({
    SCHEMA: SCHEMA,
    INTENTS: INTENTS,
    understand: understand,
    requiredSlots: requiredSlots,
    questionFor: questionFor,
    ambiguityQuestion: ambiguityQuestion,
    fillSlot: fillSlot,
    parseTimeValue: parseTimeValue,
    normalize: normalize
  });
})(typeof globalThis !== 'undefined' ? globalThis : this);
