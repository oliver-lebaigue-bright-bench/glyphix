#!/usr/bin/env python3
"""Fail-closed, pinned build-time TLS repair for the PipePipe extractor dependency."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import urllib.request
import zipfile

HERE = Path(__file__).resolve().parent
VERSION = "27aac1e14e"
COMMIT = "27aac1e14ef1e747f060a71b0df25ec2ce29f621"
GROUP = "com.github.maxrave-dev.PipePipeExtractor"
MODULE = "extractor"
REPO_NAME = "glyphix-patched-maven"
JAR = f"{MODULE}-{VERSION}.jar"
POM = f"{MODULE}-{VERSION}.pom"
METADATA = f"{MODULE}-{VERSION}.module"
CLASS_NAME = "dev.maxrave.pipepipe.extractor.NewPipe"
CLASS_PATH = CLASS_NAME.replace(".", "/") + ".class"
REMOVED = {CLASS_PATH[:-6] + "$1.class", CLASS_PATH[:-6] + "$2.class"}
ORIGINALS = {
    JAR: "71a6c8b0287428b03193924e6aa2d8cccad9d0a9208994e373dc0d0117692851",
    POM: "743c6707bce5a60e04efdf6af2f5be0be707eaee285e12ad801f9961473b850f",
    METADATA: "cbe29435618b6290de715519f01f6556ee238075305d03d6c117bb49dc3b62eb",
}
JSR305 = "jsr305-3.0.2.jar"
JSR305_HASH = "766ad2a0783f2687962c8ad74ceecc38a28b9f72a2d085ee438b7813e928d0c7"
SOURCE = HERE / "tls-patch" / "NewPipe.java"
SOURCE_HASH = "2540d117c5fad1dcab80833d6a17f0dda6ccb8ff8bbb8b75dbdb74d3d4874fcf"
SOURCE_URL = (
    "https://raw.githubusercontent.com/maxrave-dev/PipePipeExtractor/" + COMMIT
    + "/extractor/src/main/java/dev/maxrave/pipepipe/extractor/NewPipe.java"
)
MAVEN_PATH = f"{GROUP.replace('.', '/')}/{MODULE}/{VERSION}"
MAX_ARTIFACT_BYTES = 4 * 1024 * 1024
MUTATORS = (b"setDefaultHostnameVerifier", b"setDefaultSSLSocketFactory", b"X509TrustManager")


def sha256(data):
    return hashlib.sha256(data).hexdigest()


def read_locked(filename, group, module, version, url, expected, cache):
    roots = []
    if cache:
        roots.append(Path(cache))
    if os.environ.get("GRADLE_USER_HOME"):
        roots.append(Path(os.environ["GRADLE_USER_HOME"]) / "caches/modules-2/files-2.1")
    roots.append(Path.home() / ".gradle/caches/modules-2/files-2.1")
    for root in roots:
        for path in (root / group / module / version).glob("*/" + filename):
            if path.is_file() and path.stat().st_size <= MAX_ARTIFACT_BYTES:
                contents = path.read_bytes()
                if sha256(contents) == expected:
                    return contents
    # Public, pinned build dependencies only. Prefer the system curl certificate
    # store (some Python installs have a different CA bundle). Never disable TLS
    # verification or accept a redirect to a non-HTTPS protocol.
    curl = shutil.which("curl")
    if curl:
        contents = subprocess.check_output([
            curl, "--fail", "--location", "--silent", "--show-error",
            "--proto", "=https", "--proto-redir", "=https",
            "--connect-timeout", "10", "--max-time", "60",
            "--retry", "2", "--retry-max-time", "60",
            "--max-filesize", str(MAX_ARTIFACT_BYTES),
            "--user-agent", "Glyphix reproducible build", url,
        ])
    else:
        class HttpsRedirect(urllib.request.HTTPRedirectHandler):
            def redirect_request(self, req, fp, code, msg, headers, newurl):
                if not newurl.startswith("https://"):
                    raise RuntimeError("Dependency redirect was not HTTPS")
                return super().redirect_request(req, fp, code, msg, headers, newurl)
        request = urllib.request.Request(url, headers={"User-Agent": "Glyphix reproducible build"})
        with urllib.request.build_opener(HttpsRedirect()).open(request, timeout=60) as response:
            if not response.geturl().startswith("https://"):
                raise RuntimeError("Dependency transport was not HTTPS")
            contents = response.read(MAX_ARTIFACT_BYTES + 1)
    if len(contents) > MAX_ARTIFACT_BYTES or sha256(contents) != expected:
        raise RuntimeError(f"PipePipe TLS patch refused unexpected dependency bytes: {filename}")
    # Preserve only checksum-verified public inputs in an explicitly selected cache.
    # A concurrent CI writer never exposes a partially downloaded file.
    if cache:
        folder = Path(cache) / group / module / version / expected
        folder.mkdir(parents=True, exist_ok=True)
        with tempfile.NamedTemporaryFile(dir=folder, delete=False) as pending:
            path = Path(pending.name)
            pending.write(contents)
        try:
            os.replace(path, folder / filename)
        finally:
            path.unlink(missing_ok=True)
    return contents


def patched_source():
    original = SOURCE.read_bytes()
    if sha256(original) != SOURCE_HASH:
        raise RuntimeError("Pinned NewPipe source hash mismatch")
    text = original.decode("utf-8")
    for imported in (
        "javax.net.ssl.HostnameVerifier", "javax.net.ssl.HttpsURLConnection",
        "javax.net.ssl.SSLContext", "javax.net.ssl.SSLSession",
        "javax.net.ssl.X509TrustManager", "java.security.SecureRandom",
        "java.security.cert.CertificateException", "java.security.cert.X509Certificate",
    ):
        line = f"import {imported};\n"
        if text.count(line) != 1:
            raise RuntimeError("Unexpected pinned TLS import")
        text = text.replace(line, "")
    call = "        trustEveryone();\n"
    if text.count(call) != 1 or text.count("    public static void trustEveryone() {") != 1:
        raise RuntimeError("Pinned TLS override changed")
    text = text.replace(call, "")
    start = text.index("    public static void trustEveryone() {")
    if not text[start:].endswith("    }\n}\n"):
        raise RuntimeError("Pinned TLS method boundary changed")
    # Keep the public signature for binary compatibility, but never perform the unsafe operation.
    return text[:start] + """    /** @deprecated Insecure global TLS overrides are unsupported. */
    @Deprecated
    public static void trustEveryone() {
        throw new SecurityException("Insecure global TLS override is disabled");
    }
}
"""


def java_tool(name):
    if os.environ.get("JAVA_HOME"):
        return str(Path(os.environ["JAVA_HOME"]) / "bin" / name)
    tool = shutil.which(name)
    if not tool:
        raise RuntimeError(f"JDK 17+ required: missing {name}")
    return tool


def verify_jar(original, repaired):
    with zipfile.ZipFile(original) as before, zipfile.ZipFile(repaired) as after:
        old_names, new_names = set(before.namelist()), set(after.namelist())
        if new_names != old_names - REMOVED or not REMOVED <= old_names:
            raise RuntimeError("Unexpected extractor archive contents")
        for name in new_names:
            if name != CLASS_PATH and after.read(name) != before.read(name):
                raise RuntimeError(f"Unrelated extractor entry changed: {name}")
            if name.endswith(".class") and any(token in after.read(name) for token in MUTATORS):
                raise RuntimeError(f"Global TLS mutator/trust-all class survived: {name}")
        # The classfile targets Java 17, same as the locked published artifact.
        if after.read(CLASS_PATH)[:8] != before.read(CLASS_PATH)[:8]:
            raise RuntimeError("Extractor classfile Java version changed")
    javap = java_tool("javap")
    api = lambda jar: subprocess.check_output(
        [javap, "-classpath", str(jar), "-public", "-s", CLASS_NAME], text=True
    )
    if api(original) != api(repaired):
        raise RuntimeError("Extractor public API changed")


def prepare_patched_pipepipe(build_root, cache=None):
    """Write a private Maven repository under the prepared workspace; never edit a Gradle cache."""
    build_root = Path(build_root)
    artifact_dir = build_root / REPO_NAME / MAVEN_PATH
    artifact_dir.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="pipepipe-tls-", dir=build_root) as tmp:
        tmp = Path(tmp)
        upstream = {}
        for filename, digest in ORIGINALS.items():
            upstream[filename] = read_locked(
                filename, GROUP, MODULE, VERSION,
                f"https://jitpack.io/{MAVEN_PATH}/{filename}", digest, cache,
            )
        annotations = read_locked(
            JSR305, "com.google.code.findbugs", "jsr305", "3.0.2",
            f"https://repo.maven.apache.org/maven2/com/google/code/findbugs/jsr305/3.0.2/{JSR305}",
            JSR305_HASH, cache,
        )
        original = tmp / JAR
        original.write_bytes(upstream[JAR])
        annotation_jar = tmp / JSR305
        annotation_jar.write_bytes(annotations)
        java = tmp / "NewPipe.java"
        java.write_text(patched_source(), encoding="utf-8")
        classes = tmp / "classes"
        classes.mkdir()
        subprocess.run(
            [java_tool("javac"), "--release", "17", "-encoding", "UTF-8",
             "-cp", os.pathsep.join(map(str, (original, annotation_jar))),
             "-d", str(classes), str(java)],
            check=True,
        )
        produced = list(classes.rglob("*.class"))
        if produced != [classes / CLASS_PATH]:
            raise RuntimeError("Unexpected classes generated by TLS patch")
        replacement = (classes / CLASS_PATH).read_bytes()
        repaired = artifact_dir / JAR
        with zipfile.ZipFile(original) as before, zipfile.ZipFile(repaired, "w") as after:
            names = before.namelist()
            if len(names) != len(set(names)) or not REMOVED <= set(names):
                raise RuntimeError("Unexpected duplicate/missing archive entries")
            if any(name.upper().startswith("META-INF/") and name.upper().endswith(
                (".SF", ".RSA", ".DSA", ".EC")) for name in names):
                raise RuntimeError("Cannot safely rewrite a signed upstream JAR")
            after.comment = before.comment
            for entry in before.infolist():
                if entry.filename in REMOVED:
                    continue
                after.writestr(entry, replacement if entry.filename == CLASS_PATH else before.read(entry))
        verify_jar(original, repaired)

        # Preserve the upstream Maven dependency metadata verbatim.
        (artifact_dir / POM).write_bytes(upstream[POM])
        metadata = json.loads(upstream[METADATA])
        if metadata["component"]["version"] != VERSION:
            raise RuntimeError("Pinned Gradle module version changed")
        # JitPack upstream module reports its parent component identity; use the actual submodule.
        metadata["component"]["group"] = GROUP
        metadata["component"]["module"] = MODULE
        # The upstream sources variant points to the same URL with a different size.
        # Publish only binary API/runtime variants, keeping attributes/dependencies unchanged.
        metadata["variants"] = [v for v in metadata["variants"] if v["name"] != "sourcesElements"]
        if {v["name"] for v in metadata["variants"]} != {"apiElements", "runtimeElements"}:
            raise RuntimeError("Unexpected pinned extractor variants")
        repaired_bytes = repaired.read_bytes()
        for variant in metadata["variants"]:
            files = variant["files"]
            if len(files) != 1 or files[0]["url"] != JAR or files[0]["sha256"] != ORIGINALS[JAR]:
                raise RuntimeError("Unexpected pinned extractor variant file")
            files[0]["size"] = len(repaired_bytes)
            for algorithm in ("sha512", "sha256", "sha1", "md5"):
                files[0][algorithm] = hashlib.new(algorithm, repaired_bytes).hexdigest()
        (artifact_dir / METADATA).write_text(json.dumps(metadata, indent=2) + "\n")

        # Execute all init overloads with a synthetic downloader; no sockets/media/provider access.
        test_classes = tmp / "test-classes"
        test_classes.mkdir()
        test_source = HERE.parent / "tests/simpmusic/PipePipeTlsTest.java"
        subprocess.run(
            [java_tool("javac"), "--release", "17", "-cp",
             os.pathsep.join(map(str, (repaired, annotation_jar))),
             "-d", str(test_classes), str(test_source)], check=True,
        )
        subprocess.run(
            [java_tool("java"), "-cp", os.pathsep.join(map(str, (test_classes, repaired, annotation_jar))),
             "PipePipeTlsTest"], check=True,
        )
        provenance = {
            "coordinate": f"{GROUP}:{MODULE}:{VERSION}",
            "source": SOURCE_URL,
            "source_sha256": SOURCE_HASH,
            "upstream_sha256": ORIGINALS,
            "patched_jar_sha256": sha256(repaired_bytes),
            "removed_classes": sorted(REMOVED),
            "kept_public_api": True,
        }
        (build_root / REPO_NAME / "glyphix-tls-provenance.json").write_text(json.dumps(provenance, indent=2) + "\n")
        print("Patched PipePipe TLS JAR:", provenance["patched_jar_sha256"])
    return repaired


def add_exclusive_repository(settings):
    marker = """    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {"""
    if settings.count(marker) != 1 or REPO_NAME in settings:
        raise RuntimeError("Pinned Gradle repository configuration changed")
    return settings.replace(marker, marker + f"""
        // The vulnerable submodule must resolve exclusively to the audited build-time replacement.
        exclusiveContent {{
            forRepository {{
                maven {{
                    name = "GlyphixPatchedPipePipe"
                    url = uri("{REPO_NAME}")
                    metadataSources {{ gradleMetadata(); mavenPom() }}
                }}
            }}
            filter {{ includeModule("{GROUP}", "{MODULE}") }}
        }}
""", 1)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--dependency-cache", type=Path)
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=True)
    prepare_patched_pipepipe(args.output, args.dependency_cache)
