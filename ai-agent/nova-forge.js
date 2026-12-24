/* nova-forge: نوفا بتصنع أدواتها بنفسها — قوالب جاهزة + تعبئة خانات، مش توليد كود.
 *
 * الفكرة: المستخدم يقول «عايز حاجة أعدّ بيها القهوة اللي بشربها»، فالصفحة تختار قالب العدّاد
 * من الكتالوج اللي هنا، وتملا الخانات (الاسم، الوحدة، القيمة، الأيقونة، اللون)، وتتسجل الأداة
 * في نفس نظام الأدوات (TOOLS) وفي خريطة النفس وفي التوجيه بالنية.
 *
 * الأمان (شرط، مش تفضيل):
 *   - الكود اللي بيشتغل هو القوالب اللي في الملف ده بس. الموديل ما بيكتبش كود خالص؛ بيختار
 *     template_id من قايمة مقفولة ويملا خانات.
 *   - الخانات بتتفلتر: النص بيتشال منه أي < أو > أو & (فمستحيل يقفل </script>)، الأرقام بتتحصر
 *     في مدى، واللون لازم يكون #rrggbb من البالِت.
 *   - كل أداة بتشتغل جوه iframe مقفول (sandbox="allow-scripts") من غير same-origin، ومعاها
 *     Content-Security-Policy بتمنع أي شبكة (default-src 'none'). الحفظ كله في الصفحة الأم،
 *     والأداة بتبعت حالتها برسالة.
 *   - مفيش eval ولا new Function على أي نص جاي من بره.
 *
 * الملف ده مستقل: بيتحمّل في الصفحة (window.NovaForge) وبيتقرا في التستات والبناء (node).
 */
