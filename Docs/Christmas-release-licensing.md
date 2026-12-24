# Christmas release — native music licensing and download readiness

**Audit date:** 24 December 2026  
**Source baseline:** `release-candidate-christmas` at `b5788763b01325bbfff8c7e883abfcf7936455bc` (isolated refinement tree).  
**Status:** Oliver approved retaining MIT for original Glyphix and honoring bundled GPL/corresponding-source rights, as confirmed by Colm on 24 December. Final correspondence and third-party inventory must accompany the actual distributed binary. This is a technical inventory and engineering release checklist, not a legal clearance opinion. The legacy restrictive packaged notice and UI fallback are superseded in the Christmas branch by the exact root MIT text and separate applicable third-party notices. Original copyright and upstream terms remain intact; prior history preserves the old wording.

## What was observed

1. The repository's root `LICENSE` contains the MIT permission and copyright notice for Glyphix contributors. `app/src/main/assets/LICENSE`, however, contains a different September 9, 2026 Glyphix agreement, version 1.2, with personal/non-commercial restrictions and no redistribution outside standard GitHub forks. These are inconsistent descriptions of the host's public distribution terms. **Resolution:** following the maintainer approval reported by Colm, the Christmas source replaces the contradictory packaged notice and removes the fallback restrictions. The original root MIT notice remains unchanged. Do not remove the notice or change copyright ownership solely on the basis of this inventory.
2. The unified build is not just the standalone MIT repository code. `app/build-simpmusic.gradle` imports the native libraries, the integration sources, and the directory `simpmusic-integration/licenses` as Android assets. `simpmusic-integration/src/main/kotlin/com/glyphix/app/music` uses GPL-3.0-only SPDX headers, and adapter scripts explicitly modify the upstream music engines and wire their native host bridges into Glyphix.
3. Full GPLv3 texts are present at `simpmusic-integration/licenses/SimpMusic-GPL-3.0.txt`, `JusPlayer-GPL-3.0.txt`, and `Core-LICENSE.txt`. Local prepared upstream copies agree with these texts by SHA-256: SimpMusic/core copies use `3972dc9744f6499f0f9b2dbf76696f2ae7ad8af9b23dde66d6af86c9dfb36986`; JusPlayer uses `fce02ebb691c768cde194afbe91b8025fd7b1f49031f33996deb246a5926f0e2`. JusPlayer's local core, lyrics and morideobfuscator copies also contain GPLv3 texts; moriextractor source headers identify ArchiveTune/Rukamori and GPL-3.0 (no stand-alone root licence file observed in the prepared local directory).
4. The already-built archived `Glyphix-1.0.0-rc.1-unified.apk` was inspected only for notice ZIP-entry names and the bytes of its `assets/LICENSE`. It includes all three GPL notice assets, several other library licence entries, and the restrictive host licence. Its bundled host notice's SHA-256, `05e567896a0096f7ea561fa60c620df2148092b8c9ec405b52a0bbaf4d3ad25b`, equals the contradictory legacy source asset exactly. A new APK must be inspected again after the approved resolution; updating source notices does not update the existing archive.
5. The unified Gradle packaging rule excludes some dependency metadata including `META-INF/LICENSE*`, `META-INF/NOTICE*`, `META-INF/DEPENDENCIES` etc. That is a collision-handling rule, not evidence that required notices were preserved elsewhere. A full third-party inventory and consolidated notices are still required. The native adapters also reference external JusPlayer-Engine Maven artifacts at v1.6.0; the seven Git locks alone are not a complete dependency/source audit.

## Pinned upstream inventory

The checked-in `simpmusic-integration/upstream.lock.json` identifies the following snapshots used by the build preparation script; local prepared trees are evidence of the available source files and license text, not independently signed upstream provenance.

| Component | Repository | Pinned commit |
| --- | --- | --- |
| SimpMusic | maxrave-dev/SimpMusic | `d5842c65cddbe7522553a1d1ff1fabf52d3be7bc` |
| SimpMusic Core | maxrave-dev/core | `2894e549763b8a68225b4456d3290f3227bdbb01` |
| JusPlayer / Greeny-Goblins (ArchiveTune fork) | shubh72010/Greeny-Goblins | `a955934f95d29f94c2549da5d027b0b42dfc5ad4` |
| JusPlayer Core | rukamori/core | `215b098f97e348044695b342c025d46aab0ee296` |
| JusPlayer lyrics | rukamori/lyrics | `68a782aeec9bf552118448499bdb9ad9dbe36878` |
| JusPlayer moriextractor | rukamori/moriextractor | `95aea6a48618b3a0c618ff6b30c63ef705cf8253` |
| JusPlayer morideobfuscator | rukamori/morideobfuscator | `7491cd5f0e323accd57ac3c8ba66e866c6fb033c` |

## Release-owner checklist (do not mark complete merely because the files exist)

- Have the maintainer/rights holders confirm the intended terms of the project's original MIT code, the combined APK, and the ageing contradictory packaged asset. Preserve copyright and modification notices. Review the applicable GPLv3 sections on modified source, object-code distribution, Corresponding Source and additional restrictions against the actual distribution method.
- Identify exactly what goes in the combined distribution. Review direct linkage and all seven locked upstreams and their subcomponents; resolve and document any unclear conditions, including transitive Java, Android/native, artwork/font and other non-code assets. GPL code licensing does not establish music/content rights. No rights to existing audio assets were verified by this audit.
- Preserve upstream notices and actual authorship attribution. Ensure the consolidated notice inventory identifies all modules represented by the common GPL text and includes any required dependency-specific texts/attributions that would otherwise be removed by Gradle packaging.
- Retain the exact source corresponding to the distributed binary, with the patched pinned upstreams, adaptation/generation scripts, all required build and install information and licence notices. Archive/link the exact corresponding source from the release alongside the APK, using an owner-approved distribution method and access policy meeting the applicable licences. Verify that copying the source is permitted and that no application secrets, account data, private signing keys, protected media or unrelated local files are included. A branch link or generated-source recipe alone is not proof of completeness.
- Validate the new APK contents against the approved notices and verified dependency inventory. Confirm versionName and signer separately from filenames. GitHub release metadata and the website cannot certify an APK's signature or the licence compliance of its contents.

## Website changes in this refinement

The tested standalone APK selection patch from Glyphix 2 was selectively backported: a mobile Android APK is distinguished from AAB, TV, split, debug/unsigned and similar artifacts; available APK files retain filename-based ABI descriptions and unknown ABI is explicitly unspecified. Preview/candidate/nonstandard tags are kept separate from stable-tagged releases, including obvious preview names inside a misflagged release. The website avoids presenting unverified metadata as a verified signature and links the repository MIT notice **and** the pinned native integration notice tree. The website does not make any new claim that the combined APK is licensed solely under MIT, and the copy does not purport to change any licence.

Offline validation: five release-selection tests passed; TypeScript check passed with the identical dependency lock's pre-existing installed modules; Vite source-bundle compilation passed in a checkout-local temporary directory with public assets deliberately disabled (no audio copied or played). Normal GitHub Pages deployment builds from main and includes public assets; it was not deployed or executed during the audit. The existing tracked `website/dist` files were not edited; the deployment workflow normally rebuilds them. The real public feed and signing state remain the release owner's separate verification responsibility.
