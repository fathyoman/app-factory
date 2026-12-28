/* تستات الشخصية: مصدر واحد، ونفس النبرة من كل مسار.
 * التشغيل:  node ai-agent/persona.test.mjs
 *
 * اللي بيتأكد منه فعليًا: كود الصفحة اللي بيتشحن (بيتقص من index.html)، والملف اللي المحرك بيقراه
 * (app/src/main/assets/persona.json)، وإن المحرك ما بقاش فيه نص شخصية تاني مكتوب في الكود.
 * اللي مابيتأكدش منه: إن الصوت المسموع واحد — ده محتاج جهاز.
 */
import { execFileSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import { readFileSync } from 'node:fs';

const here = dirname(fileURLToPath(import.meta.url));
const repo = join(here, '..');
const page = join(here, 'index.html');
const personaFile = join(repo, 'app/src/main/assets/persona.json');
const personaKt = join(repo, 'app/src/main/java/com/builder/htmlapp/engine/Persona.kt');
const agentKt = join(repo, 'app/src/main/java/com/builder/htmlapp/engine/AgentCore.kt');

const stub = `
import { readFileSync } from 'node:fs';
globalThis.window = globalThis;
const PAGE = readFileSync(${JSON.stringify(page)}, 'utf8');
const A = '/* ===== شخصية واحدة =====';
const B = 'function addMsg(cls,text,opts){';
const i = PAGE.indexOf(A), j = PAGE.indexOf(B, i);
if (i < 0 || j < 0) { console.log('FAIL: the persona block is not in the page'); process.exit(1); }
const BLOCK = PAGE.slice(i, j);

const store = new Map();
globalThis.localStorage = {
  getItem: k => (store.has(k) ? store.get(k) : null),
  setItem: (k, v) => store.set(k, String(v)),
  removeItem: k => store.delete(k),
};
(0, eval)(BLOCK);

const fn = (a, b) => (0, eval)('(' + BLOCK.slice(BLOCK.indexOf(a), BLOCK.indexOf(b)).trim() + ')');
const pass = m => { console.log('PASS: ' + m); process.exit(0); };
const fail = m => { console.log('FAIL: ' + m); process.exit(1); };
const sleep = ms => new Promise(r => setTimeout(r, ms));
`;

const tests = {
  t1_name_and_tone_come_from_the_file: `
    const cfg = JSON.parse(readFileSync(${JSON.stringify(personaFile)}, 'utf8'));
    globalThis.Android = { persona() { return JSON.stringify(cfg); } };
    const lead = personaLead();
    if (personaName() !== cfg.name) return fail('name not from the file: ' + personaName());
    if (lead.indexOf('"' + cfg.name + '"') < 0) return fail('the lead does not name her: ' + lead);
    if (lead.indexOf(cfg.tone) < 0) return fail('tone missing from the lead');
    if (lead.indexOf(cfg.dialect) < 0) return fail('dialect missing from the lead');
    for (const s of cfg.style) if (lead.indexOf(s) < 0) return fail('style line missing: ' + s);
    for (const s of cfg.sensitive) if (lead.indexOf(s) < 0) return fail('boundary missing: ' + s);
    pass('name, tone, dialect, style and boundaries all come from persona.json');`,

  t2_no_hardcoded_name: `
    const cfg = JSON.parse(readFileSync(${JSON.stringify(personaFile)}, 'utf8'));
    cfg.name = 'نور';
    globalThis.Android = { persona() { return JSON.stringify(cfg); } };
    const lead = personaLead();
    if (lead.indexOf('نور') < 0) return fail('a renamed persona did not show up: ' + lead);
    if (lead.indexOf('Nova') >= 0 || lead.indexOf('نوفا') >= 0) return fail('the old name is still baked in: ' + lead);
    pass('rename the file, the voice renames with it');`,

  t3_same_voice_on_every_provider: `
    const cfg = JSON.parse(readFileSync(${JSON.stringify(personaFile)}, 'utf8'));
    globalThis.Android = { persona() { return JSON.stringify(cfg); } };
    const leads = [];
    for (const p of ['gemini', 'groq', 'openrouter', 'custom']) {
      localStorage.setItem('aiProvider', p);
      leads.push(personaLead());
    }
    if (new Set(leads).size !== 1) return fail('the lead changed with the provider: ' + JSON.stringify(leads));
    pass('four providers, one lead');`,

  t4_no_bridge_still_speaks: `
    delete globalThis.Android;
    const lead = personaLead();
    if (lead.indexOf('نوفا') < 0) return fail('no fallback name: ' + lead);
    if (lead.length < 40) return fail('the fallback lead is too thin: ' + lead);
    pass('no bridge (browser/old APK) falls back to the same shape');`,

  t5_engine_reads_the_same_file: `
    const kt = readFileSync(${JSON.stringify(personaKt)}, 'utf8');
    if (kt.indexOf('"persona.json"') < 0) return fail('Persona.kt does not open persona.json');
    for (const k of ['name', 'tone', 'dialect', 'style', 'sensitive', 'principles', 'responseContract', 'adaptation', 'trustPolicy', 'relationship']) {
      if (kt.indexOf('"' + k + '"') < 0) return fail('Persona.kt ignores the ' + k + ' field');
    }
    if (kt.indexOf('agentSystem') < 0) return fail('Persona.kt does not build the agent prompt');
    pass('the engine reads the same persona file and builds the agent prompt from it');`,

  t6_no_second_persona_in_the_engine: `
    const ag = readFileSync(${JSON.stringify(agentKt)}, 'utf8');
    if (ag.indexOf('Persona.agentSystem()') < 0) return fail('Prompts.system does not delegate to Persona');
    if (ag.indexOf('أنت نوفا، وكيل') >= 0) return fail('the old agent persona text is still in AgentCore');
    pass('the engine has one persona source, not two');`,

  t8_name_picker: `
    const cfg = JSON.parse(readFileSync(${JSON.stringify(personaFile)}, 'utf8'));
    globalThis.Android = { persona() { return JSON.stringify(cfg); }, setPersonaName(n) { globalThis.__picked = n; } };
    const host = { innerHTML: '', children: [], appendChild(c) { this.children.push(c); } };
    globalThis.document = { getElementById: id => (id === 'pNameRow' ? host : null), createElement: () => ({ style: { cssText: '' }, setAttribute() {}, onclick: null }) };
    globalThis.addMsg = () => {};
    const paint = fn('function personaPaint(){', 'function personaName(){');
    paint();
    if (host.children.length !== 1 + cfg.nameOptions.length) return fail('expected every option as a button, got ' + host.children.length);
    const second = host.children[1];
    second.onclick();
    if (globalThis.__picked !== cfg.nameOptions[0]) return fail('picking did not reach the native side: ' + globalThis.__picked);
    if (personaName() !== cfg.nameOptions[0]) return fail('the page kept the old name: ' + personaName());
    pass('the three options plus the current name are buttons, and a pick reaches the phone');`,

  t9_selected_name_is_consistent_in_the_shared_prompt: `
    const cfg = JSON.parse(readFileSync(${JSON.stringify(personaFile)}, 'utf8'));
    const selected = { ...cfg, selectedName: cfg.nameOptions[0] };
    globalThis.NovaPersonality = { normalizeProfile(raw) { return raw && raw.selectedName ? { name: raw.selectedName } : null; } };
    globalThis.Android = {
      persona() { return JSON.stringify(cfg); },
      personalityProfile() { return JSON.stringify(selected); }
    };
    const lead = personaLead();
    if (!lead.startsWith('أنت "' + cfg.nameOptions[0] + '"')) return fail('shared prompt kept the default name: ' + lead.slice(0, 100));
    pass('the chosen persona name is the same in the base prompt and turn profile');`,

  t7_the_page_prompts_use_it: `
    const src = readFileSync(${JSON.stringify(page)}, 'utf8');
    const uses = (src.match(/personaLead\\(\\)/g) || []).length;
    if (uses < 4) return fail('only ' + uses + ' prompts use the shared lead (chat, quick, local, live)');
    const hard = src.match(/أنت "Nova"/g);
    if (hard) return fail('a prompt still hardcodes the old name: ' + hard.length);
    pass(uses + ' prompts build on the same lead, none hardcodes the name');`,
};

let bad = 0;
for (const [name, body] of Object.entries(tests)) {
  const src = stub + `
(async () => {
${body}
})();
await sleep(4000); fail('timeout');`;
  try {
    const out = execFileSync(process.execPath, ['--input-type=module', '-e', src], { stdio: 'pipe', timeout: 15000 });
    process.stdout.write('[' + name + '] ' + out.toString());
  } catch (e) {
    bad++;
    const o = e.stdout?.toString() || '';
    process.stdout.write('[' + name + '] ' + o);
    if (!o.length) { console.log('FAIL ' + name + ': ' + e.message); }
  }
}
console.log(bad ? ('FAILURES: ' + bad) : 'ALL PASS');
process.exit(bad ? 1 : 0);
