# PipePipe extractor TLS repair (Christmas release candidate)

The pinned extractor submodule `com.github.maxrave-dev.PipePipeExtractor:extractor:27aac1e14e`
previously installed a process-global permissive hostname verifier and X.509 trust
manager as part of normal `NewPipe.init`. This disabled certificate validation
for unrelated HTTPS requests in the application's process.

Glyphix now uses a build-time patched version of that exact submodule.
`simpmusic-integration/tls-patch/NewPipe.java` is the GPL-licensed upstream
source at commit `27aac1e14ef1e747f060a71b0df25ec2ce29f621`. Its complete SHA-256,
and the exact published binary/POM/Gradle metadata checksums, are pinned in
`pipepipe_tls_patch.py`. The build removes the unsafe init call and anonymous
trust-manager/hostname-verifier classes, and keeps the public legacy method
as a fail-closed exception. No permissive trust override or runtime fallback
is introduced.

The patch recompiles only that Java class for the original Java 17 target;
all other JAR entries are byte-for-byte identical. The build compares the
original and replacement public API and rejects any surviving global TLS-mutator
or X.509 trust-all class references. The upstream POM remains byte-identical.
Its binary Gradle API/runtime variant attributes and dependencies remain
unchanged; the submodule identity and binary checksums are corrected, and the
upstream sources variant that incorrectly names the binary URL is omitted.
The generated dependency repository exclusively serves this actual extractor
submodule; the parent aggregator and all other dependencies still resolve
normally. Missing/mismatched pinned inputs fail the preparation, never fall back
to the vulnerable artifact. Global Gradle caches are not modified.

Every preparation runs 18 offline regression checks against the repaired JAR
using a synthetic downloader that throws if called. All three init overloads
must preserve the JVM's default SSL context, socket factory and hostname
verifier, and the old explicit insecure API must reject the call.

The default preparation reads exact cached artifacts if available and otherwise
retrieves the locked public build artifacts over verified HTTPS (system curl, or
standard Python certificate verification if curl is unavailable). HTTPS downgrade
redirects are forbidden. On the Mac, the optional
`--dependency-cache` parameter points to the existing external Gradle
`caches/modules-2/files-2.1` directory. Generated repository, provenance and JAR
stay in the prepared build folder. No media or live provider account is used
for this check.

The generated build applies `verify-pipepipe.gradle`, which verifies the actual
Android Debug and Release runtime classpath artifact checksum, exclusive submodule
resolution and absence of unsafe anonymous classes; assemble/lint tasks depend on
that check. The integrated CI test script repeats the synthetic TLS regression
against the prepared replacement. Final acceptance still requires integrated
compilation/lint and physical-device tests.