(function (root) {
  'use strict';

  var SCHEMA = 1;
  var TOOLS_KEY = 'nova.forge.tools.v1';
  var STATE_KEY = 'nova.forge.state.v1';
  var PENDING_KEY = 'nova.forge.pending.v1';
  var MAX_TOOLS = 20;
  var MAX_NAME = 32;
  var MAX_TEXT = 600;
  var MADE_BY = 'نوفا';

  /* ---------- تخزين ---------- */
  var mem = {};
  function kv() {
    if (root.__novaForgeStore) { return root.__novaForgeStore; }
    try { if (typeof localStorage !== 'undefined' && localStorage) { return localStorage; } } catch (e) {}
    return mem;
  }
  function readJSON(key, def) {
    try {
      var raw = kv().getItem(key);
      if (!raw) { return def; }
      var v = JSON.parse(raw);
      return v == null ? def : v;
    } catch (e) { return def; }
  }
  function writeJSON(key, val) {
    try { kv().setItem(key, JSON.stringify(val)); return true; } catch (e) { return false; }
  }

  /* ---------- تنظيف المدخلات ---------- */
  /* نفس تطبيع البحث في الصفحة: تشكيل بيتشال، الهمزات والتاء المربوطة بتتوحّد، والأرقام العربية
     بتتحوّل لأرقام عادية. الحاجة الوحيدة اللي بتتغيّر في النص اللي بيتعرض هي الوسوم. */
  function norm(text) {
    return String(text == null ? '' : text).slice(0, MAX_TEXT).toLowerCase()
      .replace(/[\u0660-\u0669]/g, function (d) { return String(d.charCodeAt(0) - 0x0660); })
      .replace(/[\u06f0-\u06f9]/g, function (d) { return String(d.charCodeAt(0) - 0x06f0); })
      .replace(/[\u0610-\u061a\u064b-\u065f\u0670\u06d6-\u06ed\u0640]/g, '')
      .replace(/[\u0623\u0625\u0622\u0671]/g, '\u0627').replace(/\u0649/g, '\u064a').replace(/\u0629/g, '\u0647')
      .replace(/\u0624/g, '\u0648').replace(/\u0626/g, '\u064a')
      .replace(/[\u060c\u061b\u061f\u066a-\u066d\u06d4]+/g, ' ')
      .replace(/[^\u0600-\u06ff0-9a-z ]+/g, ' ')
      .replace(/\s+/g, ' ').trim();
  }
  /* نص بيتعرض: ممنوع فيه < > & وخنازير التحكم. الطول محدود. */
  function cleanText(value, max) {
    var s = String(value == null ? '' : value);
    s = s.replace(/[<>&]/g, ' ').replace(/[\u0000-\u001f\u007f]/g, ' ').replace(/\s+/g, ' ').trim();
    var cap = max || MAX_NAME;
    return s.length > cap ? s.slice(0, cap).trim() : s;
  }
  function cleanNumber(value, min, max, def) {
    var n = typeof value === 'number' ? value : parseFloat(String(value == null ? '' : value).replace(',', '.'));
    if (!isFinite(n)) { n = def; }
    if (n < min) { n = min; }
    if (n > max) { n = max; }
    return Math.round(n * 1000) / 1000;
  }
  var COLORS = ['#4f8cff', '#a56bff', '#2dd4bf', '#f59e0b', '#ef4444', '#22c55e'];
  function cleanColor(value, fallback) {
    var s = String(value == null ? '' : value).toLowerCase();
    if (/^#[0-9a-f]{6}$/.test(s) && COLORS.indexOf(s) >= 0) { return s; }
    return fallback || COLORS[0];
  }
  function cleanIcon(value, fallback) {
    var s = String(value == null ? '' : value).replace(/[<>&\s]/g, '');
    /* إيموجي واحد بس: أول بايتين UTF-16 اللي بيمثلوا رمز واحد تقريبًا. */
    if (!s) { return fallback || '🧩'; }
    var out = '';
    for (var i = 0; i < s.length && out.length < 8; i += 1) { out += s.charAt(i); }
    return out;
  }

  /* ---------- القوالب ---------- */
  /* كل قالب: id، اسم، أيقونة، وصف قصير، خانات، كلمات مصرية بتدل عليه، ودالة بتبني الصفحة.
     القالب نفسه هو اللي بيشتغل؛ الخانات بتوصل له كـCFG جوه <script type="application/json">. */
  var BASE_CSS = ''
    + '*{box-sizing:border-box}html,body{margin:0;padding:0;background:transparent;color:#e3e3e3;'
    + 'font-family:system-ui,-apple-system,"Segoe UI",Roboto,sans-serif}'
    + '.wrap{padding:14px 12px 18px}'
    + '.hd{display:flex;align-items:center;gap:10px;margin:0 2px 12px}'
    + '.hd .ic{width:38px;height:38px;border-radius:12px;display:flex;align-items:center;justify-content:center;font-size:20px}'
    + '.hd .nm{font-size:16px;font-weight:700}'
    + '.hd .sub{font-size:12px;color:#9aa0a6;margin-top:2px}'
    + '.big{font-size:56px;font-weight:800;text-align:center;margin:6px 0 0;line-height:1.1}'
    + '.unit{text-align:center;color:#9aa0a6;font-size:14px;margin:2px 0 14px}'
    + '.btns{display:flex;gap:10px;justify-content:center;flex-wrap:wrap}'
    + 'button{font-family:inherit;border:0;border-radius:14px;padding:13px 18px;font-size:16px;font-weight:700;color:#062e6f;background:#a8c7fa}'
    + 'button.gh{background:#2a2b2d;color:#e3e3e3}'
    + 'button:active{transform:scale(.97)}'
    + '.row{display:flex;align-items:center;gap:10px;padding:10px 4px;border-bottom:1px solid #2a2b2d}'
    + '.row:last-child{border-bottom:0}'
    + '.row .tx{flex:1;font-size:15px}'
    + '.row.done .tx{color:#6b7280;text-decoration:line-through}'
    + 'input[type=text],input[type=number],textarea{width:100%;background:#131314;color:#e3e3e3;border:1px solid #3c4043;'
    + 'border-radius:12px;padding:11px 12px;font-size:15px;font-family:inherit}'
    + 'textarea{min-height:150px;resize:vertical;line-height:1.6}'
    + '.note{font-size:12px;color:#9aa0a6;margin-top:8px;text-align:center}'
    + '.grid{display:grid;grid-template-columns:repeat(4,1fr);gap:8px;margin-top:10px}'
    + '.grid button{padding:16px 0;font-size:18px;background:#1e1f20;color:#e3e3e3}'
    + '.out{background:#131314;border:1px solid #3c4043;border-radius:12px;padding:12px;font-size:22px;text-align:left;direction:ltr;min-height:48px}';

  var COMMON_JS = ''
    + 'var ST={};function save(){try{parent.postMessage({__forge:"state",id:CFG.id,state:ST},"*");}catch(e){}}'
    + 'function onState(s){ST=(s&&typeof s==="object")?s:{};if(typeof draw==="function"){draw();}}'
    + 'window.addEventListener("message",function(ev){var d=ev.data||{};if(d&&d.__forge==="init"){onState(d.state);}});'
    + 'try{parent.postMessage({__forge:"ready",id:CFG.id},"*");}catch(e){}'
    + 'function el(id){return document.getElementById(id);}';

  function jsonForScript(value) {
    /* < بيتحوّل لـ\u003c: ده اللي بيمنع أي نص من إنه يقفل الـscript. */
    return JSON.stringify(value).replace(/</g, '\\u003c').replace(/\u2028/g, '\\u2028').replace(/\u2029/g, '\\u2029');
  }

  function shell(cfg, extraCss, body, script) {
    return '<!DOCTYPE html><html lang="ar" dir="rtl"><head><meta charset="utf-8">'
      + '<meta http-equiv="Content-Security-Policy" content="default-src \'none\'; style-src \'unsafe-inline\'; script-src \'unsafe-inline\'">'
      + '<meta name="viewport" content="width=device-width,initial-scale=1">'
      + '<style>' + BASE_CSS + extraCss + '</style></head><body><div class="wrap">'
      + '<div class="hd"><div class="ic" style="background:' + cfg.color + '22;color:' + cfg.color + '">' + cfg.icon + '</div>'
      + '<div><div class="nm">' + cfg.name + '</div><div class="sub">' + cfg.hint + '</div></div></div>'
      + body + '</div>'
      + '<script>var CFG=' + jsonForScript(cfg) + ';' + COMMON_JS + script + '</script></body></html>';
  }

  var TEMPLATES = [
    {
      id: 'counter',
      name: 'عدّاد',
      icon: '🔢',
      blurb: 'بتدوس فتزيد واحد، وبيفضل محفوظ',
      defaultName: 'عدّاد',
      defaultUnit: 'مرة',
      slots: ['name', 'unit', 'initial', 'step', 'icon', 'color'],
      cues: { 'اعد': 3, 'اعدد': 3, 'عداد': 3, 'عد': 2, 'كام مره': 3, 'مرات': 2, 'مره': 1, 'كوبايه': 1, 'بشربها': 1, 'سجاير': 2 },
      defaults: function () { return { name: 'عدّاد', unit: 'مرة', initial: 0, step: 1, icon: '🔢', color: '#4f8cff' }; },
      html: function (cfg) {
        return shell(cfg, '.big{color:' + cfg.color + '}',
          '<div class="big" id="v">0</div><div class="unit" id="u"></div>'
          + '<div class="btns"><button class="gh" id="minus">−</button><button id="plus">+</button>'
          + '<button class="gh" id="reset">تصفير</button></div>'
          + '<div class="note">كل دوسة بتتحفظ على الموبايل</div>',
          'var init=CFG.initial||0;var step=CFG.step||1;'
          + 'function draw(){if(typeof ST.value!=="number"){ST.value=init;}el("v").textContent=ST.value;el("u").textContent=CFG.unit;}'
          + 'el("plus").onclick=function(){ST.value=(Number(ST.value)||0)+step;draw();save();};'
          + 'el("minus").onclick=function(){ST.value=(Number(ST.value)||0)-step;draw();save();};'
          + 'el("reset").onclick=function(){ST.value=init;draw();save();};'
          + 'draw();');
      }
    },
    {
      id: 'checklist',
      name: 'قايمة',
      icon: '☑️',
      blurb: 'قايمة حاجات تعلّم عليها وتشيلها',
      defaultName: 'قايمة',
      defaultUnit: '',
      slots: ['name', 'items', 'icon', 'color'],
      cues: { 'قايمه': 3, 'قائمه': 3, 'لسته': 3, 'ليسته': 3, 'تشيك': 3, 'شيك ليست': 3, 'مشتريات': 3, 'هجيبها': 2, 'هشتري': 2, 'حاجات اشتريها': 2 },
      defaults: function () { return { name: 'قايمة', items: [], icon: '☑️', color: '#22c55e' }; },
      html: function (cfg) {
        return shell(cfg, '.add{display:flex;gap:8px;margin-top:10px}.add button{padding:11px 14px;font-size:14px}',
          '<div id="list"></div>'
          + '<div class="add"><input type="text" id="tx" placeholder="اكتب حاجة وضيفها"><button id="add">ضيف</button></div>'
          + '<div class="note" id="cnt"></div>',
          'function draw(){var box=el("list");box.innerHTML="";var items=Array.isArray(ST.items)?ST.items:[];'
          + 'items.forEach(function(it,i){var d=document.createElement("div");d.className="row"+(it.done?" done":"");'
          + 'var b=document.createElement("button");b.className="gh";b.style.padding="8px 12px";b.textContent=it.done?"↺":"✓";'
          + 'b.onclick=function(){it.done=!it.done;save();draw();};'
          + 'var t=document.createElement("div");t.className="tx";t.textContent=it.text;'
          + 'var x=document.createElement("button");x.className="gh";x.style.padding="8px 12px";x.textContent="✕";'
          + 'x.onclick=function(){items.splice(i,1);ST.items=items;save();draw();};'
          + 'd.appendChild(b);d.appendChild(t);d.appendChild(x);box.appendChild(d);});'
          + 'var left=items.filter(function(i){return !i.done;}).length;'
          + 'el("cnt").textContent=items.length?(left+" فاضل من "+items.length):"القايمة فاضية — ضيف أول حاجة";}'
          + 'el("add").onclick=function(){var v=(el("tx").value||"").trim();if(!v){return;}'
          + 'ST.items=(Array.isArray(ST.items)?ST.items:[]);ST.items.push({text:v.slice(0,80),done:false});el("tx").value="";save();draw();};'
          + 'if(!Array.isArray(ST.items)&&CFG.items&&CFG.items.length){ST.items=CFG.items.map(function(t){return {text:String(t).slice(0,80),done:false};});}'
          + 'draw();');
      }
    },
    {
      id: 'timer',
      name: 'مؤقت',
      icon: '⏳',
      blurb: 'بيعد تنازلي من الوقت اللي تحدده',
      defaultName: 'مؤقت',
      defaultUnit: 'دقيقة',
      slots: ['name', 'minutes', 'icon', 'color'],
      cues: { 'مؤقت': 3, 'موقت': 3, 'تايمر': 3, 'تایمر': 3, 'تنازلي': 3, 'دقايق': 2, 'دقيقه': 2, 'ثواني': 2, 'عجين': 2, 'ربع ساعه': 2 },
      defaults: function () { return { name: 'مؤقت', minutes: 10, icon: '⏳', color: '#f59e0b' }; },
      html: function (cfg) {
        return shell(cfg, '.big{color:' + cfg.color + ';font-variant-numeric:tabular-nums;direction:ltr}',
          '<div class="big" id="v">00:00</div><div class="unit" id="u"></div>'
          + '<div class="btns"><button id="go">ابدأ</button><button class="gh" id="stop">وقف</button>'
          + '<button class="gh" id="reset">من الأول</button></div>'
          + '<div class="note">المؤقت بيشتغل والتطبيق مفتوح، وبيتحفظ لو رجعت له</div>',
          'var total=Math.max(1,Math.round((CFG.minutes||10)*60));var left=total;var run=false;var endAt=0;var tick=0;'
          + 'function paint(){var s=Math.max(0,Math.round(left));el("v").textContent=("0"+Math.floor(s/60)).slice(-2)+":"+("0"+(s%60)).slice(-2);el("u").textContent=run?"شغال":(s===0?"خلص":"واقف");}'
          + 'function draw(){if(typeof ST.left==="number"){left=ST.left;}if(ST.endAt&&ST.running){endAt=ST.endAt;run=true;left=(endAt-Date.now())/1000;if(left<=0){left=0;run=false;}}paint();if(run){clearInterval(tick);tick=setInterval(step,250);}}'
          + 'function step(){left=(endAt-Date.now())/1000;if(left<=0){left=0;run=false;clearInterval(tick);ST.running=false;ST.left=0;save();}paint();}'
          + 'el("go").onclick=function(){if(run){return;}if(left<=0){left=total;}endAt=Date.now()+left*1000;run=true;ST.running=true;ST.endAt=endAt;ST.left=left;save();clearInterval(tick);tick=setInterval(step,250);paint();};'
          + 'el("stop").onclick=function(){run=false;clearInterval(tick);ST.running=false;ST.left=left;save();paint();};'
          + 'el("reset").onclick=function(){run=false;clearInterval(tick);left=total;ST.running=false;ST.left=total;ST.endAt=0;save();paint();};'
          + 'draw();');
      }
    },
    {
      id: 'calc',
      name: 'حاسبة',
      icon: '🧮',
      blurb: 'جمع وطرح وضرب وقسمة بالأرقام',
      defaultName: 'حاسبة',
      defaultUnit: '',
      slots: ['name', 'icon', 'color'],
      cues: { 'حاسبه': 3, 'اله حاسبه': 3, 'احسب': 2, 'طرح': 2, 'جمع': 2, 'ناتج': 2, 'حساب': 1 },
      defaults: function () { return { name: 'حاسبة', icon: '🧮', color: '#a56bff' }; },
      html: function (cfg) {
        return shell(cfg, '.out{margin-bottom:10px}',
          '<div class="out" id="out">0</div>'
          + '<div class="grid" id="pad"></div><div class="note">الحساب بيتم جوه الأداة، من غير نت</div>',
          'var keys=["7","8","9","/","4","5","6","*","1","2","3","-","0",".","=","+"];'
          + 'function draw(){el("out").textContent=(ST.expr||"0");}'
          + 'function calc(src){'
          + '  var s=String(src||"").replace(/\\s+/g,"");if(!/^[0-9+\\-*/.]+$/.test(s)){return null;}'
          + '  var i=0;function num(){var st=i;while(i<s.length&&/[0-9.]/.test(s.charAt(i))){i++;}return parseFloat(s.slice(st,i));}'
          + '  function term(){var v=num();if(!isFinite(v)){throw 0;}while(i<s.length&&(s.charAt(i)==="*"||s.charAt(i)==="/")){var op=s.charAt(i++);var r=num();if(!isFinite(r)){throw 0;}if(op==="/"&&r===0){throw 0;}v=op==="*"?v*r:v/r;}return v;}'
          + '  function expr(){var v=term();while(i<s.length&&(s.charAt(i)==="+"||s.charAt(i)==="-")){var op=s.charAt(i++);var r=term();v=op==="+"?v+r:v-r;}return v;}'
          + '  try{var out=expr();if(i!==s.length){return null;}return Math.round(out*1e6)/1e6;}catch(e){return null;}'
          + '}'
          + 'function press(k){var e=String(ST.expr||"");if(k==="="){var r=calc(e);ST.expr=(r==null?"غلط":String(r));}else{ST.expr=(e==="0"&&/[0-9.]/.test(k))?k:e+k;}save();draw();}'
          + 'keys.forEach(function(k){var b=document.createElement("button");b.textContent=k;b.onclick=function(){press(k);};el("pad").appendChild(b);});'
          + 'var c=document.createElement("button");c.className="gh";c.textContent="مسح";c.style.gridColumn="span 4";'
          + 'c.onclick=function(){ST.expr="0";save();draw();};el("pad").appendChild(c);'
          + 'draw();');
      }
    },
    {
      id: 'notes',
      name: 'لوحة ملاحظات',
      icon: '📝',
      blurb: 'بتكتب فيها وبتتحفظ لوحدها',
      defaultName: 'ملاحظاتي',
      defaultUnit: '',
      slots: ['name', 'text', 'icon', 'color'],
      cues: { 'ملاحظات': 3, 'لوحه': 2, 'دفتر': 3, 'مذكرات': 3, 'افكار': 2, 'اكتب فيها': 2, 'نوته': 2, 'مفكره': 3 },
      defaults: function () { return { name: 'ملاحظاتي', text: '', icon: '📝', color: '#2dd4bf' }; },
      html: function (cfg) {
        return shell(cfg, 'textarea{min-height:260px}',
          '<textarea id="tx" placeholder="اكتب هنا..."></textarea><div class="note" id="st">بتتحفظ لوحدها</div>',
          'var t=0;function draw(){if(typeof ST.text==="string"){el("tx").value=ST.text;}else if(CFG.text){el("tx").value=CFG.text;}}'
          + 'el("tx").oninput=function(){ST.text=el("tx").value.slice(0,4000);el("st").textContent="بيتحفظ...";clearTimeout(t);t=setTimeout(function(){save();el("st").textContent="اتحفظت";},600);};'
          + 'draw();');
      }
    },
    {
      id: 'tracker',
      name: 'متتبّع',
      icon: '📈',
      blurb: 'بيسجل رقم مع الوقت ويعرض آخر قيمة والمجموع',
      defaultName: 'متتبّع',
      defaultUnit: 'قيمة',
      slots: ['name', 'unit', 'target', 'icon', 'color'],
      cues: { 'متتبع': 3, 'اتتبع': 3, 'اتابع': 3, 'تتبع': 3, 'اتبع': 3, 'وزني': 3, 'وزن': 2, 'صفحات': 2, 'مصاريف': 2, 'كل اسبوع': 2, 'هدف': 1 },
      defaults: function () { return { name: 'متتبّع', unit: 'قيمة', target: 0, icon: '📈', color: '#ef4444' }; },
      html: function (cfg) {
        return shell(cfg, '.big{font-size:44px;color:' + cfg.color + '}.log{max-height:190px;overflow:auto;margin-top:10px}',
          '<div class="big" id="v">0</div><div class="unit" id="u"></div>'
          + '<div class="add" style="display:flex;gap:8px;margin-top:6px"><input type="number" id="n" placeholder="الرقم النهارده">'
          + '<button id="add">سجّل</button></div><div class="log" id="log"></div><div class="note" id="sum"></div>',
          'function draw(){var log=Array.isArray(ST.log)?ST.log:[];var last=log.length?log[log.length-1].v:(Number(CFG.target)||0);'
          + 'el("v").textContent=last;el("u").textContent=CFG.unit;'
          + 'var box=el("log");box.innerHTML="";log.slice(-12).reverse().forEach(function(r){var d=document.createElement("div");d.className="row";'
          + 'var t=document.createElement("div");t.className="tx";t.textContent=new Date(r.t).toLocaleString("ar-EG");'
          + 'var b=document.createElement("div");b.style.fontWeight="700";b.textContent=r.v;d.appendChild(t);d.appendChild(b);box.appendChild(d);});'
          + 'var total=log.reduce(function(a,r){return a+Number(r.v||0);},0);'
          + 'el("sum").textContent=log.length?(log.length+" تسجيل · المجموع "+Math.round(total*100)/100):"مفيش تسجيل لسه";}'
          + 'el("add").onclick=function(){var v=parseFloat(el("n").value);if(!isFinite(v)){return;}'
          + 'ST.log=(Array.isArray(ST.log)?ST.log:[]);ST.log.push({t:Date.now(),v:Math.round(v*100)/100});if(ST.log.length>200){ST.log=ST.log.slice(-200);}'
          + 'el("n").value="";save();draw();};'
          + 'draw();');
      }
    },
    {
      id: 'reminder',
      name: 'تذكير متكرر',
      icon: '🔔',
      blurb: 'بيفكرك كل مدة ثابتة وإنت فاتح التطبيق',
      defaultName: 'تذكير',
      defaultUnit: 'دقيقة',
      slots: ['name', 'every', 'icon', 'color'],
      cues: { 'متكرر': 3, 'كل ساعتين': 3, 'كل ساعه': 2, 'كل يوم': 2, 'كل نص ساعه': 2, 'تذكير': 2, 'منبه': 1 },
      defaults: function () { return { name: 'تذكير', every: 60, icon: '🔔', color: '#4f8cff' }; },
      html: function (cfg) {
        return shell(cfg, '.big{color:' + cfg.color + '}',
          '<div class="big" id="v">—</div><div class="unit" id="u"></div>'
          + '<div class="btns"><button id="go">شغّل</button><button class="gh" id="stop">وقف</button><button class="gh" id="hit">فكرني دلوقتي</button></div>'
          + '<div class="note">التنبيه بيظهر وإنت فاتح التطبيق. للمنبه الحقيقي قوللي «فكرني بعد ساعة»</div>',
          'var every=Math.max(1,Math.round(Number(CFG.every)||60));var t=0;'
          + 'function draw(){el("u").textContent="كل "+every+" دقيقة"+(ST.count?(" · "+ST.count+" مرة"):"");'
          + 'if(!ST.running){el("v").textContent="واقف";return;}var left=Math.max(0,Math.round((ST.nextAt-Date.now())/60000));el("v").textContent=left+" د";}'
          + 'function fire(){ST.count=(Number(ST.count)||0)+1;ST.lastAt=Date.now();ST.nextAt=Date.now()+every*60000;save();'
          + 'try{parent.postMessage({__forge:"remind",id:CFG.id,name:CFG.name},"*");}catch(e){}draw();}'
          + 'el("go").onclick=function(){ST.running=true;ST.nextAt=Date.now()+every*60000;save();clearInterval(t);t=setInterval(function(){if(Date.now()>=(ST.nextAt||0)){fire();}},5000);draw();};'
          + 'el("stop").onclick=function(){ST.running=false;clearInterval(t);save();draw();};'
          + 'el("hit").onclick=fire;'
          + 'if(ST.running){clearInterval(t);t=setInterval(function(){if(Date.now()>=(ST.nextAt||0)){fire();}},5000);}'
          + 'draw();');
      }
    }
  ];

  var BY_ID = {};
  TEMPLATES.forEach(function (t) { BY_ID[t.id] = t; });

  /* ---------- التصنيف: نص مصري → قالب ---------- */
  function scoresFor(text) {
    var n = ' ' + norm(text) + ' ';
    var out = [];
    TEMPLATES.forEach(function (t) {
      var score = 0;
      Object.keys(t.cues).forEach(function (cue) {
        if (n.indexOf(' ' + cue + ' ') >= 0) { score += t.cues[cue]; }
      });
      out.push({ id: t.id, score: score });
    });
    return out;
  }
  function rank(text) {
    return scoresFor(text).slice().sort(function (a, b) {
      if (b.score !== a.score) { return b.score - a.score; }
      return TEMPLATES.findIndex(function (t) { return t.id === a.id; }) - TEMPLATES.findIndex(function (t) { return t.id === b.id; });
    });
  }
  /* الحتمية: أعلى مجموع بيكسب. التعادل أو الصفر معناه «مش واضح» — وبنعمل سؤال واحد بس. */
  function pick(text) {
    var r = rank(text);
    if (!r.length || r[0].score <= 0) { return { id: '', score: 0, tie: false }; }
    var tie = r[1] && r[1].score === r[0].score;
    return { id: tie ? '' : r[0].id, score: r[0].score, tie: !!tie, options: [r[0].id, r[1] ? r[1].id : ''] };
  }

  /* الكائن اللي بنعدّه: أقرب اسم بعد شيل كلمات الطلب. لو مفيش، اسم القالب الافتراضي. */
  var FILLER = { 'عايز': 1, 'عاوز': 1, 'عايزه': 1, 'محتاج': 1, 'محتاجه': 1, 'اعمل': 1, 'اعملي': 1, 'اصنع': 1, 'اصنعي': 1, 'ليا': 1, 'لي': 1, 'حاجه': 1, 'اداه': 1, 'برنامج': 1, 'تطبيق': 1, 'صغير': 1, 'صغيره': 1, 'بس': 1, 'عشان': 1, 'علشان': 1, 'علي': 1, 'في': 1, 'من': 1, 'اللي': 1, 'بها': 1, 'بيها': 1, 'بيه': 1, 'ال': 1, 'و': 1, 'انا': 1, 'دلوقتي': 1, 'كام': 1, 'قد': 1, 'ايه': 1, 'اي': 1, 'يا': 1, 'نوفا': 1, 'بشربها': 1, 'بشرب': 1, 'اشرب': 1, 'او': 1, 'ولا': 1, 'اللي': 1, 'اكتب': 1, 'اكتبي': 1, 'اسجل': 1, 'سجل': 1, 'فيها': 1, 'فيه': 1, 'بسيط': 1, 'بسيطه': 1, 'اله': 1, 'الي': 1, 'عن': 1, 'عليه': 1 };
  var TIME_WORDS = { 'ربع': 1, 'نص': 1, 'ساعه': 1, 'ساعتين': 1, 'دقايق': 1, 'دقيقه': 1, 'ثواني': 1, 'يوم': 1, 'اسبوع': 1, 'شهر': 1, 'الصبح': 1, 'بالليل': 1, 'كل': 1 };
  /* كل كلمات القوالب نفسها مش جزء من اسم الأداة: «اعملي عداد للقهوة» اسمها «عدّاد القهوة» مش
     «عدّاد عداد القهوة». */
  var CUE_WORDS = (function () {
    var s = {};
    TEMPLATES.forEach(function (t) { Object.keys(t.cues).forEach(function (c) { s[c] = 1; }); });
    return s;
  })();
  function subject(text) {
    var raw = String(text == null ? '' : text).split(/\s+/);
    var keep = [];
    for (var i = 0; i < raw.length; i += 1) {
      var w = raw[i].replace(/[^\u0600-\u06ff0-9a-zA-Z]/g, '');
      var t = norm(w);
      if (!t || FILLER[t] || TIME_WORDS[t] || CUE_WORDS[t] || /^[0-9]+$/.test(t) || t.length < 3) { continue; }
      var word = w;
      if (/^لل/.test(word)) { word = 'ال' + word.slice(2); }
      else if (/^ل/.test(word) && word.length > 4) { word = word.slice(1); }
      keep.push(word);
      if (keep.length >= 1) { break; }
    }
    return keep.join(' ');
  }
  var UNIT_HINTS = { 'قهوه': 'كوباية', 'مياه': 'كوباية', 'ميه': 'كوباية', 'سجاير': 'سيجارة', 'صفحات': 'صفحة', 'كتب': 'كتاب', 'تمرين': 'تمرين', 'خطوات': 'خطوة', 'ورد': 'صفحة' };
  var ICON_HINTS = { 'قهوه': '☕', 'مياه': '💧', 'ميه': '💧', 'سجاير': '🚬', 'صفحات': '📖', 'كتب': '📚', 'تمرين': '🏋️', 'خطوات': '👟', 'مشتريات': '🛒', 'سوق': '🛒', 'فلوس': '💰', 'مصاريف': '💸', 'وزن': '⚖️', 'ورد': '📿', 'عجين': '🍞', 'شغل': '💼', 'مهام': '📋' };
  function hintFor(map, text, def) {
    var n = norm(text);
    var keys = Object.keys(map);
    for (var i = 0; i < keys.length; i += 1) { if (n.indexOf(keys[i]) >= 0) { return map[keys[i]]; } }
    return def;
  }
  function firstNumber(text, def) {
    var m = norm(text).match(/([0-9]+(?:[.][0-9]+)?)/);
    if (!m) { return def; }
    var n = parseFloat(m[1]);
    return isFinite(n) ? n : def;
  }
  function colorFor(seed) {
    var s = String(seed || ''), h = 0;
    for (var i = 0; i < s.length; i += 1) { h = (h * 31 + s.charCodeAt(i)) % 9973; }
    return COLORS[h % COLORS.length];
  }

  function slotsFor(templateId, text, given) {
    var t = BY_ID[templateId];
    if (!t) { return null; }
    var d = t.defaults();
    var g = given && typeof given === 'object' ? given : {};
    var subj = subject(text);
    var name = cleanText(g.name, MAX_NAME) || (subj ? t.name + ' ' + subj : d.name);
    var out = {
      name: name.slice(0, MAX_NAME),
      icon: cleanIcon(g.icon || hintFor(ICON_HINTS, text, d.icon), d.icon),
      color: cleanColor(g.color, colorFor(name))
    };
    if (templateId === 'counter') {
      out.unit = cleanText(g.unit, 20) || hintFor(UNIT_HINTS, text, d.unit);
      out.initial = cleanNumber(g.initial != null ? g.initial : 0, -1000000, 1000000, 0);
      out.step = cleanNumber(g.step != null ? g.step : 1, 1, 100, 1);
    } else if (templateId === 'timer') {
      var mins = g.minutes != null ? g.minutes : firstNumber(text, 0);
      if (!mins) { mins = d.minutes; }
      /* «ربع ساعة» و«نص ساعة» مش أرقام؛ بتتحوّل هنا. */
      var n = norm(text);
      if (/ربع ساعه/.test(n)) { mins = 15; }
      if (/نص ساعه/.test(n)) { mins = 30; }
      if (/ساعه/.test(n) && !/نص|ربع/.test(n) && !/[0-9]/.test(n)) { mins = 60; }
      out.minutes = cleanNumber(mins, 1, 180, 10);
    } else if (templateId === 'checklist') {
      out.items = (Array.isArray(g.items) ? g.items : []).map(function (x) { return cleanText(x, 80); }).filter(Boolean).slice(0, 20);
    } else if (templateId === 'notes') {
      out.text = cleanText(g.text, 2000);
    } else if (templateId === 'tracker') {
      out.unit = cleanText(g.unit, 20) || hintFor(UNIT_HINTS, text, d.unit);
      out.target = cleanNumber(g.target != null ? g.target : 0, -1000000, 1000000, 0);
    } else if (templateId === 'reminder') {
      var ev = g.every != null ? g.every : firstNumber(text, 0);
      if (!ev) { ev = d.every; }
      var nn = norm(text);
      if (/كل نص ساعه/.test(nn)) { ev = 30; }
      if (/كل ساعتين/.test(nn)) { ev = 120; }
      if (/كل ساعه/.test(nn) && !/ساعتين|نص/.test(nn)) { ev = 60; }
      out.every = cleanNumber(ev, 1, 1440, 60);
    }
    return out;
  }

  /* ---------- السجل ---------- */
  function all() {
    var list = readJSON(TOOLS_KEY, []);
    return Array.isArray(list) ? list.filter(function (r) { return r && r.id && BY_ID[r.template]; }) : [];
  }
  function save(list) { return writeJSON(TOOLS_KEY, list.slice(-MAX_TOOLS)); }
  function states() { return readJSON(STATE_KEY, {}); }
  function stateOf(id) {
    var s = states();
    return s && typeof s === 'object' && s[id] && typeof s[id] === 'object' ? s[id] : {};
  }
  function setState(id, patch) {
    var s = states();
    if (!s || typeof s !== 'object') { s = {}; }
    var cur = s[id] && typeof s[id] === 'object' ? s[id] : {};
    /* حالة محدودة الحجم: مفتاح مفتاح، وقيمة نصية/رقمية/مصفوفة قصيرة بس. */
    Object.keys(patch || {}).forEach(function (k) {
      if (!/^[a-zA-Z][a-zA-Z0-9_]{0,20}$/.test(k)) { return; }
      var v = patch[k];
      if (typeof v === 'number' || typeof v === 'boolean') { cur[k] = v; }
      else if (typeof v === 'string') { cur[k] = v.slice(0, 4000); }
      else if (Array.isArray(v)) { cur[k] = v.slice(0, 200).map(function (x) {
        if (typeof x === 'number' || typeof x === 'boolean') { return x; }
        if (typeof x === 'string') { return x.slice(0, 120); }
        if (x && typeof x === 'object') { return { t: Number(x.t) || 0, v: Number(x.v) || 0, text: String(x.text == null ? '' : x.text).slice(0, 80), done: !!x.done }; }
        return null;
      }).filter(function (x) { return x !== null; }); }
    });
    s[id] = cur;
    writeJSON(STATE_KEY, s);
    return cur;
  }
  function resetState(id) {
    var s = states();
    if (s && typeof s === 'object' && s[id]) { delete s[id]; writeJSON(STATE_KEY, s); }
  }
  function removeState(id) {
    var s = states();
    if (s && s[id]) { delete s[id]; writeJSON(STATE_KEY, s); }
  }
  function slug(text) {
    return norm(text).replace(/[^a-z0-9]+/g, '_').replace(/^_+|_+$/g, '').slice(0, 14);
  }
  function declName(rec) {
    var tail = String(rec.id || '').replace(/[^a-z0-9]/g, '').slice(-6);
    return 'forge_' + rec.template + '_' + tail;
  }
  function create(spec) {
    var s = spec && typeof spec === 'object' ? spec : {};
    var templateId = String(s.template || '').trim();
    var text = String(s.description || '').slice(0, MAX_TEXT);
    if (!BY_ID[templateId]) {
      var picked = pick(text);
      if (!picked.id) { return { ok: false, reason: 'template_unclear', options: picked.options || [] }; }
      templateId = picked.id;
    }
    var slots = slotsFor(templateId, text, s.slots);
    if (!slots) { return { ok: false, reason: 'template_unknown' }; }
    var list = all();
    if (list.length >= MAX_TOOLS) { return { ok: false, reason: 'too_many', max: MAX_TOOLS }; }
    var now = typeof s.now === 'number' && isFinite(s.now) ? s.now : Date.now();
    var rec = {
      id: 'f' + now.toString(36) + Math.floor(Math.random() * 1296).toString(36),
      template: templateId,
      slots: slots,
      madeBy: MADE_BY,
      madeAt: now,
      from: text.slice(0, 160)
    };
    list.push(rec);
    if (!save(list)) { return { ok: false, reason: 'storage_full' }; }
    return { ok: true, tool: rec };
  }
  function find(query) {
    var q = norm(query);
    if (!q) { return null; }
    var list = all();
    var best = null, bestScore = 0;
    list.forEach(function (r) {
      var n = norm(r.slots.name);
      var score = 0;
      if (q.indexOf(n) >= 0 && n) { score = 10 + n.length; }
      else {
        n.split(' ').forEach(function (w) { if (w.length > 2 && q.indexOf(w) >= 0) { score += 2; } });
      }
      if (score > bestScore) { bestScore = score; best = r; }
    });
    return best;
  }
  function remove(queryOrId) {
    var list = all();
    var id = String(queryOrId || '');
    var rec = null;
    list.forEach(function (r) { if (r.id === id) { rec = r; } });
    if (!rec) { rec = find(queryOrId); }
    if (!rec) { return { ok: false, reason: 'not_found' }; }
    save(list.filter(function (r) { return r.id !== rec.id; }));
    removeState(rec.id);
    return { ok: true, tool: rec };
  }

  /* ---------- التعريف للموديل ---------- */
  function description(rec) {
    var t = BY_ID[rec.template];
    var s = rec.slots || {};
    var bits = ['أداة صنعتها نوفا من كلام المستخدم: ' + t.name + ' اسمها «' + s.name + '».'];
    if (rec.template === 'counter') { bits.push('عدّاد بوحدة ' + s.unit + '، القيمة الابتدائية ' + s.initial + '.'); }
    if (rec.template === 'timer') { bits.push('مؤقت ' + s.minutes + ' دقيقة.'); }
    if (rec.template === 'checklist') { bits.push('قايمة حاجات تتعلم.'); }
    if (rec.template === 'tracker') { bits.push('متتبّع رقم بوحدة ' + s.unit + '.'); }
    if (rec.template === 'notes') { bits.push('لوحة ملاحظات.'); }
    if (rec.template === 'calc') { bits.push('حاسبة حساب بسيط.'); }
    if (rec.template === 'reminder') { bits.push('تذكير متكرر كل ' + s.every + ' دقيقة.'); }
    bits.push('action=get تقرا الحالة، action=add تزوّد، action=set تحدّد قيمة، action=reset ترجّعها من الأول.');
    return bits.join(' ');
  }
  function declarations() {
    return all().map(function (rec) {
      return {
        name: declName(rec),
        description: description(rec),
        parameters: {
          type: 'OBJECT',
          properties: {
            action: { type: 'STRING', description: 'get أو add أو set أو reset' },
            value: { type: 'NUMBER', description: 'الرقم في add وset' }
          },
          required: ['action']
        }
      };
    });
  }
  function byDecl(name) {
    var list = all();
    for (var i = 0; i < list.length; i += 1) { if (declName(list[i]) === name) { return list[i]; } }
    return null;
  }
  function run(name, args) {
    var rec = byDecl(name);
    if (!rec) { return undefined; }
    var a = args && typeof args === 'object' ? args : {};
    var action = String(a.action || 'get').toLowerCase();
    var st = stateOf(rec.id);
    var t = BY_ID[rec.template];
    if (action === 'reset') {
      resetState(rec.id);
      return 'رجّعت أداة «' + rec.slots.name + '» من الأول.';
    }
    if (action === 'add' || action === 'set') {
      var val = cleanNumber(a.value, -1000000, 1000000, 1);
      if (rec.template === 'counter') {
        var cur = typeof st.value === 'number' ? st.value : (Number(rec.slots.initial) || 0);
        var next = action === 'add' ? cur + val : val;
        setState(rec.id, { value: next });
        return 'أداة «' + rec.slots.name + '» بقت ' + next + ' ' + rec.slots.unit + '.';
      }
      if (rec.template === 'tracker') {
        var log = Array.isArray(st.log) ? st.log.slice(-199) : [];
        log.push({ t: Date.now(), v: val });
        setState(rec.id, { log: log });
        return 'سجّلت ' + val + ' ' + rec.slots.unit + ' في «' + rec.slots.name + '».';
      }
      return 'الأداة «' + rec.slots.name + '» من نوع ' + t.name + '، والتعديل فيها بيتم من شاشتها.';
    }
    return status(rec);
  }
  function status(rec) {
    var st = stateOf(rec.id);
    var s = rec.slots;
    if (rec.template === 'counter') {
      var v = typeof st.value === 'number' ? st.value : (Number(s.initial) || 0);
      return 'أداة «' + s.name + '»: ' + v + ' ' + s.unit + '.';
    }
    if (rec.template === 'checklist') {
      var items = Array.isArray(st.items) ? st.items : [];
      var left = items.filter(function (i) { return !i.done; }).length;
      return 'أداة «' + s.name + '»: ' + items.length + ' بند، فاضل ' + left + '.';
    }
    if (rec.template === 'tracker') {
      var log = Array.isArray(st.log) ? st.log : [];
      return 'أداة «' + s.name + '»: ' + log.length + ' تسجيل، آخر قيمة ' + (log.length ? log[log.length - 1].v : '—') + ' ' + s.unit + '.';
    }
    if (rec.template === 'timer') { return 'أداة «' + s.name + '»: مؤقت ' + s.minutes + ' دقيقة' + (st.running ? '، شغال دلوقتي' : '، واقف') + '.'; }
    if (rec.template === 'notes') { return 'أداة «' + s.name + '»: لوحة ملاحظات فيها ' + String(st.text || s.text || '').length + ' حرف.'; }
    if (rec.template === 'calc') { return 'أداة «' + s.name + '»: حاسبة بسيطة جوه التطبيق.'; }
    if (rec.template === 'reminder') { return 'أداة «' + s.name + '»: تذكير كل ' + s.every + ' دقيقة' + (st.running ? '، شغال' : '، واقف') + '.'; }
    return 'أداة «' + s.name + '» موجودة.';
  }

  /* ---------- صفحة الأداة ---------- */
  function docFor(rec) {
    var t = BY_ID[rec.template];
    if (!t) { return ''; }
    var s = rec.slots || {};
    var cfg = {
      id: rec.id,
      name: s.name || t.name,
      icon: s.icon || t.icon,
      color: cleanColor(s.color, t.defaults().color),
      hint: t.blurb,
      unit: s.unit || '',
      initial: s.initial,
      step: s.step,
      minutes: s.minutes,
      items: s.items,
      text: s.text,
      target: s.target,
      every: s.every
    };
    return t.html(cfg);
  }

  /* ---------- الكلام: هل الطلب ده «اصنع أداة»؟ ---------- */
  var CREATE_VERB = /(?:^| )(?:اعمل|اعملي|اصنع|اصنعي|عايز|عاوز|عايزه|محتاج|محتاجه)(?= |$)/;
  var TOOL_WORD = /(?:^| )(?:اداه|ادوات|حاجه|برنامج|تطبيق|قايمه|لسته)(?= |$)/;
  function isCreateAsk(text) {
    var n = ' ' + norm(text) + ' ';
    if (!CREATE_VERB.test(n)) { return false; }
    if (TOOL_WORD.test(n)) { return true; }
    var r = rank(text);
    return !!(r[0] && r[0].score > 0);
  }
  function pendingGet() { return readJSON(PENDING_KEY, null); }
  function pendingSet(v) { return writeJSON(PENDING_KEY, v); }
  function pendingClear() { try { kv().removeItem(PENDING_KEY); } catch (e) { writeJSON(PENDING_KEY, null); } }

  /* ---------- التركيب المحلي: مفيش تشغيل أول مرة من غير موافقة صريحة ---------- */
  /* الأداة بتتصمّم أول (draft) وبتتحفظ في مكانها بس لما المستخدم يوافق على الكارت.
     قبل الموافقة مفيش أداة في السجل، فمفيش تعريف للموديل ومفيش تشغيل. */
  var INSTALL_KEY = 'nova.forge.install.v1';
  function installGet() { var d = readJSON(INSTALL_KEY, null); return d && d.template && BY_ID[d.template] ? d : null; }
  function installClear() { try { kv().removeItem(INSTALL_KEY); } catch (e) { writeJSON(INSTALL_KEY, null); } }
  function cardFor(draft) {
    var t = BY_ID[draft.template];
    var s = draft.slots || {};
    return 'أداة «' + s.name + '» — ' + t.name + '.\n' + t.blurb +
      '\nمحلية بالكامل: مفيش نت، مفيش ملفات، مفيش إرسال. بتفضل بعد ما تقفل التطبيق، وبتتقفل من «أدواتي» وقت ما تحب.';
  }
  function approveInstall() {
    var d = installGet();
    if (!d) { return { ok: false, reason: 'no_draft' }; }
    installClear();
    return create({ template: d.template, description: d.description || '', slots: d.slots, now: Date.now() });
  }
  function rejectInstall() { installClear(); return { ok: true }; }

  /* ---------- الحدود: أي حاجة بره التطبيق بتترفض وبنتقول السبب ---------- */
  /* الكلمة بعد ما تشيل «ال» التعريف، لأن «النت» و«الملفات» هما نفس الطلب. */
  var OUTSIDE = [
    { why: 'شبكة', words: ['نت', 'انترنت', 'شبكه', 'رابط', 'لينك', 'موقع', 'مواقع', 'يوتيوب', 'جوجل', 'بحث', 'تحميل'] },
    { why: 'ملفات أو كاميرا أو ميكروفون', words: ['ملف', 'ملفات', 'فولدر', 'فولدرات', 'صوره', 'صور', 'فيديو', 'كاميرا', 'ميكروفون', 'تسجيل'] },
    { why: 'إرسال أو اتصال', words: ['ابعت', 'ارسل', 'ارسال', 'ايميل', 'ميل', 'واتساب', 'تليجرام', 'رساله', 'رسايل', 'اتصال', 'تليفون', 'اتصل'] }
  ];
  function outsideAsk(text) {
    var toks = norm(text).split(/\s+/);
    for (var i = 0; i < toks.length; i += 1) {
      var w = toks[i].replace(/^ال/, '');
      if (!w) { continue; }
      for (var j = 0; j < OUTSIDE.length; j += 1) {
        if (OUTSIDE[j].words.indexOf(w) >= 0) { return OUTSIDE[j].why; }
      }
    }
    return '';
  }
  function refuseReply(why) {
    return 'مش هعمل الأداة دي. اللي طلبته محتاج ' + why + '، والأدوات اللي بصنعها محلية بالكامل: '
      + 'بتشتغل جوه التطبيق بس، من غير نت ومن غير ملفات ومن غير إرسال — ومفيش استثناءات. '
      + 'لو عايز حاجة تعدّ أو تذكّر أو تحسب أو تتابع رقم، قوللي وأنا أعملها.';
  }

  function createdReply(rec) {
    var s = rec.slots;
    return 'عملتها. أداة «' + s.name + '» ' + (s.icon || '') + ' بقت جوه أدواتك، وبتفضل موجودة بعد ما تقفل التطبيق. '
      + 'افتحها من «أدواتي»، أو قوللي «افتح أداة ' + s.name.replace(/^[^ ]+ /, '') + '».';
  }
  function listReply() {
    var list = all();
    if (!list.length) { return 'لسه ما صنعتش أدوات. قوللي عايز أداة إيه وأنا أعملها.'; }
    var parts = list.map(function (r) {
      return '• ' + r.slots.name + ' (' + BY_ID[r.template].name + ')';
    });
    return 'عندك ' + list.length + ' أداة صنعتهم بنفسي:\n' + parts.join('\n')
      + '\nتقدر تقوللي «امسح أداة …» أو «افتح أداة …».';
  }

  /* نقطة الدخول من الشات. بترجع {reply} لو الكلام بتاعها، وnull لو مش بتاعها. */
  function turn(text, now) {
    var raw = String(text == null ? '' : text).trim();
    if (!raw) { return null; }
    var n = ' ' + norm(raw) + ' ';
    var t = typeof now === 'number' ? now : Date.now();
    /* ٢٤ ديسمبر (فتحي): «هو لصق رسالتي في الشات وسألها، فردت رد أداة». السبب إن البوابات دي
       كانت بتشتغل على أي رسالة فيها «احذف/امسح» أو «أدوات». اللصق والتقارير والكلام الطويل
       مش أوامر: الأوامر الحتمية بتشتغل بس على رسالة قصيرة (≤ ١٢ كلمة). الباقي بيروح للموديل
       يقرا السؤال الفعلي. */
    var nvWords = raw.split(/\s+/).filter(Boolean).length;
    var nvCommandish = nvWords > 0 && nvWords <= 12;

    /* سؤال عن الأدوات اللي عندها */
    if (nvCommandish && /(?:^| )(?:ادواتي|أدواتي|ادواتك|ادوات)(?= |$)/.test(n) && /(?:^| )(?:ايه|اي|فين|وريني|عندك|اعرض|شوف)(?= |$)|؟/.test(n)) {
      return { reply: listReply(), action: 'list' };
    }
    /* مسح أداة */
    if (nvCommandish && /(?:^| )(?:امسح|احذف|شيل)(?= |$)/.test(n)) {
      var rec = find(raw.replace(/(?:^| )(?:امسح|احذف|شيل|اداه|أداة)(?= |$)/g, ' '));
      if (rec) {
        remove(rec.id);
        return { reply: 'مسحت أداة «' + rec.slots.name + '». بياناتها اتشالت معاها، ومفيش أداة تانية اتلمست.', action: 'delete', tool: rec };
      }
      if (/اداه|أدوات|ادوات/.test(n)) { return { reply: 'مفيش أداة بالاسم ده عندي. قوللي اسمها زي ما هي في «أدواتي».', action: 'delete-miss' }; }
      return null;
    }
    /* فتح أداة */
    if (/(?:^| )(?:افتح|افتحي|وريني)(?= |$)/.test(n)) {
      var openRec = find(raw);
      if (openRec) { return { reply: 'فتحتلك أداة «' + openRec.slots.name + '».', action: 'open', tool: openRec }; }
    }
    /* إجابة على سؤال التوضيح */
    var pend = pendingGet();
    if (pend && pend.text) {
      var chosen = pick(raw);
      if (!chosen.id && /(?:^| )(?:الاول|اول|1)(?= |$)/.test(n)) { chosen = { id: (pend.options || [])[0] || '' }; }
      if (!chosen.id && /(?:^| )(?:التاني|تاني|2)(?= |$)/.test(n)) { chosen = { id: (pend.options || [])[1] || '' }; }
      if (chosen.id) {
        pendingClear();
        var draft2 = { template: chosen.id, description: pend.text, slots: slotsFor(chosen.id, pend.text, null), at: t };
        if (!draft2.slots) { return { reply: 'مش عارف أجهّز الأداة دي. قوللي عايزها تعدّ إيه أو تذكّر إيه.', action: 'error' }; }
        if (!writeJSON(INSTALL_KEY, draft2)) { return { reply: 'مقدرتش أحفظ التصميم: مشكلة في التخزين.', action: 'error' }; }
        return { reply: 'جهّزت أداة «' + draft2.slots.name + '». محتاجة موافقتك قبل ما تتثبّت.', action: 'install-ask', draft: draft2 };
      }
      /* كلام تاني مالوش علاقة: السؤال بيتشال والطلب يروح للموديل عادي. */
      pendingClear();
    }
    if (!isCreateAsk(raw)) { return null; }
    var outside = outsideAsk(raw);
    if (outside) { return { reply: refuseReply(outside), action: 'refused', why: outside }; }
    var p = pick(raw);
    if (!p.id) {
      var opts = (p.options || []).filter(Boolean);
      /* ٢٤ ديسمبر (فتحي): «ما تحطلهاش حد معين خلي العمليه مفتوحه». القوالب السبعة نقطة بداية
         اختيارية بس — مش قايمة مسموحة. لو الطلب مش واضح بين قالبين، بنسأل سؤال توضيح بكلمتين
         من القوالب كأمثلة؛ ولو مالوش قالب خالص، مابنقفلش الباب: بنسيب الطلب للموديل يجهّز
         تصميم حر من الصفر، ويمشي على نفس مسار الموافقة (تصميم → كارت → موافقة → تثبيت). */
      if (opts.length >= 2) {
        var q = 'عايزها ' + BY_ID[opts[0]].name + ' ولا ' + BY_ID[opts[1]].name + '؟ قوللي كلمة واحدة وأنا أصنعها.';
        pendingSet({ text: raw, options: opts, at: t });
        return { reply: q, action: 'ask', options: opts };
      }
      return null;
    }
    if (all().length >= MAX_TOOLS) {
      return { reply: 'عندك ' + MAX_TOOLS + ' أداة بالفعل، وهو الحد. امسح واحدة الأول وأنا أعمل الجديدة.', action: 'error' };
    }
    var draft = { template: p.id, description: raw, slots: slotsFor(p.id, raw, null), at: t };
    if (!draft.slots) { return { reply: 'مش عارف أجهّز الأداة دي. قوللي عايزها تعدّ إيه أو تذكّر إيه.', action: 'error' }; }
    if (!writeJSON(INSTALL_KEY, draft)) { return { reply: 'مقدرتش أحفظ التصميم: مشكلة في التخزين.', action: 'error' }; }
    return { reply: 'جهّزت أداة «' + draft.slots.name + '». محتاجة موافقتك قبل ما تتثبّت.', action: 'install-ask', draft: draft };
  }

  /* ---------- للموديل والتوجيه والخريطة ---------- */
  function capLine() {
    var list = all();
    if (!list.length) { return ''; }
    var names = list.map(function (r) { return '«' + r.slots.name + '» (' + declName(r) + ')'; });
    return 'أدوات صنعتها بنفسك من كلامه (موجودة دلوقتي): ' + names.join(' · ')
      + '. دي أدوات حقيقية في التطبيق: تقراها وتعدّلها بأدواتها اللي فوق، ومتقولش إنها مش موجودة.';
  }
  /* كلمات الأداة للتوجيه: اسمها + اسم قالبها + كلمات من وصفها. */
  function keywords(rec) {
    var words = {};
    var t = BY_ID[rec.template];
    norm(rec.slots.name).split(' ').forEach(function (w) { if (w.length > 2) { words[w] = 3; } });
    Object.keys(t.cues).forEach(function (c) { if (c.length > 2) { words[c] = 1; } });
    return words;
  }
  /* الأدوات اللي التوجيه بيدخّلها في الطلب ده: بس اللي اسمها أو كلماتها اتقالت. */
  function routeHits(text) {
    var n = ' ' + norm(text) + ' ';
    if (!n.trim()) { return []; }
    return all().filter(function (rec) {
      var k = keywords(rec);
      return Object.keys(k).some(function (w) { return n.indexOf(' ' + w + ' ') >= 0; });
    }).map(function (rec) { return declName(rec); });
  }
  function selfAnswer(text) {
    var n = ' ' + norm(text) + ' ';
    if (!/(?:^| )(?:اداه|ادوات|ادواتي|صنعت|عملتي|عملتها|بتعملي)(?= |$)/.test(n)) { return ''; }
    var list = all();
    if (!list.length) { return 'ما صنعتش أدوات لسه. لو عايز، قوللي «اعملي أداة …» وأنا أصنعها جوه التطبيق.'; }
    var rec = find(text);
    if (rec) { return status(rec) + ' صنعتها بنفسي ' + when(rec.madeAt) + '.'; }
    return listReply();
  }
  function when(ms) {
    var diff = Date.now() - Number(ms || 0);
    if (!isFinite(diff) || diff < 0) { return 'دلوقتي'; }
    var mins = Math.round(diff / 60000);
    if (mins < 1) { return 'دلوقتي'; }
    if (mins < 60) { return 'من ' + mins + ' دقيقة'; }
    var hrs = Math.round(mins / 60);
    if (hrs < 24) { return 'من ' + hrs + ' ساعة'; }
    return 'من ' + Math.round(hrs / 24) + ' يوم';
  }
  function madeLabel(rec) {
    var d = new Date(Number(rec.madeAt) || Date.now());
    var pad = function (x) { return (x < 10 ? '0' : '') + x; };
    return 'صنعتها ' + MADE_BY + ' · ' + pad(d.getDate()) + '/' + pad(d.getMonth() + 1) + '/' + d.getFullYear()
      + ' ' + pad(d.getHours()) + ':' + pad(d.getMinutes());
  }

  root.NovaForge = Object.freeze({
    SCHEMA: SCHEMA,
    TOOLS_KEY: TOOLS_KEY,
    STATE_KEY: STATE_KEY,
    PENDING_KEY: PENDING_KEY,
    MAX_TOOLS: MAX_TOOLS,
    MADE_BY: MADE_BY,
    COLORS: COLORS.slice(),
    TEMPLATES: TEMPLATES,
    template: function (id) { return BY_ID[id] || null; },
    norm: norm,
    cleanText: cleanText,
    cleanNumber: cleanNumber,
    cleanColor: cleanColor,
    rank: rank,
    pick: pick,
    slotsFor: slotsFor,
    isCreateAsk: isCreateAsk,
    create: create,
    list: all,
    find: find,
    remove: remove,
    stateOf: stateOf,
    setState: setState,
    resetState: resetState,
    declarations: declarations,
    declName: declName,
    description: description,
    run: run,
    status: status,
    docFor: docFor,
    turn: turn,
    capLine: capLine,
    routeHits: routeHits,
    selfAnswer: selfAnswer,
    madeLabel: madeLabel,
    pending: pendingGet,
    pendingClear: pendingClear,
    INSTALL_KEY: INSTALL_KEY,
    cardFor: cardFor,
    approveInstall: approveInstall,
    rejectInstall: rejectInstall,
    installGet: installGet,
    outsideAsk: outsideAsk
  });
})(typeof window !== 'undefined' ? window : globalThis);
