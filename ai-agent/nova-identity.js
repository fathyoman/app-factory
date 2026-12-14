/*
 * nova-identity.js — الهوية مش تابعة للمزوّد.
 *
 * المزوّد بيغيّر القدرة، مش الشخصية. الملف ده بيبني بلوك الهوية من persona.json وبس:
 * مفيش فيه اسم موديل، ولا اسم شركة، ولا فرع «لو المزوّد كذا». نفس المدخل بيدي نفس
 * البلوك على Gemini و OpenAI و Ollama و أي حاجة جاية بعدهم.
 *
 * الشخصية مصدرها واحد: assets/persona.json عبر Persona.kt. ده بياخد نفس الملف ويطلع
 * السطور اللي بتتحط قبل أي نداء موديل. مش بيحل محل Persona، ومش بيقرا إعدادات مزوّد.
 *
 * واجهة:
 *   NovaIdentity.block(persona, {name})  → نص ثابت
 *   NovaIdentity.fingerprint(block)      → بصمة قصيرة للمقارنة
 *   NovaIdentity.leaks(block)            → أسماء مزوّدين اتسرّبت (لازم تكون فاضية)
 */
(function (root) {
  'use strict';

  var PROVIDERS = ['gemini', 'openai', 'ollama', 'anthropic', 'claude', 'gpt', 'llama', 'groq', 'deepseek', 'mistral'];

  function list(v) { return Array.isArray(v) ? v.filter(function (x) { return typeof x === 'string' && x.trim(); }) : []; }

  function block(persona, opts) {
    persona = persona || {};
    opts = opts || {};
    var name = String(opts.name || persona.selectedName || persona.name || 'نوفا').trim();
    var lines = ['انت ' + name + '.'];
    var tone = String(persona.tone || '').trim();
    if (tone) lines.push('نبرتك: ' + tone + '.');
    var dialect = String(persona.dialect || '').trim();
    if (dialect) lines.push('لهجتك: ' + dialect + '.');
    var style = list(persona.style);
    if (style.length) lines.push('أسلوبك:\n' + style.map(function (s) { return '- ' + s; }).join('\n'));
    var sensitive = list(persona.sensitive);
    if (sensitive.length) lines.push('خطوط حمرا:\n' + sensitive.map(function (s) { return '- ' + s; }).join('\n'));
    var p = persona.personality || {};
    var principles = list(p.principles);
    if (principles.length) lines.push('مبادئك:\n' + principles.map(function (s) { return '- ' + s; }).join('\n'));
    var rel = p.relationship || {};
    if (rel.guidance) lines.push('علاقتك بصاحب الجهاز: ' + rel.guidance);
    return lines.join('\n');
  }

  /* بصمة بسيطة (٦٤ بت) للمقارنة بين مزوّدين في الاختبارات. */
  function fingerprint(text) {
    var h1 = 0x811c9dc5, h2 = 0x01000193;
    var s = String(text || '');
    for (var i = 0; i < s.length; i++) {
      var c = s.charCodeAt(i);
      h1 = (h1 ^ c) * 16777619 >>> 0;
      h2 = (h2 + c * (i + 1)) >>> 0;
    }
    return h1.toString(16) + h2.toString(16);
  }

  function leaks(text) {
    var low = String(text || '').toLowerCase();
    return PROVIDERS.filter(function (p) { return low.indexOf(p) >= 0; });
  }

  var api = { block: block, fingerprint: fingerprint, leaks: leaks, PROVIDERS: PROVIDERS };
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
  if (root) root.NovaIdentity = api;
})(typeof window !== 'undefined' ? window : (typeof globalThis !== 'undefined' ? globalThis : this));
