// يولّد ai-agent/nova-catalog-data.js من ai-agent/nova-catalog-source.json.
//
// ليه ٥٦ مش ٥٧ (٢٦ ديسمبر، قرار الأب): `loyal-6gb` اتشال من المصدر. السبب إن ملفه في الريبو
// `loyal-6gb-PTQ1_0.gguf` بصيغة PTQ1_0 (الريبو نفسه فيه سكربت تحويل tq1_to_ptq1.py)، والمحرك
// مبني ومتست على عيلة Q4 ومفيش أي معالجة لـPTQ فيه — يعني الصف كان بيخلّي فتحي ينزّل ٦.٣٥ جيجا
// وبعدين الموديل مايشتغلش. البصمة كانت موجودة (350af85d…3daee687، 6,353,893,920 بايت، متأكدة من
// SHA256SUMS بتاع الريبو)، فالمشكلة مش البصمة — المشكلة إن الصيغة مش مدعومة. ماترجّعوش غير لما
// المحرك يدعم PTQ1_0 فعليًا وبيكون فيه تست على تحميله.
//
// المصدر فيه الـ٥٦ موديل: بيانات العرض من كتالوج سلمى (٢٥ ديسمبر ٢٠٢٦، sha 4a822f5b…34e9)،
// والأحجام والبصمات من Hugging Face API (٢٥ ديسمبر ٢٠٢٦) — مش من الكتالوج. المولّد بيفصل
// الاتنين: الشاشة بتعرض بتاعة المصدر، وبيانات الكتالوج بتفضل للمرجع والمقارنة.
//
// التشغيل: node scripts/gen-nova-catalog.mjs
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const SRC = path.join(ROOT, 'ai-agent/nova-catalog-source.json');
const OUT = path.join(ROOT, 'ai-agent/nova-catalog-data.js');

function repoLicId(raw) {
  const l = String(raw || '').toLowerCase();
  if (!l || l === 'other' || l === 'none') { return 'unknown'; }
  if (l.includes('apache')) { return 'apache-2.0'; }
  if (l.startsWith('mit')) { return 'mit'; }
  if (l.includes('gemma')) { return 'gemma'; }
  if (l.includes('llama3.1')) { return 'llama3.1'; }
  if (l.includes('llama3.2')) { return 'llama3.2'; }
  return 'unknown';
}

function licId(raw) {
  const t = String(raw || '').trim();
  if (/خاصة/.test(t)) { return 'proprietary'; }
  const l = t.replace(/^[^A-Za-z]+/, '').toLowerCase();
  if (l.includes('apache')) { return 'apache-2.0'; }
  if (l.startsWith('mit')) { return 'mit'; }
  if (l.includes('gemma')) { return 'gemma'; }
  if (l.includes('llama3.1')) { return 'llama3.1'; }
  if (l.includes('llama3.2')) { return 'llama3.2'; }
  if (l.includes('nvidia')) { return 'nvidia'; }
  return 'unknown';
}

const src = JSON.parse(fs.readFileSync(SRC, 'utf8'));
const models = src.models.map((m) => {
  const dl = m.download || {};
  const ent = {
    id: m.id,
    name: m.name,
    vendor: m.vendor,
    params: m.params,
    paramsActive: m.params_active || null,
    caps: m.caps || null,
    arabic: m.arabic || null,
    context: m.context || null,
    license: licId(m.license_catalog) === 'unknown' ? repoLicId((m.download || {}).license_repo) : licId(m.license_catalog),
    /* الرخصة اللي الريبو مكتوب عليها، لو مختلفة: بتتعرض جنب رخصة الكتالوج بدل ما تختفي. */
    licenseRepo: repoLicId((m.download || {}).license_repo),
    strength: m.strength || '',
    /* المحرك: كتالوج التحميل كله llama.cpp (gguf). موديلات LiteRT-LM قايمة منفصلة تحت،
       لأن قاعدة فتحي «مفيش صف من غير لينك متحقق» لسه قايمة على كتالوج التحميل. */
    engine: 'gguf',
    /* الرام تقديرية من الكتالوج: بتتحسب من حجم الملف + السياق + الرانتيم، مش قياس. */
    ramBytes: Math.round((m.mem_gb_catalog || 0) * 1e9),
    ramEstimated: true,
    catalogSizeGb: m.size_gb_catalog == null ? null : m.size_gb_catalog,
    catalogSection: m.tier || null,
    download: null
  };
  if (dl.state === 'pinned') {
    const mm = dl.mmproj || null;
    const total = dl.bytes + (mm ? mm.bytes : 0);
    ent.download = {
      state: 'pinned',
      repo: dl.repo,
      revision: dl.revision,
      file: dl.file,
      bytes: dl.bytes,
      sha256: dl.sha256,
      url: dl.url,
      mmproj: mm ? { file: mm.file, bytes: mm.bytes, sha256: mm.sha256 } : null,
      totalBytes: total,
      needFreeDiskBytes: Math.round(total * 1.2),
      sizeGb: Math.round(total / 1e8) / 10
    };
  } else {
    ent.download = { state: 'no_link', repo: dl.repo || '', files: dl.files || [] };
  }
  return ent;
});

const doc = {
  schema: 1,
  built: src.built || '2026-12-25',
  source: 'catalog: Salma 2026-12-25 sha 4a822f5b…34e9 · sizes/hashes: Hugging Face API 2026-12-25',
  note: 'الأحجام والبصمات من المصدر (Hugging Face) مش من الكتالوج. الرام تقديرية.',
  models
};

/* موديلات محرك LiteRT-LM: بيانات للعرض بس (٢٦ ديسمبر). مفيش لينك متحقق ولا بصمة لسه، فمش
   داخلة كتالوج التحميل: قاعدة «مفيش صف من غير لينك متحقق» بتفضل شغالة على الكتالوج. */
const litertlm = (src.litertlm_models || []).map((m) => ({
  id: m.id,
  name: m.name,
  vendor: m.vendor,
  params: m.params,
  sizeGb: m.size_gb_catalog == null ? null : m.size_gb_catalog,
  sizeMeasured: m.size_estimated_catalog === false,
  ramBytes: Math.round((m.mem_gb_catalog || 0) * 1e9),
  arabic: m.arabic || null,
  strength: m.strength || '',
  note: (m.download || {}).note || '',
  engine: 'litertlm'
}));

const js = '/* بيانات كتالوج الموديلات — مولّد من nova-catalog-source.json بـscripts/gen-nova-catalog.mjs.\n' +
  ' * كل حجم وبصمة هنا من Hugging Face API (٢٥ ديسمبر ٢٠٢٦)، مش من كتالوج سلمى.\n' +
  ' * الرام تقديرية ومكتوب عليها كده في الشاشة. الملف بيتولّد، ماعدّلوش بإيد.\n' +
  ' */\n(function (root) {\n  \'use strict\';\n  root.NOVA_CATALOG = ' +
  JSON.stringify(doc, null, 1).replace(/\n/g, '\n  ') +
  ';\n  root.NOVA_LITERTLM_MODELS = ' +
  JSON.stringify(litertlm, null, 1).replace(/\n/g, '\n  ') +
  ';\n})(typeof window !== \'undefined\' ? window : globalThis);\n';

fs.writeFileSync(OUT, js);
console.log('models:', models.length, 'pinned:', models.filter((m) => m.download.state === 'pinned').length,
  'with mmproj:', models.filter((m) => m.download.mmproj).length, 'litertlm:', litertlm.length, 'bytes:', js.length);
