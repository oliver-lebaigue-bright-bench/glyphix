# Christmas 1.0.0 release-owner handoff

The Christmas branch is separate from main and Glyphix 2. Run the following only on the release owner's machine. The unified phone app has production version **1.0.0**, Android version code **12** (higher than RC2's 11), minimum API 26, target API 36. A pre-release/debug APK is not a suitable stable artifact.

## Fast path for the release owner

Pull the latest Christmas branch and from the repository root run `bash scripts/build-christmas-release.sh`.
Supply the official key file path, alias and passwords privately in its prompts. It does not publish; it compiles and verifies the APK, and only then creates `dist/glyphix-mobile-v1.0.0.apk`.
If the key has never been created, the release owner must create and securely preserve it first. Never send the keystore or secret values to collaborators. Signer continuity and actual device acceptance remain mandatory.

## Build and independently verify

1. Pull the latest Christmas branch with a fast-forward only, confirm the exact intended commit, and keep the signing material private. Use the already-authorized production signing identity (never the debug or QA key). The release owner supplies the four build environment variables securely: `GLYPHIX_RELEASE_KEYSTORE`, `GLYPHIX_RELEASE_STORE_PASSWORD`, `GLYPHIX_RELEASE_KEY_ALIAS`, `GLYPHIX_RELEASE_KEY_PASSWORD`. Do not send or commit them.
2. Run:
   ```sh
   git switch release-candidate-christmas
   git pull --ff-only
   python3 simpmusic-integration/prepare.py
   bash .simpmusic-build/gradlew -p .simpmusic-build glyphix:assembleRelease -PglyphixStableRelease=true --no-configuration-cache
   ```
3. Verify the resulting single universal phone APK in `app/build/outputs/apk/release/`. Provide the independently confirmed **public** production signing certificate SHA-256 (not a digest copied from an unverified candidate). Example:
   ```sh
   python3 tools/verify-christmas-apk.py app/build/outputs/apk/release/app-release.apk \
     --build-tools "$ANDROID_HOME/build-tools/37.0.0" \
     --expected-cert-sha256 YOUR_APPROVED_PUBLIC_CERTIFICATE_SHA256
   ```
   Use the actual output filename if it differs. A zero exit code checks package, stable version/code, minimum and target APIs, universal ABIs, debug flag, signature and signer, complete ZIP and bundled engine notices. It is not approval of licensing, contents, device behavior or backend sign-in. Retain the output as evidence. The CI QA job intentionally uses a disposable, unpublishable key and does not upload its APK.
4. Register the actual production certificate's public SHA-1/SHA-256 in the matching Firebase Android app and verify actual sign-in, sign-out, profile, community access rules and non-owner rejection on authorized test accounts. The verifier does not test Firebase.
5. On supported test devices, check install, launch, offline mode, normal permissions/decline, settings/data retention and stop controls. Do not rely on the debug-signed APK for update continuity; different signatures generally require a fresh install (save data safely first). Do not bypass Android signing or Play Protect.
6. Confirm actual licensing/redistribution rights and corresponding source, terms, privacy notice and rights-holder approvals. See `Christmas-release-licensing.md` and the draft release notes. Do not publish a stable release before maintainer sign-off.
7. Attach only the verified production phone APK and checksum to the regular GitHub release. Do not publish the QA build, debug build, AAB, or TV APK as the phone release. The website deployment is controlled by main; do not merge main without express permission. The mobile build is the primary asset. For the separate TV package use `scripts/build-tv-release.sh` (see `tvApp/README.md`), verify the official TV certificate and perform TV acceptance. Desktop companion assets must be independently built, platform-tested, and labelled with their actual architecture and signing/notarization status; do not include unverified artifacts in the stable release.
