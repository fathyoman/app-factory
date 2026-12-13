/* كشف الأدوات: هل find_tools بيرجّع الأداة الصح في أول ٥ لمية سؤال مصري حقيقي؟
 * التشغيل:  node ai-agent/tool-discovery-recall.test.mjs
 *
 * ده بيقيس طبقة الاسترجاع بس (BM25 على الكتالوج الحقيقي ٦٧ أداة). مش بيقيس الموديل:
 * «الموديل اختار نفس الأداة؟» محتاج تشغيل على جهاز بموديل حقيقي.
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
await import(new URL('./agent-loop.js', import.meta.url).href);
const Nv = globalThis.NvLoop;

const html = readFileSync(join(here, 'index.html'), 'utf8');
const start = html.indexOf('var TOOLS=[{function_declarations:[');
const end = html.indexOf(']}];', start);
const tools = Function('return ' + html.slice(start + 'var TOOLS='.length, end + 3).replace(/;\s*$/, '') + ';')()[0].function_declarations;
const ix = Nv.index(tools);

/* ٢٠ طلب زي اللي فتحي بيقوله، والأداة الصح لكل واحد. */
const cases = [
  ['افتح يوتيوب', 'open_app'],
  ['شغل أغنية لعمرو دياب', 'play_music'],
  ['الفلاش شغال، طفيه', 'flashlight'],
  ['فكرني بعد نص ساعة أشرب مية', 'schedule_reminder'],
  ['ضيف مهمة أروح للدكتور بكرة', 'add_task'],
  ['قوللي مهامي النهاردة', 'list_tasks'],
  ['الوقت كام دلوقتي', 'now'],
  ['احسب ١٨٪ من ٢٤٠٠', 'calc'],
  ['ابحث عن سعر الدولار النهاردة', 'search_web'],
  ['افتح اللينك ده واقرا اللي فيه', 'open_url'],
  ['ابعت واتساب لمحمد', 'send_whatsapp'],
  ['اكتب ملاحظة أشتري شاحن', 'save_note'],
  ['وريني الملاحظات المحفوظة', 'list_notes'],
  ['علّي الصوت على ٨٠', 'set_volume'],
  ['سجل إنهاردة تسبيح ١٠٠', 'tasbeeh'],
  ['سجل ورد الصبح', 'wird_log'],
  ['كام صفحة حفظت في القرآن', 'hifz_log'],
  ['اعمل تقرير الأسبوع', 'weekly_report'],
  ['احفظ معلومة في المكتبة عن الضغط', 'kb_add'],
  ['افحص اللينك ده لو نصب', 'link_check']
];

let hit1 = 0, hit5 = 0, tokens = 0;
for (const [q, want] of cases) {
  const got = Nv.search(ix, q, 5);
  if (got[0] === want) hit1++;
  if (got.includes(want)) hit5++;
  else console.log('MISS ' + want + '  <- ' + q + '   (رجع: ' + got.join(',') + ')');
  tokens += Nv.approxTokens(Nv.describe(ix, got));
}
const n = cases.length;
console.log('recall@1 = ' + hit1 + '/' + n + '   recall@5 = ' + hit5 + '/' + n);
console.log('متوسط حجم الأدوات المختارة = ' + Math.round(tokens / n) + ' توكن');
const full = Nv.approxTokens(JSON.stringify(tools));
console.log('الكتالوج الكامل = ' + full + ' توكن · find_tools + call_tool = 160 توكن (مقاس)');
process.exit(hit5 === n ? 0 : 1);
