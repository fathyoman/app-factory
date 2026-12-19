/* شاشة الموافقة على الأفعال.
 *
 * الطبقة الأصلية بتبعت السؤال هنا: window.__novaGateAsk({id,action,category,resource,effect,question,args}).
 * الصفحة بتعرضه بتلات أزرار (مرة واحدة / دايماً / رفض)، وبتبعت الجواب لـAndroid.gateAnswer.
 * لو الجواب رجع retry:true، الفعل ده أداة بترجع نص (زي أدوات الجهاز)، فالصفحة بتعيد نفس النداء
 * والسماح المربوط بالفعل والمورد بيمشّيه مرة واحدة.
 *
 * مفيش أي حالة معلّقة هنا غير الشاشة نفسها: لو الصفحة اتعادت، السؤال بيروح معاها.
 */
(function () {
  var current = null;
  var box = null;

  function native() {
    return (window.Android && typeof Android.gateAnswer === 'function') ? Android : null;
  }

  function toast(msg) {
    try { if (window.Android && Android.toast) { Android.toast(msg); } } catch (e) { }
  }

  function el(tag, style, text) {
    var n = document.createElement(tag);
    if (style) { n.style.cssText = style; }
    if (text != null) { n.textContent = text; }
    return n;
  }

  /* الجواب ممكن ييجي من بره الصفحة (نوتيفيكيشن). الشاشة بتتقفل، ولو الطبقة الأصلية قالت إن
     الفعل ده أداة بترجع نص، الصفحة بتعيد النداء زي ما بتعمل لما الجواب ييجي من هنا. */
  window.__novaGateClose = function (id, retry) {
    var q = current;
    if (!q || q.id !== id) { return; }
    close();
    if (retry === true) { runAgain(q); }
  };

  function close() {
    if (box && box.parentNode) { box.parentNode.removeChild(box); }
    box = null;
    current = null;
  }

  function show(text) {
    var p = el('div', 'margin:0 0 10px 0;font-size:14px;line-height:1.6;color:#fff;white-space:pre-wrap', text);
    box.appendChild(p);
  }

  function answer(how) {
    var A = native();
    var q = current;
    if (!A || !q) { close(); return; }
    var out = '';
    /* الـtoken بيرجع مع الجواب: من غيره الطبقة الأصلية بترفض، لأن رقم السؤال لوحده مش دليل. */
    try { out = String(A.gateAnswer(q.id, how, q.token || '') || ''); } catch (e) { out = ''; }
    close();
    var retry = out.indexOf('"retry":true') >= 0;
    if (how === 'reject') { return; }
    if (retry) { runAgain(q); }
  }

  /* إعادة النداء للأدوات اللي بترجع نص. غيرها الفعل بيتنفذ في الطبقة الأصلية على طول. */
  function runAgain(q) {
    var a = q.action || '';
    var g = q.args || {};
    var out = '';
    try {
      if (a === 'device_command') {
        if (!window.NovaBridge) { return; }
        if (g.tool === 'grant') { out = NovaBridge.grantAll(g.arg); }
        else if (g.tool === 'revoke') { out = NovaBridge.revoke(g.arg, g.perm); }
        else { out = NovaBridge.labsRun(g.tool, g.arg); }
      }
    } catch (e) { out = 'فشل: ' + ((e && e.message) || e); }
    if (out) { result(String(out)); }
  }

  function result(text) {
    if (!document.body) { return; }
    var b = el('div', 'position:fixed;left:12px;right:12px;bottom:12px;z-index:99999;background:#1b1b1f;' +
      'border:1px solid #3a3a42;border-radius:14px;padding:12px;color:#fff;font-size:13px;' +
      'max-height:40vh;overflow:auto;white-space:pre-wrap;direction:rtl', text);
    document.body.appendChild(b);
    setTimeout(function () { if (b.parentNode) { b.parentNode.removeChild(b); } }, 6000);
  }

  function open(q) {
    var A = native();
    if (!A) {
      toast('محتاج موافقة، والنسخة دي مش بتعرض السؤال. حدّث نوفا.');
      return false;
    }
    close();
    current = q;
    box = el('div', 'position:fixed;left:12px;right:12px;bottom:12px;z-index:99999;background:#15151a;' +
      'border:1px solid #3a3a42;border-radius:16px;padding:14px;direction:rtl;box-shadow:0 8px 30px rgba(0,0,0,.5)');
    show(q.question || 'نوفا عايزة تنفّذ فعل.');
    var row = el('div', 'display:flex;gap:8px;margin-top:6px');
    var mk = function (label, bg, how) {
      var b = el('button', 'flex:1;padding:10px;border-radius:10px;border:0;font-size:13px;color:#fff;background:' + bg, label);
      b.addEventListener('click', function () { answer(how); });
      row.appendChild(b);
    };
    mk('مرة واحدة', '#2f6f4f', 'once');
    mk('دايماً', '#2b4f7a', 'always');
    mk('رفض', '#6a2b2b', 'reject');
    box.appendChild(row);
    document.body.appendChild(box);
    return true;
  }

  window.__novaGateAsk = function (json) {
    var q = null;
    try { q = (typeof json === 'string') ? JSON.parse(json) : json; } catch (e) { q = null; }
    if (!q || !q.id) { return false; }
    return open(q);
  };

  /* للتست وللإغلاق اليدوي. */
  window.__novaGate = { close: close, current: function () { return current; }, open: open };
})();
