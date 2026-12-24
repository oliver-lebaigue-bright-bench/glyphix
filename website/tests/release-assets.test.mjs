import test from 'node:test';
import assert from 'node:assert/strict';
import { phoneApks, isPhoneApk, readArchitecture } from '../client/src/lib/releaseAssets.ts';

test('exclude bundles, TV, splits, debug and unsigned builds', () => {
  for (const name of ['glyphix.aab','glyphix-tv.apk','glyphix-androidtv.apk','split_config.arm64_v8a.apk','app-debug.apk','app-unsigned.apk','base.apk','app-androidTest.apk','checksums.txt']) assert.equal(isPhoneApk(name), false, name);
  for (const name of ['glyphix-phone-universal.apk','app-release.apk','glyphix-arm64-v8a.apk']) assert.equal(isPhoneApk(name), true, name);
});
test('prefer explicit universal and retain alternative ABIs', () => {
  const names=['glyphix.aab','glyphix-tv.apk','glyphix-arm64-v8a.apk','glyphix-phone-universal.apk','app-release.apk','glyphix-x86_64.apk'];
  assert.deepEqual(phoneApks(names.map(name=>({name}))).map(x=>x.name), ['glyphix-phone-universal.apk','glyphix-arm64-v8a.apk','app-release.apk','glyphix-x86_64.apk']);
});
test('avoid claiming unknown files are universal', () => {
  assert.equal(readArchitecture('app-release.apk'),'ABI unspecified');
  assert.equal(readArchitecture('glyphix-arm64_v8a.apk'),'arm64-v8a');
  assert.equal(readArchitecture('glyphix-x86-64.apk'),'x86_64');
});
