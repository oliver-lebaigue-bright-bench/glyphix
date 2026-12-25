import test from 'node:test';
import assert from 'node:assert/strict';
import { phoneApks, isPhoneApk, readArchitecture, isPreviewRelease, releaseChannel } from '../client/src/lib/releaseAssets.ts';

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

test('release candidates never enter the stable channel even with a false GitHub flag', () => {
  const cases=[
    { tag_name: 'v1.0.0-rc.1', prerelease: false, assets: [{ name: 'Glyphix-1.0.0-rc.1-unified.apk' }] },
    { tag_name: '1.0.0', prerelease: true, assets: [{ name: 'app-release.apk' }] },
    { tag_name: '1.0.0', prerelease: false, assets: [{ name: 'Glyphix-1.0.0-rc1.apk' }] },
    { tag_name: 'snapshot', prerelease: false, assets: [{ name: 'app-release.apk' }] },
    { tag_name: 'latest', prerelease: false, assets: [] },
    { tag_name: '1.0.0', name: 'Release Candidate 1', prerelease: false, assets: [{name:'app-release.apk'}] },
  ];
  cases.forEach(release=>assert.equal(isPreviewRelease(release), true, release.tag_name));
  assert.equal(isPreviewRelease({tag_name:'v1.0.0+build.2',prerelease:false,assets:[{name:'Glyphix-1.0.0-universal.apk'}]}),false);
  assert.equal(isPreviewRelease({tag_name:'1.0.0',prerelease:false,assets:[{name:'app-release.apk'}]}),false);
});
test('separate stable and preview releases preserving feed order within each', () => {
  const feed=[{id:4,isPrerelease:true},{id:3,isPrerelease:false},{id:2,isPrerelease:true},{id:1,isPrerelease:false}];
  const channels=releaseChannel(feed);
  assert.deepEqual(channels.stable.map(x=>x.id), [3,1]);
  assert.deepEqual(channels.preview.map(x=>x.id), [4,2]);
  assert.deepEqual(releaseChannel([{id:1,isPrerelease:true}]).stable,[]);
});

test('Christmas multi-platform release offers only the phone APK to Android phones', () => {
  const names = ['glyphix-tv-v1.0.0.apk','glyphix-dc-windows-v1.0.0.exe','glyphix-dc-macos-v1.0.0.dmg','glyphix-dc-linux-v1.0.0.deb','glyphix-mobile-v1.0.0.apk'];
  assert.deepEqual(phoneApks(names.map(name=>({name}))).map(a=>a.name), ['glyphix-mobile-v1.0.0.apk']);
});
