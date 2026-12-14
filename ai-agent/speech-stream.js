/* Split a streaming reply into speakable pieces without cutting a word. */
(function (root) {
  'use strict';

  function push(buffer, text, minimum, maximum) {
    var rest = String(buffer || '') + String(text || ''), chunks = [];
    minimum = Math.max(1, Number(minimum) || 8);
    maximum = Math.max(minimum + 1, Number(maximum) || 96);
    while (rest) {
      var cut = -1, m;
      var terminal = /[.!?\u061f\u061b\u2026\n]+(?=\s|$)/g;
      while ((m = terminal.exec(rest))) { cut = m.index + m[0].length; break; }
      if (cut < 0) {
        var pause = /[,\u060c;:\u061b]+(?=\s|$)/g;
        while ((m = pause.exec(rest))) {
          var pauseEnd = m.index + m[0].length;
          if (pauseEnd >= minimum) { cut = pauseEnd; break; }
        }
      }
      if (cut < 0 && rest.length >= maximum) {
        var space = rest.lastIndexOf(' ', maximum);
        if (space < minimum) { space = rest.indexOf(' ', maximum); }
        if (space >= minimum) { cut = space + 1; }
      }
      if (cut <= 0) { break; }
      var part = rest.slice(0, cut).trim();
      rest = rest.slice(cut).replace(/^\s+/, '');
      if (part) { chunks.push(part); }
    }
    return { chunks: chunks, buffer: rest };
  }

  function flush(buffer) { return String(buffer || '').trim(); }
  root.NovaSpeechStream = { push: push, flush: flush };
})(typeof window !== 'undefined' ? window : globalThis);
