#!/usr/bin/env python3
"""Offline verification gate for the actual stable unified phone APK.

Expected certificate is the independently confirmed production signer SHA-256,
not a digest copied from the candidate itself. This is not a legal/device approval.
"""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import struct
import sys
import zipfile

PACKAGE = "com.glyphix.app"
VERSION = "1.0.0"
VERSION_CODE = 12
REQUIRED_ABIS = {"arm64-v8a", "armeabi-v7a", "x86", "x86_64"}
KNOWN_DEBUG = "bd4ff9573f6335ae6e388ca5ada6a38455e2fc650fbcd2e004ba6c2d1a13d09c"
NOTICE_ASSETS = {
    "assets/SimpMusic-GPL-3.0.txt", "assets/JusPlayer-GPL-3.0.txt",
    "assets/Core-LICENSE.txt", "assets/PipePipe-GPL-3.0.txt", "assets/Third-Party-Notices.txt",
}

def fingerprint(value):
    clean = value.replace(":", "").strip().lower()
    if not re.fullmatch(r"[a-f0-9]{64}", clean):
        raise ValueError("Expected certificate SHA-256 must contain exactly 64 hexadecimal digits.")
    return clean

def evaluate(badging, signing, names, expected, version=VERSION, version_code=VERSION_CODE):
    errors = []
    package_line = re.search(r"^package: (.*)$", badging, re.M)
    fields = dict(re.findall(r"([A-Za-z]+)='([^']*)'", package_line.group(1))) if package_line else {}
    for key, value in (("name", PACKAGE), ("versionName", version), ("versionCode", str(version_code))):
        if fields.get(key) != value:
            errors.append(f"{key}: expected {value}, got {fields.get(key)!r}")
    if not re.search(r"^(?:minSdkVersion|sdkVersion):'26'$", badging, re.M):
        errors.append("Minimum SDK is not 26.")
    if not re.search(r"^targetSdkVersion:'36'$", badging, re.M):
        errors.append("Target SDK is not 36 (unified phone build required).")
    if re.search(r"^application-debuggable\b", badging, re.M):
        errors.append("APK is debuggable.")
    if not re.search(r"^launchable-activity: name='com\.glyphix\.app\.ui\.MainActivity'", badging, re.M):
        errors.append("Expected phone launch activity is missing.")
    abi_line = re.search(r"^native-code: (.*)$", badging, re.M)
    abis = set(re.findall(r"'([^']+)'", abi_line.group(1))) if abi_line else set()
    if not REQUIRED_ABIS.issubset(abis):
        errors.append("Universal APK ABI coverage missing: " + ", ".join(sorted(REQUIRED_ABIS - abis)))
    if not re.search(r"^Number of signers: 1$", signing, re.M):
        errors.append("Expected exactly one verified signer.")
    certs = {m.lower() for m in re.findall(r"certificate SHA-256 digest:\s*([0-9a-fA-F]{64})", signing)}
    if certs != {expected}:
        errors.append("Signer does not match the independently supplied production fingerprint.")
    if KNOWN_DEBUG in certs or expected == KNOWN_DEBUG or re.search(r"certificate DN:.*Android Debug", signing, re.I):
        errors.append("Debug signing identity is not eligible.")
    if re.search(r"certificate DN:.*Glyphix QA ONLY", signing, re.I):
        errors.append("Disposable QA signing identity is not eligible.")
    if not re.search(r"^Verified using v[23](?:\.1)? scheme .*: true$", signing, re.M):
        errors.append("APK lacks a verified modern Android signature scheme.")
    if "AndroidManifest.xml" not in names or "classes.dex" not in names:
        errors.append("Not a complete standalone Android APK.")
    if not NOTICE_ASSETS.issubset(names):
        errors.append("Missing required integrated music-engine licence notices.")
    return errors, {"package": fields.get("name"), "version": fields.get("versionName"),
                    "versionCode": fields.get("versionCode"), "abis": sorted(abis),
                    "signerSHA256": sorted(certs)}

