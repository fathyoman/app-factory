/* كلمة التنبيه لما المحدّد السمعي مش منزّل: الصف بيعرض التنزيل بنفسه.
 * التشغيل:  node ai-agent/wake-download.test.mjs
 *
 * اللي بيتأكد منه فعليًا: إن الزرار موجود، وإنه بيظهر بس لما المحدّد ناقص، وإن دوسه بينادي
 * NovaVoice.asrDownload وبيتابع الحالة، وإن الرقم المكتوب على الزرار هو نفس الرقم اللي الشات بيقوله.
 * اللي مابيتأكدش منه: إن التنزيل بيكمل على شبكة فتحي — ده محتاج جهاز.
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const PAGE = readFileSync(join(here, 'index.html'), 'utf8');

let failed = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failed++; console.log('FAIL: ' + m); };

const rowStart = PAGE.indexOf('كلمة التنبيه («يا نوفا»)');
const row = PAGE.slice(rowStart, PAGE.indexOf('<div class="fld">', rowStart));

if (row.includes('id="wakeDlBtn"')) ok('the wake row has a download button');
else bad('the wake row has no download button');

if (/id="wakeDlBtn"[^>]*onclick="wakeDl\(\)"/.test(row)) ok('the button starts the download');
else bad('the button does not call wakeDl');

if (/id="wakeDlBtn"[^>]*display:none/.test(row)) ok('the button starts hidden');
else bad('the button would show even when the recogniser is there');

const render = PAGE.slice(PAGE.indexOf('function wakeRender()'), PAGE.indexOf('window.wakeRender=wakeRender;'));
if (/wakeDlBtn[\s\S]{0,220}!st\.recogniser/.test(render)) ok('it shows only when the recogniser is missing');
else bad('the render does not tie the button to the missing recogniser');

const dl = PAGE.slice(PAGE.indexOf('async function wakeDl()'), PAGE.indexOf('window.wakeDl=wakeDl;'));
if (dl.includes('NovaVoice.asrDownload')) ok('wakeDl asks the bridge to download');
else bad('wakeDl does not call asrDownload');
if (dl.includes('nvAsrSt') && dl.includes('setInterval')) ok('wakeDl follows the download and redraws');
else bad('wakeDl does not follow the download');

/* One number for the size: the transcription prompt already told him 68 ميجا. */
const wakeSizes = [...new Set([...row.matchAll(/(\d+)\s*ميجا/g)].map((m) => m[1]))];
if (wakeSizes.length && wakeSizes.every((s) => s === '68')) ok('the wake row states the same size as the transcription prompt (68)');
else bad('the wake row states a different size: ' + wakeSizes.join(','));

process.exit(failed ? 1 : 0);
