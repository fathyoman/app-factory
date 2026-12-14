/*
 * nova-export.js — البقاء بعد إعادة التثبيت، بإيد صاحب الجهاز.
 *
 * أندرويد بيمسح مجلد التطبيق الخاص عند إلغاء التثبيت. يعني «تفضل بعد إعادة التثبيت» مش
 * بيتحقق بملف جوّه التطبيق، ولا بنسخ سحابي تلقائي (وده مرفوض أصلًا: الذات محلية).
 * الحل الوحيد النضيف: تصدير ملف بيحفظه هو، واستيراد عند أول تشغيل.
 *
 * الملف غلاف بسيط حوالين الذات:
 *   { app: "nova-self", v: 1, at: <ms>, state: {...} }
 * عشان لو الملف ده فتحه بالغلط، أو جاي من نسخة تانية، أو اتعدّل، نعرف نقول «لأ» بدل ما
 * نرمي عليه ذاته.
 *
 * واجهة:
 *   NovaExport.pack(state, now)      → نص | ''
 *   NovaExport.unpack(text)          → {ok, state, reason}
 *   NovaExport.merge(current, incoming) → {state, added: {moments, goals}}
 */
(function (root) {
  'use strict';

  var APP = 'nova-self';
  var VERSION = 1;
  var MAX_BYTES = 16 * 1024;

  function n(v) { return typeof v === 'number' && isFinite(v) ? v : 0; }

  function pack(state, now) {
    if (!root || !root.NovaState) return '';
    var clean = root.NovaState.parse(JSON.stringify(state || {}));
    var text = JSON.stringify({ app: APP, v: VERSION, at: n(now) || Date.now(), state: clean });
    if (text.length > MAX_BYTES) return '';
    return text;
  }

  function unpack(text) {
    if (typeof text !== 'string' || !text.trim()) return { ok: false, state: null, reason: 'empty' };
    if (text.length > MAX_BYTES) return { ok: false, state: null, reason: 'too-big' };
    var o;
    try { o = JSON.parse(text); } catch (e) { return { ok: false, state: null, reason: 'unreadable' }; }
    if (!o || typeof o !== 'object') return { ok: false, state: null, reason: 'unreadable' };
    if (o.app !== APP) return { ok: false, state: null, reason: 'not-nova' };
    if (n(o.v) !== VERSION) return { ok: false, state: null, reason: 'version' };
    if (!o.state || typeof o.state !== 'object') return { ok: false, state: null, reason: 'no-state' };
    return { ok: true, state: root.NovaState.parse(JSON.stringify(o.state)), reason: 'ok' };
  }

  /*
   * الدمج عند الاستيراد. القاعدة: الأحدث بيغلب في الوقائع، واللحظات بتتحد، ومفيش حاجة
   * بتتمسح من اللي موجود (لو الملف أقدم، مش بنرجع لورا).
   */
  function merge(current, incoming) {
    var a = root.NovaState.parse(JSON.stringify(current || {}));
    var b = root.NovaState.parse(JSON.stringify(incoming || {}));
    var out = {
      first_met_at: Math.min(a.first_met_at || b.first_met_at || 0, b.first_met_at || a.first_met_at || 0) || 0,
      last_seen_at: Math.max(a.last_seen_at, b.last_seen_at),
      last_user_at: Math.max(a.last_user_at, b.last_user_at),
      last_spoke_at: Math.max(a.last_spoke_at, b.last_spoke_at),
      open_count: Math.max(a.open_count, b.open_count),
      persona_revision: b.last_seen_at > a.last_seen_at ? (b.persona_revision || a.persona_revision) : (a.persona_revision || b.persona_revision),
      moments: [],
      goals: []
    };

    /* اللحظات: اتحاد بمفتاح (الوقت + النص)، الأحدث آخرًا. */
    var seen = {};
    var all = (a.moments || []).concat(b.moments || []);
    all.forEach(function (m) {
      var k = m.at + '|' + m.text;
      if (!seen[k]) { seen[k] = true; out.moments.push(m); }
    });
    out.moments.sort(function (x, y) { return x.at - y.at; });
    var beforeMoments = (a.moments || []).length;
    out.moments = out.moments.slice(-root.NovaState.MAX_MOMENTS);

    /* الأهداف: بالعنوان، وحدود NovaGoals لو موجود. */
    var maxGoals = (root.NovaGoals && root.NovaGoals.MAX_GOALS) || 5;
    var titles = {};
    (a.goals || []).concat(b.goals || []).forEach(function (g) {
      if (!g || !g.title || titles[g.title]) return;
      titles[g.title] = true;
      if (out.goals.length < maxGoals) out.goals.push(g);
    });

    return {
      state: out,
      added: {
        moments: Math.max(0, out.moments.length - beforeMoments),
        goals: Math.max(0, out.goals.length - (a.goals || []).length)
      }
    };
  }

  var api = { APP: APP, VERSION: VERSION, MAX_BYTES: MAX_BYTES, pack: pack, unpack: unpack, merge: merge };
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
  if (root) root.NovaExport = api;
})(typeof window !== 'undefined' ? window : (typeof globalThis !== 'undefined' ? globalThis : this));
