/* The three places a tool has to exist, checked against each other.
 *
 * A tool that is declared to the model but has nothing to run it, a tool the model is never told
 * about, and a tool that is in the code but in no group of the skills table are the same class of
 * failure: it looks present and does nothing. This file makes those three lists agree.
 *
 *   node ai-agent/nova-tools-integration.test.mjs
 */
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import { readFileSync } from 'node:fs';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');

let failures = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failures++; console.log('FAIL: ' + m); };
const check = (c, m) => (c ? ok(m) : bad(m));

/* 1. what the model is told it can call */
const toolsAt = page.indexOf('var TOOLS=[{function_declarations:[');
const block = toolsAt < 0 ? '' : page.slice(toolsAt, page.indexOf('}]};', toolsAt));
const declared = [...block.matchAll(/\{name:'([a-z0-9_]+)',description:/g)].map((m) => m[1]);
check(declared.length > 50, 'the tool declarations are where this test looks (' + declared.length + ' tools)');

/* 2. what actually runs: every dispatch in the page, not one function */
const handled = new Set([...page.matchAll(/name==='([a-z0-9_]+)'/g)].map((m) => m[1]));
const noHandler = declared.filter((t) => !handled.has(t));
check(noHandler.length === 0, 'every declared tool has something that runs it' + (noHandler.length ? ': ' + noHandler.join(', ') : ''));

/* 3. the skills table the screen shows: 19 groups, each tool in exactly one */
const groups = [...page.matchAll(/\{t:'([^']+)',tools:\[([^\]]*)\]/g)];
const grouped = [];
for (const g of groups) {
  for (const raw of g[2].split(',')) {
    const n = raw.trim().replace(/^'|'$/g, '');
    if (n) { grouped.push(n); }
  }
}
const inGroup = new Set(grouped);
const notInGroup = declared.filter((t) => !inGroup.has(t));
const notDeclared = grouped.filter((t) => !declared.includes(t));
const twice = [...new Set(grouped.filter((t, i) => grouped.indexOf(t) !== i))];

check(groups.length > 0, 'the groups table is in the page (' + groups.length + ' groups)');
check(notInGroup.length === 0, 'every tool is in a group of the table' + (notInGroup.length ? ': ' + notInGroup.join(', ') : ''));
check(notDeclared.length === 0, 'and every name in the table is a real tool' + (notDeclared.length ? ': ' + notDeclared.join(', ') : ''));
check(twice.length === 0, 'and no tool is listed twice' + (twice.length ? ': ' + twice.join(', ') : ''));

/* 4. a gate kind that names a tool that does not exist is a rule for nothing */
const gateAt = page.indexOf('var GATEKIND={');
const gateEnd = gateAt < 0 ? -1 : page.indexOf('\n};', gateAt);
const gateBlock = gateAt < 0 || gateEnd < 0 ? '' : page.slice(gateAt, gateEnd);
const gated = [...gateBlock.matchAll(/([a-z0-9_]+)\s*:\s*'/g)].map((m) => m[1]);
const stale = gated.filter((t) => !declared.includes(t));
check(gated.length > 0, 'the gate kinds are where this test looks (' + gated.length + ' entries)');
check(stale.length === 0, 'and every gate kind names a real tool' + (stale.length ? ': ' + stale.join(', ') : ''));

if (failures) { console.log('FAILED: ' + failures); process.exit(1); }
console.log('OK: ' + declared.length + ' tools, ' + groups.length + ' groups, all three lists agree');
