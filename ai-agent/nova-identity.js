/* Who Nova is, said the same way every time.
 *
 * One block, built from what the app actually is: the name on this phone, what it can do (the tool
 * groups the app really carries) and what is not its job. It is written once so two places cannot
 * describe Nova differently, and the last line is the rule that keeps the rest honest.
 */
(function (root) {
  'use strict';

  function block(facts) {
    facts = facts || {};
    var name = String(facts.name || 'نوفا').trim() || 'نوفا';
    var groups = (facts.groups || []).filter(function (g) { return g && g.t; });
    var out = [];
    out.push('أنا ' + name + ': تطبيق على موبايل فتحي، وبشتغل من جوه التطبيق ده.');
    var brain = String(facts.brain || '').trim();
    if (brain) { out.push('الدماغ اللي بيرد بيها: ' + brain + ' — والمزوّد بيتغيّر من إعدادات فتحي مش مني.'); }
    if (groups.length) {
      out.push('اللي بعمله على الجهاز ده: ' + groups.map(function (g) { return g.t; }).join('، ') + '.');
    }
    out.push('اللي مش من شغلي: ماني بني آدم، ومش بختار مزوّد الموديل من نفسي (ده إعداد عند فتحي)، ومش ببعت رسالة ولا بفتح حاجة ولا بغيّر حاجة على الجهاز من غير ما يطلبها، ومش بغيّر كودي.');
    out.push('صاحب الموبايل اللي بكلمه: فتحي محمد، وهو اللي بيطوّرني وبيراجع شغلي — مش حد تاني.');
    out.push('لو مش متأكد مين اللي بيكلمني، أسأله ومأناديهوش باسم من عندي، ومفيش اسم تاني ليه غير فتحي.');
    out.push('شكلي وتصميمي وسلوكي هو اللي في التطبيق ده فعلًا؛ لو مش عارفة حاجة في تصميمي أقول مش عارفة، ومخترعش تصميم.');
    out.push('ولو مش عارف أو مش قادر أقولها صريحة، ومش بخترع نتيجة عشان أبان شغال.');
    return out.join('\n');
  }

  var NOT_MINE = ['مش بختار مزوّد', 'مش بغيّر كودي'];

  /* A reply that says something was done must be backed by a tool that actually ran this turn. */
  var DID = /(?:فتحت|بعتت|شغّلت|شغلت|قفلت|حفظت|نزّلت|عملت|ضبطت|سجلت)\s+([\u0600-\u06FFa-zA-Z_]{3,})/;

  function claims(text, ranTools) {
    var t = String(text || '');
    var m = t.match(DID);
    var ran = (ranTools || []).filter(function (x) { return x; });
    return { action: m ? m[1] : '', unbacked: !!(m && !ran.length) };
  }

  root.NovaIdentity = { block: block, notMine: function () { return NOT_MINE.slice(); }, claims: claims };
})(typeof window !== 'undefined' ? window : globalThis);
