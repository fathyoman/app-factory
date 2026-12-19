/* Barge-in: while Nova is talking, a short word from him has to reach the running turn.
   This module only reads the words. It has no side effects, so a wrong guess cannot stop a task:
   the caller decides, and "stop" here never means "close the chat". */
(function (root) {
  var MARKS = /[\u0610-\u061A\u064B-\u065F\u0670\u06D6-\u06ED\u0640]/g; // marks and tatweel
  var PUNCT = /[.,!?؟،؛:"'«»()\[\]{}—–\-…]/g;

  function norm(s) {
    s = String(s == null ? '' : s).replace(MARKS, '').replace(PUNCT, ' ');
    s = s.replace(/[أإآٱ]/g, 'ا').replace(/ى/g, 'ي').replace(/ة/g, 'ه').replace(/ؤ/g, 'و').replace(/ئ/g, 'ي');
    return s.replace(/\s+/g, ' ').trim().toLowerCase();
  }

  var STOP = ['استني', 'استنى', 'وقف', 'وقفي', 'اسكت', 'خلص', 'خلاص', 'كفايه', 'كفاية', 'بس', 'بلاش', 'ستوب', 'stop', 'wait', 'hold'];
  var PAUSE = ['ثانيه', 'لحظه', 'لحظة', 'استني شويه', 'استنى شويه', 'ثواني'];
  var GO = ['كمل', 'كمّل', 'رجع', 'كمل كلامك', 'كمّل كلامك', 'continue', 'go on'];
  var CHANGE = ['غير', 'غيّر', 'غيره', 'غير كده', 'مش كده', 'بلاش ده', 'حاجه تانيه', 'حاجة تانية', 'غير الموضوع'];

  function hit(list, t) {
    for (var i = 0; i < list.length; i++) { if (list[i] === t) { return true; } }
    return false;
  }

  /* A word is only a barge-in when it is the whole utterance: "استنى شوية على فكرة، عايز أسألك حاجة
     تانية خالص" is a new request, not an interrupt. Four words is the ceiling. */
  var MAX_WORDS = 4;

  function classify(text) {
    var t = norm(text);
    if (!t) { return { act: null, why: 'مفيش كلام' }; }
    var words = t.split(' ');
    if (words.length > MAX_WORDS) { return { act: null, why: 'جملة كاملة، دي طلب جديد مش مقاطعة' }; }
    if (hit(CHANGE, t)) { return { act: 'change', why: 'عايز يغيّر الطلب' }; }
    if (hit(GO, t)) { return { act: 'continue', why: 'عايز يكمل' }; }
    if (hit(PAUSE, t)) { return { act: 'pause', why: 'عايز وقفة قصيرة' }; }
    if (hit(STOP, t)) { return { act: 'stop', why: 'عايز يوقّف الكلام' }; }
    /* "استنى" inside a longer phrase still interrupts, but only as a pause: it is a word, not a session end. */
    if (words.length <= 2 && (hit(STOP, words[0]) || hit(STOP, words[1]))) {
      return { act: 'pause', why: 'الكلمة في أول الجملة القصيرة' };
    }
    return { act: null, why: 'مش كلمة مقاطعة' };
  }

  /* What a barge-in is allowed to do. Stopping the voice is not stopping the chat. */
  function effect(act) {
    switch (act) {
      case 'stop': return { stopVoice: true, stopTask: false, keepChat: true, say: 'واقف' };
      case 'pause': return { stopVoice: true, stopTask: false, keepChat: true, say: 'ماشي' };
      case 'change': return { stopVoice: true, stopTask: true, keepChat: true, say: 'قول الطلب الجديد' };
      case 'continue': return { stopVoice: false, stopTask: false, keepChat: true, say: '' };
      default: return { stopVoice: false, stopTask: false, keepChat: true, say: '' };
    }
  }

  root.NovaBarge = { classify: classify, effect: effect, norm: norm };
})(typeof window !== 'undefined' ? window : globalThis);
