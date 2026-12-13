/* Optional browser regression smoke. Requires playwright-core and Chrome on the test host, not in NOVA. */
const {chromium} = require('playwright-core');
const {readFile} = require('node:fs/promises');
const {extname, join} = require('node:path');
const assert = require('node:assert/strict');
const root = join(__dirname, '..');
const asset = require(root + '/app/src/main/assets/persona.json');
const pref = { name: asset.name };
(async () => {
  const browser = await chromium.launch({executablePath:process.env.CHROME_BIN || '/usr/bin/google-chrome', args:['--no-sandbox','--disable-background-networking']});
  try {
    const context = await browser.newContext({ offline: true, viewport:{width:412,height:915}, deviceScaleFactor:1 });
    const reqs = [];
    // An in-memory local asset server and a fixture bridge. No network request can pass through.
    await context.route('**/*', async route => {
      const u = new URL(route.request().url());
      if (u.origin !== 'http://nova.invalid') { reqs.push(u.origin); return route.abort(); }
      if (!/^\/[a-zA-Z0-9./_-]+$/.test(u.pathname) || u.pathname.includes('..')) return route.abort();
      try {
        const body = await readFile(join(root,'ai-agent',u.pathname));
        const contentType = {'.html':'text/html;charset=UTF-8','.js':'application/javascript','.css':'text/css'}[extname(u.pathname)];
        await route.fulfill({status:200,contentType,body});
      } catch { await route.fulfill({status:404}); }
    });
    await context.exposeFunction('getSelected', () => pref.name);
    await context.exposeFunction('saveSelected', (name) => { pref.name = name; });
    await context.addInitScript(({asset}) => {
      localStorage.setItem('novaOffline','1');
      localStorage.setItem('aiVoice','0');
      window.Android = {
        persona: () => JSON.stringify(asset),
        personalityProfile: () => JSON.stringify({...asset, selectedName: window.browserPick || asset.name}),
        setPersonaName: (name) => { window.browserPick = name; saveSelected(name); }
      };
      window.NovaBrain = { ready: () => true, ask: (sys,user) => {
        (window.prompts ||= []).push([sys,user]);
        return JSON.stringify({ok:true,text:'اختبار محلي فقط، مش رد موديل.'});
      } };
    }, {asset});
    const page = await context.newPage();
    const errors = [];
    page.on('pageerror', e => errors.push(e.message));
    async function open() {
      await page.goto('http://nova.invalid/index.html');
      await page.waitForFunction(() => window.__nvBooted && window.ready && !!window.NovaPersonality);
      await page.evaluate(async () => { window.browserPick = await getSelected(); renderPersona(); });
    }
    async function menu() {
      await page.evaluate(() => { openSettings(); renderPersona(); });
      await page.locator('#pNameRow').scrollIntoViewIfNeeded();
    }
    async function ask(keyboard) {
      const count = await page.evaluate(() => (window.prompts || []).length);
      await page.locator('#input').fill('مين إنت وممكن تساعدني في إيه؟');
      if (keyboard) await page.locator('#input').press('Enter');
      else await page.locator('#sendBtn').click();
      await page.waitForFunction(n => window.prompts?.length === n + 1 && !window.busy, count);
      return page.evaluate(() => window.prompts.at(-1)[0]);
    }
    await open();
    await menu();
    const pick = asset.nameOptions[1];
    await page.locator('#pNameRow').locator('button').filter({hasText: new RegExp('^' + pick + '$')}).click();
    await page.waitForFunction(async (pick) => await getSelected() === pick,pick);
    await page.evaluate(() => toggleSettings());
    const before = await ask(false);
    assert.ok(before.startsWith(`أنت "${pick}"`));
    const beforeCount = await page.evaluate(() => DB.count());
    assert.ok(beforeCount >= 2);
    await page.evaluate(() => clearChat());
    assert.equal(await page.evaluate(() => DB.count()),0);
    assert.equal((await ask(true)).split('\n').slice(0,2).join('\n'), before.split('\n').slice(0,2).join('\n'));
    await open();
    assert.equal((await ask(true)).split('\n').slice(0,2).join('\n'), before.split('\n').slice(0,2).join('\n'));
    await page.evaluate(() => { NovaBrain.ready = () => false; });
    const generated = await page.evaluate(() => (window.prompts || []).length);
    await page.locator('#input').fill('إيه اسمك؟');
    await page.locator('#input').press('Enter');
    await page.getByText(`أنا ${pick}، مساعدك على الموبايل.`, {exact:true}).waitFor();
    assert.equal(await page.evaluate(() => (window.prompts || []).length), generated);
    await menu();
    const selected = page.locator('#pNameRow').locator('button').filter({hasText: new RegExp('^' + pick + '$')});
    assert.equal(await selected.getAttribute('aria-pressed'), 'true');
    assert.equal(await selected.evaluate(e => getComputedStyle(e).backgroundColor), 'rgb(14, 116, 144)');
    if (process.env.NOVA_PICKER_SCREENSHOT) {
      await page.locator('#pNameRow').screenshot({path:process.env.NOVA_PICKER_SCREENSHOT});
    }
    assert.deepEqual(reqs, []);
    assert.deepEqual(errors, []);
    console.log(JSON.stringify({picked:pref.name, actualIndexedDbClear:true, reloadSamePrompt:true, bothSendControls:true, identityWithoutModel:true, outsideAttempted:reqs, pageErrors:errors}));
  } finally {await browser.close();}
})().catch(e => {console.error(e); process.exitCode=1;});
