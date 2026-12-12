/* Nova speech text: the written reply, said out loud without losing what is in it.
 *
 * Why this file exists: the written reply and the spoken one have to be the same answer. The chat
 * shows a reply with its links, its code and its warnings; the voice engine was reading the raw
 * markdown around them ("نجمة نجمة", "بوليت", "https://…"). This file removes only what is
 * formatting, and says plainly when something is on the screen instead of reading it aloud.
 *
 * Rules:
 *   1. Content is never dropped in silence. A code block, a link, a table or a warning either keeps
 *      its words or is named out loud, and the naming says where it is only when it really is shown.
 *   2. Nothing here rewrites the written reply. Copy targets, code, commands, identifiers, quotes
 *      and warnings stay exactly as the model wrote them; tone is the persona prompt's job.
 *   3. No length cap. A long summary is read to the end; losing the tail in silence is worse than a
 *      long sentence.
 */
(function (root) {
  'use strict';

  function clean(s) {
    return String(s == null ? '' : s).replace(/\s+/g, ' ').trim();
  }

  function place(shown) {
    return shown ? ' في الشات' : '';
  }

  /* opts.shown: is the written reply visible to the user right now? Default true: every reply in
     this app is shown as a bubble or as live captions. A voice-only caller must pass false, so the
     voice never claims a link or a code block is "in the chat" when nothing is on the screen. */
  function speech(text, opts) {
    var t = String(text == null ? '' : text);
    if (!t.trim()) { return ''; }
    var shown = !(opts && opts.shown === false);

    /* A fenced block is code: named, never read character by character. */
    t = t.replace(/```[a-zA-Z0-9+#-]*\n?([\s\S]*?)```/g, function () {
      return '\u0001CODE\u0001';
    });
    t = t.replace(/`([^`\n]*)`/g, '$1');                 /* inline code keeps its words */
    t = t.replace(/!\[([^\]]*)\]\([^)]*\)/g, '$1');      /* image: keep the description */
    t = t.replace(/\[([^\]]+)\]\(([^)]*)\)/g, function (m, label) {
      return label + '، ' + (shown ? 'اللينك في الشات' : 'وفيه لينك');
    });
    t = t.replace(/https?:\/\/\S+/g, function () { return shown ? 'اللينك في الشات' : 'وفيه لينك'; });
    t = t.replace(/<[^>]{1,200}>/g, ' ');                 /* stray html */
    t = t.replace(/^\s{0,3}#{1,6}\s*/gm, '');             /* headings */
    t = t.replace(/\*\*|__|~~/g, '');                     /* emphasis markers */
    /* A single asterisk pair is emphasis, not a number: "2*3*4" keeps its stars, "و*التاني*" loses them. */
    t = t.replace(/\*([^\d*][^*\n]{0,200}?)\*/g, '$1');
    t = t.replace(/^\s*>\s?/gm, '');
    t = t.replace(/^\s*[-*•·]\s+/gm, '');                 /* bullets */
    t = t.replace(/^\s*\d{1,2}[.)]\s+/gm, '');            /* numbered items */
    t = t.replace(/[\u{1F000}-\u{1FFFF}\u{2600}-\u{27BF}\u{2B00}-\u{2BFF}\u{FE0F}\u{200D}]/gu, '');
    t = t.replace(/\|/g, '، ');                           /* table pipes keep the cells */
    t = t.replace(/\s*\n+\s*/g, function (m, off, src) {
      var prev = src.charAt(off - 1);
      return /[.!؟?…:،]/.test(prev) ? ' ' : '. ';         /* a new line is a pause */
    });
    t = t.replace(/\.\s*\./g, '.');
    t = t.replace(/\s+/g, ' ').trim();
    t = t.replace(/^[،.؛:\s]+/, '').replace(/[،؛:\s]+$/, '');

    var code = shown ? 'فيه كود في الشات' : 'فيه كود';
    t = t.replace(/\u0001CODE\u0001/g, code);

    if (!t) { return ''; }
    if (!/[.!؟?…]$/u.test(t)) { t += '.'; }
    return t;
  }

  root.NovaText = { speech: speech };
})(typeof window !== 'undefined' ? window : globalThis);
