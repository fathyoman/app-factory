/* Test: تقرير فحص الكود مايتنقلش للشات على أي مسار — السجل بس + سطر واحد قصير.
 * ٢٦ ديسمبر (فتحي، سكرين شوت): «مفيش أخطاء مسجّلة… فيه 21 اسم متكرر، منهم 1 متعارض في نفس النطاق
 * (nvMb، واللي بيشتغل سطر 12697)» طلع في الشات. المسار: nvCodeCmd -> NovaCode.reportLog ->
 * addMsg('bot', reply) عند سطر ١٣٦٠٤. التشيك ده بيمنع رجوعه على كل المسارات (log/dups/find/stats).
 * Run: node --test ai-agent/code-report-log-only.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import vm from 'node:vm';

const here = dirname(fileURLToPath(import.meta.url));
const html = readFileSync(join(here, 'index.html'), 'utf8');

function grab(name) {
  const i = html.indexOf('function ' + name + '(');
  assert.ok(i > 0, 'مش موجود: ' + name);
  let j = html.indexOf('{', i);
  let depth = 0;
  for (; j < html.length; j++) {
    if (html[j] === '{') { depth++; } else if (html[j] === '}') { depth--; if (depth === 0) { j++; break; } }
  }
  return html.slice(i, j);
}

/* كل تعبير reply: جوّه الدالة، مع أقواسه ونصوصه. */
function replyExprs(body) {
  const out = [];
  let i = 0;
  while ((i = body.indexOf('reply:', i)) >= 0) {
    let j = i + 6, depth = 0, q = null, buf = '';
    for (; j < body.length; j++) {
      const c = body[j];
      if (q) { buf += c; if (c === '\\') { buf += body[++j]; continue; } if (c === q) { q = null; } continue; }
      if (c === "'" || c === '"' || c === '`') { q = c; buf += c; continue; }
      if (c === '(' || c === '[' || c === '{') { depth++; buf += c; continue; }
      if (c === ')' || c === ']') { depth--; buf += c; continue; }
      if (c === '}') { if (depth === 0) { break; } depth--; buf += c; continue; }
      if (c === ',' && depth === 0) { break; }
      buf += c;
    }
    out.push(buf.trim());
    i = j;
  }
  return out;
}

const FULL_LOG = 'آخر 2 خطأ في السجل:\n• TypeError: nvFoo is not defined\n  سطر 12';
const FULL_FIND = 'دالة foo: سطر 12، البلوك 3\nfunction foo(){}\n(أرقام السطور من الصفحة الشغالة)';
const FULL_DUP = 'أسماء متكرّرة في الصفحة (21):\n• nvMb: 2 تعريفات — تعارض';
const FULL_STATS = 'الصفحة 1700000 حرف · 900 بلوك · 4000 دالة';

function makeCmd() {
  const box = { DG: { buf: [], add(k, m) { this.buf.push({ k, m }); } }, console };
  vm.createContext(box);
  vm.runInContext(
    grab('nvProjNorm') + '\n' + grab('nvCodeLine') + '\n' + grab('nvCodeCmd') +
    '\n;globalThis.__c=nvCodeCmd;' +
    '\n;globalThis.NovaCode={' +
    'reportLog:function(){return ' + JSON.stringify(FULL_LOG) + ';},' +
    'find:function(){return [{name:"foo",line:12,block:3,iife:false,exported:true}];},' +
    'slice:function(){return ' + JSON.stringify(FULL_FIND) + ';},' +
    'bindings:function(){return {count:2,collision:true,winner:40,defs:[{line:12,iife:false}]};},' +
    'live:function(){return {line:40,type:"function"};},' +
    'dupReport:function(){return ' + JSON.stringify(FULL_DUP) + ';},' +
    'stats:function(){return {chars:1700000,blocks:900,functions:4000,editable:3800,inIife:200,exported:1200,holes:9};}' +
    '};', box);
  return box;
}

