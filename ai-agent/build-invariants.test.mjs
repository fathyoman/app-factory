// The build invariants. These four values are what makes an APK installable over the one on
// Fathy's phone and trusted by it; a change that breaks one of them produces a build that looks
// fine in CI and cannot be installed. They are pinned here so the failure is a test, not a
// download that does not install.
//
// Run: node --test ai-agent/build-invariants.test.mjs
import fs from 'node:fs';
import path from 'node:path';
import test from 'node:test';
import assert from 'node:assert/strict';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const ROOT = path.resolve(HERE, '..');
const read = (rel) => fs.readFileSync(path.join(ROOT, rel), 'utf8');

const gradle = read('app/build.gradle');
const manifest = read('app/src/main/AndroidManifest.xml');
const workflow = read('.github/workflows/build-native.yml');

test('the application id is the one on his phone', () => {
  // the id is substituted into app/build.gradle at build time, so the value that matters is the
  // workflow's default input: changing it makes the APK a different app that installs beside Nova
  // the placeholder is what is committed; the real id is what is there after a local build ran
  assert.match(gradle, /applicationId\s+"(__PACKAGE_NAME__|com\.fathyoman\.aiagent)"/, 'the package placeholder was removed from app/build.gradle');
  assert.match(workflow, /package_name:[\s\S]{0,80}default: com\.fathyoman\.aiagent/, 'the default package id changed');
});

test('native libraries stay unpacked from the APK', () => {
  // sherpa-onnx loads its .so from the filesystem, not from inside the APK
  assert.match(manifest, /android:extractNativeLibs="true"/, 'extractNativeLibs must stay true');
});

test('the sherpa-onnx version is pinned', () => {
  const m = workflow.match(/sherpa-onnx\/releases\/download\/v(\d+\.\d+\.\d+)\//);
  assert.ok(m, 'the workflow no longer names a pinned sherpa-onnx release');
  assert.equal(m[1], '1.12.14', 'sherpa-onnx moved off the pinned version');
});

test('release signing uses the committed keystore secret, not a debug key', () => {
  // the APK is signed with apksigner and the stored keystore, then verified in the same step
  assert.match(workflow, /secrets\.KEYSTORE_BASE64/, 'the workflow stopped decoding the release keystore');
  assert.match(workflow, /apksigner" sign --ks/, 'the workflow stopped signing with the keystore');
  assert.match(workflow, /apksigner" verify --print-certs/, 'the workflow stopped verifying the signature it produced');
});

test('the versionCode comes from the run number plus the offset, so two builds never collide', () => {
  assert.match(read('gradle.properties'), /nova\.versionCodeOffset=\d+/, 'the offset is gone');
  assert.match(workflow, /versionCode \$\(\(GITHUB_RUN_NUMBER \+ OFF\)\)/, 'CI stopped offsetting the run number');
});

test('the local build script mirrors the workflow steps', () => {
  const script = read('tools/build-local.sh');
  for (const step of ['assets/www', '__NOVA_VC__', '__APP_NAME__', '__PACKAGE_NAME__', 'jniLibs']) {
    assert.ok(script.includes(step), 'build-local.sh is missing the ' + step + ' step');
  }
});
