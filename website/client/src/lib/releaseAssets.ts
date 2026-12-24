// Filename-based classification is advisory; the actual package is verified by release CI.
const ABI_PATTERNS: Array<[RegExp, string]> = [
  [/universal|all[-_]?abi/i, "Universal"],
  [/arm64[-_]?v8a|aarch64/i, "arm64-v8a"],
  [/armeabi[-_]?v7a|armv7/i, "armeabi-v7a"],
  [/x86[-_]?64/i, "x86_64"],
  [/x86/i, "x86"],
];

export function readArchitecture(name: string): string {
  return ABI_PATTERNS.find(([pattern]) => pattern.test(name))?.[1] ?? "ABI unspecified";
}

export function isPhoneApk(name: string): boolean {
  if (!/\.apk$/i.test(name)) return false;
  const stem = name.slice(0, -4).toLowerCase();
  return !/(^|[-_.])(tv|androidtv|android[-_]?test|test|split|config|debug|unsigned|base)([-_.]|$)/i.test(stem);
}

export function phoneApks<T extends { name: string }>(assets: T[]): T[] {
  const rank = (name: string) => {
    const abi = readArchitecture(name);
    return abi === "Universal" ? 0 : abi === "arm64-v8a" ? 1 : abi === "armeabi-v7a" ? 2 : abi === "ABI unspecified" ? 3 : 4;
  };
  return assets.filter(asset => isPhoneApk(asset.name)).sort((a, b) => rank(a.name) - rank(b.name) || a.name.localeCompare(b.name));
}

// GitHub's prerelease flag is not always set correctly. A stable-looking GitHub
// title or filename is not proof of the embedded APK version or its signer.
const STABLE_TAG = /^v?(?:0|[1-9]\d*)\.(?:0|[1-9]\d*)\.(?:0|[1-9]\d*)(?:\+[0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*)?$/i;
const PREVIEW_NAME = /(?:^|[-_. ])(?:rc|alpha|beta|preview|nightly|snapshot|dev|canary|release[-_. ]+candidate)(?:[0-9]+)?(?:[-_. ]|$)/i;

export function isPreviewRelease(release: { prerelease: boolean; tag_name: string; name?: string | null; assets: Array<{ name: string }> }): boolean {
  return release.prerelease || !STABLE_TAG.test(release.tag_name) ||
    PREVIEW_NAME.test(release.name ?? "") ||
    phoneApks(release.assets).some(asset => PREVIEW_NAME.test(asset.name.slice(0, -4)));
}

export function releaseChannel<T extends { isPrerelease: boolean }>(releases: T[]) {
  return {
    stable: releases.filter(release => !release.isPrerelease),
    preview: releases.filter(release => release.isPrerelease),
  };
}
