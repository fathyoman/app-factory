import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const source = readFileSync(new URL('./nova-core/memory-consent.js', import.meta.url), 'utf8');
const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const ctx = vm.createContext({});
vm.runInContext(source, ctx);

test('cloud memory is denied unless the owner gave a separate explicit consent', () => {
  assert.equal(ctx.NovaMemoryConsent.allowsPromptMemory(false, false), false);
  assert.equal(ctx.NovaMemoryConsent.allowsPromptMemory(false, true), true);
  assert.equal(ctx.NovaMemoryConsent.allowsPromptMemory(false, '1'), false);
});

test('offline mode may use the on-device memory without cloud consent', () => {
  assert.equal(ctx.NovaMemoryConsent.allowsPromptMemory(true, false), true);
});

test('the chat uses the consent policy and exposes a revocation control', () => {
  assert.ok(page.includes('NovaMemoryConsent.allowsPromptMemory(OFF.on,localStorage.getItem(\'novaCloudMemoryConsent\')===\'1\')'));
  assert.ok(page.includes('var mems=(memIsPaused()||!_nvShareSavedMemory)?[]:await findMemories(text)'));
  assert.ok(page.includes("var profile=(memIsPaused()||!_nvShareSavedMemory)?'':await DB.getMeta('profile')"));
  assert.ok(page.includes('if(summary&&!memIsPaused()&&_nvShareSavedMemory)'));
  assert.ok(page.includes('localStorage.removeItem(key)'));
  assert.ok(page.includes('nvCloudMemoryButton'));
});