const CASES = [
  { text: 'افحص الكود', full: FULL_LOG },
  { text: 'افحص السجل', full: FULL_LOG },
  { text: 'إيه المشكلة في السجل؟', full: FULL_LOG },
  { text: 'راجع الكود', full: FULL_LOG },
  { text: 'فين دالة foo', full: FULL_FIND },
  { text: 'الأسماء المتكررة', full: FULL_DUP },
  { text: 'كام دالة في الصفحة', full: FULL_STATS },
];

test('كل تقرير كود: السجل بياخد التقرير كامل، والشات بياخد سطر واحد بس', () => {
  for (const c of CASES) {
    const box = makeCmd();
    const r = box.__c(c.text);
    assert.ok(r && r.reply, 'مردّش على: ' + c.text);
    assert.ok(!r.reply.includes('\n'), 'الرد فيه سطور كتير (تقرير في الشات) على: ' + c.text + ' → ' + r.reply);
    assert.ok(r.reply.length <= 170, 'الرد طويل (' + r.reply.length + ') على: ' + c.text);
    const logged = box.DG.buf.map(x => x.m).join('\n');
    assert.ok(logged.includes(c.full.split('\n')[0]), 'التقرير مش في سجل التشخيص على: ' + c.text);
  }
});

test('الرد مش بيحمل نص التقرير نفسه', () => {
  const box = makeCmd();
  const r = box.__c('افحص الكود');
  assert.ok(!r.reply.includes('TypeError'), 'الخطأ نفسه اتبعت في الشات: ' + r.reply);
  assert.ok(!r.reply.includes('سطر 12'), 'تفاصيل التقرير اتبعتت في الشات: ' + r.reply);
});

test('nvCodeLine بيسجّل في السجل قبل أي رد', () => {
  const body = grab('nvCodeLine');
  assert.ok(body.includes("DG.add('code'"), 'nvCodeLine مش بيسجّل في السجل');
});

test('مفيش تعبير reply في nvCodeCmd بيرجّع تقرير كود', () => {
  const exprs = replyExprs(grab('nvCodeCmd'));
  assert.ok(exprs.length >= 4, 'لقيت تعبيرات رد أقل من المتوقع: ' + exprs.length);
  for (const r of exprs) {
    if (r.startsWith('nvCodeLine(')) { continue; }
    assert.ok(!/reportLog\s*\(|dupReport\s*\(|NovaCode\.stats\s*\(|NovaCode\.slice\s*\(/.test(r),
      'رد بيمرّر تقرير كود للشات: ' + r);
    assert.ok(!r.includes('\\n'), 'رد فيه سطور متعددة: ' + r);
    assert.ok(r.length <= 160, 'رد طويل في الشات: ' + r);
  }
});

/* منتجي التقرير (reportLog/dupReport) والنص البرمجي (slice) مالهمش نداء برّه nvCodeCmd.
 * find/stats ليهم قراء تانية في منظومة التعديل الذاتي (تحديد هدف التعديل ولوحة الفحص) — دول
 * مش بيرموا رسالة شات، فمسموحين. */
test('مفيش مسار تاني بينادي منتج تقرير الكود غير nvCodeCmd', () => {
  const start = html.indexOf('function nvCodeCmd(');
  const end = start + grab('nvCodeCmd').length;
  const re = /NovaCode\.(reportLog|dupReport|slice)\s*\(/g;
  let m, n = 0;
  while ((m = re.exec(html))) {
    n++;
    assert.ok(m.index > start && m.index < end,
      'نداء ' + m[0] + ' برّه nvCodeCmd — مسار تاني بيرمي تقرير كود: ' + html.slice(Math.max(0, m.index - 90), m.index + 40).replace(/\s+/g, ' '));
  }
  assert.ok(n >= 3, 'لقيت نداءات أقل من المتوقع: ' + n);
});
