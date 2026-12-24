# Christmas release corresponding-source manifest

Original Glyphix is MIT; included GPL components retain their rights, attributions and licences. The release owner must publish the exact source commit/tag, all required corresponding source and build/install scripts alongside the verified APK; do not rely on a moving branch or this manifest alone.

## Locked native sources

| Component | Source repository | Commit |
| --- | --- | --- |
| simpmusic | https://github.com/maxrave-dev/SimpMusic.git | `d5842c65cddbe7522553a1d1ff1fabf52d3be7bc` |
| core | https://github.com/maxrave-dev/core.git | `2894e549763b8a68225b4456d3290f3227bdbb01` |
| jusplayer | https://github.com/shubh72010/Greeny-Goblins.git | `a955934f95d29f94c2549da5d027b0b42dfc5ad4` |
| jusplayer_core | https://github.com/rukamori/core.git | `215b098f97e348044695b342c025d46aab0ee296` |
| jusplayer_lyrics | https://github.com/rukamori/lyrics.git | `68a782aeec9bf552118448499bdb9ad9dbe36878` |
| jusplayer_moriextractor | https://github.com/rukamori/moriextractor.git | `95aea6a48618b3a0c618ff6b30c63ef705cf8253` |
| jusplayer_morideobfuscator | https://github.com/rukamori/morideobfuscator.git | `7491cd5f0e323accd57ac3c8ba66e866c6fb033c` |
| PipePipeExtractor / NewPipe | https://github.com/maxrave-dev/PipePipeExtractor | `27aac1e14ef1e747f060a71b0df25ec2ce29f621` |

The repository includes the patched-build recipe, pinned source preparation and adaptation scripts and the exact PipePipe TLS source repair. See simpmusic-integration/prepare.py, upstream.lock.json, pipepipe_tls_patch.py and accompanying licences. The final owner must also retain and provide the complete corresponding source of all modified and applicable linked components and necessary build scripts, with any separate dependency notices, under their respective terms. No provider credentials or private signing material belong in a source release.