def evaluate_manifest(tree, resources):
    errors = []
    if not re.search(r"android:allowBackup\([^)]*\)=false", tree):
        errors.append("Application backup must be disabled.")
    for name in ("fullBackupContent", "dataExtractionRules"):
        if not re.search(r"android:" + name + r"\([^)]*\)=@", tree):
            errors.append("Missing backup exclusion resource: " + name)
    for service in ("com.maxrave.media3.service.SimpleMediaService",
                    "moe.rukamori.archivetune.playback.MusicService"):
        # Check own component attributes before its child elements.
        match = re.search(r"(?m)^[ \t]*A: [^\n]*:name\([^)]*\)=\"" + re.escape(service) + r"\"[^\n]*\n((?:[ \t]+A:[^\n]*\n)*)", tree)
        if not match or not re.search(r"android:enabled\([^)]*\)=false", match.group(1)):
            errors.append("Music service not disabled by default before first-launch agreement: " + service)
    if not re.search(r"color/glyphix_launcher_background[^\n]*\n[^\n]*#ffd5fc2d", resources, re.I):
        errors.append("Corrected hi-vis launcher background is missing.")
    for name in ("firebase_analytics_collection_deactivated", "google_analytics_adid_collection_enabled"):
        match = re.search(r"(?m)^[ \t]*A: [^\n]*:name\([^)]*\)=\"" + name + r"\"[^\n]*\n((?:[ \t]+A:[^\n]*\n)*)", tree)
        expected = "true" if name.endswith("deactivated") else "false"
        if not match or not re.search(r"android:value\([^)]*\)=" + expected, match.group(1)):
            errors.append("Analytics privacy flag missing or incorrect: " + name)
    for name in ("terms_title", "terms_check_terms", "terms_check_warning"):
        if ("string/" + name) not in resources:
            errors.append("Missing first-launch consent resource: " + name)
    return errors


def shadowed_json_classes(archive):
    """DEX class definitions, not references: Android owns org.json at runtime."""
    found = set()
    for name in archive.namelist():
        if not re.fullmatch(r"classes\d*\.dex", name):
            continue
        data = archive.read(name)
        u32 = lambda offset: struct.unpack_from("<I", data, offset)[0]
        if not data.startswith(b"dex\n") or len(data) < 112:
            raise ValueError(f"Invalid DEX header: {name}")
        strings, types, count, defs = u32(60), u32(68), u32(96), u32(100)
        for index in range(count):
            type_index = u32(defs + 32 * index)
            string_index = u32(types + 4 * type_index)
            offset = u32(strings + 4 * string_index)
            # Skip the ULEB128 UTF-16 length. Class descriptors are ASCII here.
            while data[offset] & 0x80:
                offset += 1
            offset += 1
            end = data.index(b"\0", offset)
            descriptor = data[offset:end]
            if descriptor.startswith(b"Lorg/json/"):
                found.add(descriptor.decode("ascii"))
    return sorted(found)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--build-tools", type=Path, required=True)
    parser.add_argument("--expected-cert-sha256", required=True)
    parser.add_argument("--expected-version", default=VERSION)
    parser.add_argument("--expected-version-code", type=int, default=VERSION_CODE)
    args = parser.parse_args()
    try:
        expected = fingerprint(args.expected_cert_sha256)
        apk = args.apk.resolve(strict=True)
        if apk.suffix.lower() != ".apk":
            raise ValueError("Input must be an APK.")
        suffix = ".exe" if sys.platform == "win32" else ""
        signer_suffix = ".bat" if sys.platform == "win32" else ""
        badging = subprocess.run([str(args.build_tools / ("aapt2" + suffix)), "dump", "badging", str(apk)],
                                 check=True, capture_output=True, text=True, timeout=60).stdout
        signing = subprocess.run([str(args.build_tools / ("apksigner" + signer_suffix)), "verify", "--verbose",
                                  "--print-certs", str(apk)], check=True, capture_output=True, text=True, timeout=120).stdout
        with zipfile.ZipFile(apk) as archive:
            members = archive.namelist()
            if len(members) != len(set(members)):
                raise ValueError("Archive contains duplicate entries.")
            if archive.testzip() is not None:
                raise ValueError("Archive integrity check failed.")
            shadowed_json = shadowed_json_classes(archive)
            host_notice = archive.read("assets/LICENSE").decode("utf-8")
            if not host_notice.startswith("# MIT LICENSE") or "third-party" not in host_notice.lower():
                raise ValueError("Bundled host MIT and component attribution notice is missing.")

        errors, report = evaluate(badging, signing, set(members), expected, args.expected_version, args.expected_version_code)
        if shadowed_json:
            errors.append("APK packages Android platform JSON classes: " + ", ".join(shadowed_json))
        aapt = str(args.build_tools / ("aapt2" + suffix))
        tree = subprocess.run([aapt, "dump", "xmltree", str(apk), "--file", "AndroidManifest.xml"],
                              check=True, capture_output=True, text=True, timeout=60).stdout
        resources = subprocess.run([aapt, "dump", "resources", str(apk)],
                                   check=True, capture_output=True, text=True, timeout=60).stdout
        errors.extend(evaluate_manifest(tree, resources))
        with apk.open("rb") as stream:
            report["apkSHA256"] = hashlib.file_digest(stream, "sha256").hexdigest()
        report.update(verified=not errors, bytes=apk.stat().st_size, errors=errors,
                      requiresMaintainerDeviceAndLicensingApproval=True)
        print(json.dumps(report, indent=2))
        return 0 if not errors else 1
    except (ValueError, OSError, subprocess.SubprocessError, zipfile.BadZipFile) as exc:
        print(f"Verification failed: {exc}", file=sys.stderr)
        return 1

if __name__ == "__main__":
    sys.exit(main())
