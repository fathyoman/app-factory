/* Nova text: how a written reply becomes Nova's written and spoken voice.
 *
 * Why this file exists: the persona lives in assets/persona.json and reaches every prompt. What
 * happened after the model answered was the gap. The written reply kept its "بالتأكيد!" opener and
 * its "هل تحتاج أي شيء آخر؟" closer, which the persona explicitly forbids. The spoken reply read
 * markdown bullets, asterisks, emoji and links out loud, so the same answer sounded like a different
 * assistant. Both are decided here, once, so every provider and every voice engine behave the same.
 *
 * Rules:
 *   1. Nothing here invents content. It only removes what the persona says she does not say, and
 *      turns formatting into speech pauses.
 *   2. Speech is derived from the exact written reply, so the two can never tell different stories.
 *   3. A reply that is only a filler word is left alone: "تمام" is a real answer.
 */
(function (root) {
  'use strict';

  var SPEECH_MAX = 420;

  /* Openers the persona rules out. Only stripped when something real follows. */
  var OPENERS = ['بالتأكيد', 'أكيد', 'طبعاً', 'طبعا', 'بالطبع', 'حاضر', 'أهلاً', 'أهلا', 'مرحباً', 'مرحبا', 'يسعدني مساعدتك'];

  /* Canned closers the persona rules out: an offer to help again at the end of every reply. */
  var CLOSERS = [
    /هل\s+(تحتاج|محتاج|عايز|تريد|تحب)\s+[^.؟!]*[؟?]\s*$/u,
    /تحب\s+(حاجة|حاجه|أي\s+حاجة|اي\s+حاجه)\s+تانية\s*[؟?]?\s*$/u,
    /(أقدر|اقدر|ممكن)\s+أساعدك\s+(في|بـ|ب)\s*(حاجة|حاجه|أي\s+حاجة|اي\s+حاجه)?\s*[؟?]?\s*$/u,
    /قوللي\s+لو\s+محتاج\s+(حاجة|حاجه)\s+تانية\s*[؟?]?\s*$/u
  ];

  function clean(s) {
    return String(s == null ? '' : s).replace(/\s+/g, ' ').trim();
  }

  /* ---- written: drop the filler the persona forbids ---- */
  function reply(text) {
    var t = String(text == null ? '' : text);
    if (!t.trim()) { return ''; }
    var body = t.trim();

    for (var i = 0; i < 2; i++) {
      var m = body.match(/^([^\s،,.!؟?:]+)[\s،,.!؟:]*/u);
      if (!m) { break; }
      var word = m[1].replace(/[!،,.؟:]+$/u, '');
      if (OPENERS.indexOf(word) < 0) { break; }
      var rest = body.slice(m[0].length).trim();
      if (!rest) { break; }               /* the whole reply is "تمام": keep it */
      body = rest;
    }

    for (var k = 0; k < CLOSERS.length; k++) {
      var next = body.replace(CLOSERS[k], '').trim();
      if (next) { body = next; }
    }

    /* The chat bubble is plain text, so markdown markers show up as literal stars and hashes.
       Keep the structure (lines and bullets), drop the markers. */
    body = body.replace(/```[a-zA-Z]*\n?/g, '');
    body = body.replace(/`([^`]*)`/g, '$1');
    body = body.replace(/^\s{0,3}#{1,6}\s*/gm, '');
    body = body.replace(/\*\*|__|~~/g, '');
    body = body.replace(/(^|\s)\*(?=\S)([^*\n]+)\*(?=\s|$)/g, '$1$2');
    body = body.replace(/\|/g, '، ');

    return body.replace(/[ \t]+\n/g, '\n').trim();
  }

  /* ---- spoken: the same reply, said the way the persona talks ---- */
  function speech(text) {
    var t = String(text == null ? '' : text);
    if (!t.trim()) { return ''; }

    t = t.replace(/```[\s\S]*?```/g, ' ');            /* code blocks are not read out */
    t = t.replace(/`([^`]*)`/g, '$1');
    t = t.replace(/!\[[^\]]*\]\([^)]*\)/g, ' ');       /* images */
    t = t.replace(/\[([^\]]+)\]\([^)]*\)/g, '$1');     /* links keep their words */
    t = t.replace(/https?:\/\/\S+/g, 'الرابط في الشات');
    t = t.replace(/<[^>]{1,200}>/g, ' ');              /* stray html */
    t = t.replace(/^\s{0,3}#{1,6}\s*/gm, '');          /* headings */
    t = t.replace(/\*\*|__|~~|\*/g, '');               /* emphasis markers */
    t = t.replace(/^\s*>\s?/gm, '');
    t = t.replace(/^\s*[-*•·]\s+/gm, '');              /* bullets */
    t = t.replace(/^\s*\d{1,2}[.)]\s+/gm, '');         /* numbered items */
    t = t.replace(/[\u{1F000}-\u{1FFFF}\u{2600}-\u{27BF}\u{2B00}-\u{2BFF}\u{FE0F}\u{200D}]/gu, '');
    t = t.replace(/\|/g, '، ');                        /* table pipes */
    t = t.replace(/\s*\n+\s*/g, function (m, off, src) {
      var prev = src.charAt(off - 1);
      return /[.!؟?…:،]/.test(prev) ? ' ' : '. ';        /* a new line is a pause */
    });
    t = t.replace(/\.\s*\./g, '.');
    t = t.replace(/\s+/g, ' ').trim();
    t = t.replace(/^[،.؛:\s]+/, '').replace(/[،؛:\s]+$/, '');
    if (!t) { return ''; }
    if (!/[.!؟?…]$/u.test(t)) { t += '.'; }

    if (t.length > SPEECH_MAX) {
      var cut = t.slice(0, SPEECH_MAX);
      var at = Math.max(cut.lastIndexOf('.'), cut.lastIndexOf('؟'), cut.lastIndexOf('!'), cut.lastIndexOf('…'));
      t = at > 80 ? cut.slice(0, at + 1) : cut.replace(/\s+\S*$/, '') + '.';
    }
    return t;
  }

  root.NovaText = { reply: reply, speech: speech, _openers: OPENERS, _speechMax: SPEECH_MAX };
})(typeof window !== 'undefined' ? window : globalThis);
